"""Only for the disposable database started by verify-images.ps1."""
import json
from pathlib import Path
import re
import runpy
import sys
import tempfile
import uuid

ROOT = Path(__file__).resolve().parents[1]
release = runpy.run_path(str(ROOT / "release.py"))
run = release["run"]
old, new = "qa-v51", "review-v51-1214"


def drill(folder):
    db, holder, network = sys.argv[1:]
    if not all(re.fullmatch("[0-9a-f]{64}", item) for item in (db, holder, network)):
        raise ValueError("Invalid fixture identity")
    net, = json.loads(run(["docker", "network", "inspect", network], old))
    if not re.fullmatch("eduops-check-[0-9a-f]{32}", net["Name"]) or not net["Internal"] or db not in net["Containers"]:
        raise ValueError("Unexpected fixture network")
    config = folder / "compose.json"
    env = folder / ".env"
    env.write_text("", encoding="ascii")
    base = ["docker", "compose", "--env-file", str(env), "-p", "eduops-drill-" + uuid.uuid4().hex, "-f", str(config)]
    app = dict(image="eduops-app:${EDUOPS_TAG}", network_mode="container:" + db,
               volumes_from=["container:" + holder + ":ro"], read_only=True,
               volumes=[dict(type="bind", source=str(ROOT / "application-container.yml"),
                             target="/etc/eduops/application-container.yml", read_only=True)],
               tmpfs=["/tmp:mode=1777,size=256m", "/var/lib/eduops/files:uid=10001,gid=10001,mode=0700"],
               cap_drop=["ALL"], security_opt=["no-new-privileges:true"],
               environment=dict(SPRING_PROFILES_ACTIVE="prod,container",
                                SPRING_CONFIG_ADDITIONAL_LOCATION="file:/etc/eduops/",
                                SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:5432/eduops?currentSchema=edu",
                                EDUOPS_BAO_URL="https://127.0.0.1:8200", EDUOPS_CLAMAV_HOST="127.0.0.1"))
    web = dict(image="eduops-web:${EDUOPS_TAG}", networks=["fixture"])
    plan = dict(services=dict(app=app, web=web), networks=dict(fixture=dict(external=True, name=net["Name"])))
    config.write_text(json.dumps(plan), encoding="utf8")
    sql = ["docker", "exec", db, "psql", "-U", "postgres", "-d", "eduops", "-XqAt", "-v", "ON_ERROR_STOP=1", "-c"]
    run(sql + ["INSERT INTO edu.payment(amount,paid_at) VALUES(900,now())"], old)
    query = sql + ["SELECT count(*),sum(amount) FROM edu.payment"]
    commits = []
    try:
        release["activate"](base, old, release["images"](base, old))
        print("Baseline ready.", flush=True)
        if release["switch"](base, old, new, True, lambda: commits.append(new)) != 0:
            raise ValueError("Expected successful rollout")
        if run(query, new) != "1|900":
            raise ValueError("Payment missing after rollout")
        run(sql + ["INSERT INTO edu.payment(amount,paid_at) VALUES(125,now())"], new)
        web["command"] = ["sh", "-ec", "if [ ${EDUOPS_TAG} = qa-v51 ]; then exit 1; fi; exec httpd-foreground"]
        config.write_text(json.dumps(plan), encoding="utf8")
        if release["switch"](base, new, old, True, lambda: commits.append(old)) != 2:
            raise ValueError("Expected automatic rollback")
        if commits != [new] or run(query, new) != "2|1025":
            raise ValueError("Unexpected commit or payment loss")
        print("Rollout and failed web rollback verified. Two payments retained.", flush=True)
    finally:
        run(base + ["down", "--timeout", "5"], new)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        drill(Path(tmp))
