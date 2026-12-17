"""Exercise the standalone Noble candidate with disposable data only."""
import argparse
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile


def verify(image):
    project = "eduops-noble-test-" + secrets.token_hex(8)
    with tempfile.TemporaryDirectory() as folder:
        secret = Path(folder) / "db_admin"
        secret.write_text(secrets.token_hex(32), encoding="ascii")
        empty = Path(folder) / "empty.env"
        empty.touch()
        env = {k: v for k, v in os.environ.items() if not k.startswith("COMPOSE_")}
        env.update(NOBLE_DB_IMAGE=image, NOBLE_DB_SECRET=str(secret))

        def compose(*args):
            return subprocess.check_output([
                "docker", "compose", "--env-file", str(empty), "-p", project,
                "-f", str(Path(__file__).with_name("compose.noble.yaml")), *args
            ], env=env, text=True).strip()

        config = json.loads(compose("config", "--format", "json"))
        db = config["services"]["db"]
        volume, = db["volumes"]
        if (config["name"] != project or set(config["services"]) != {"db"}
                or db.get("ports") or db.get("network_mode") or set(db["networks"]) != {"candidate"}
                or not config["networks"]["candidate"]["internal"]
                or volume["type"] != "volume" or volume["source"] != "noble_data"
                or volume["target"] != "/var/lib/postgresql/data"
                or config["volumes"] != {"noble_data": {"name": project + "_noble_data"}}
                or db["image"] != image or db["pull_policy"] != "never"):
            raise RuntimeError("Unexpected candidate isolation settings")

        def sql(statement):
            return compose("exec", "-T", "-u", "postgres", "db", "psql", "-XqAt",
                           "-v", "ON_ERROR_STOP=1", "-d", "eduops", "-c", statement)

        try:
            up = ("up", "-d", "--wait", "--wait-timeout", "120", "--no-build")
            compose(*up)
            first = compose("ps", "-q", "db")
            compose("exec", "-T", "db", "sh", "-ec",
                    '. /etc/os-release; test "$VERSION_CODENAME" = noble; pgbackrest version')
            if sql("""SELECT current_setting('server_version_num')::int / 10000,
                      current_setting('TimeZone'), count(*) FILTER (WHERE error IS NOT NULL
                      OR auth_method IS DISTINCT FROM CASE WHEN type='local' THEN 'peer'
                      ELSE 'scram-sha-256' END) FROM pg_hba_file_rules""") != "17|Asia/Seoul|0":
                raise RuntimeError("Unexpected database settings")
            sql("CREATE TABLE candidate_probe(amount numeric); INSERT INTO candidate_probe VALUES (125)")
            compose(*up, "--force-recreate")
            second = compose("ps", "-q", "db")
            if not first or not second or first == second or sql("SELECT amount FROM candidate_probe") != "125":
                raise RuntimeError("Candidate recreation failed")
            compose("exec", "-T", "db", "sh", "-ec",
                    'PGPASSWORD="$(cat /run/secrets/db_admin)" psql -XqAtw -h 127.0.0.1 '
                    '-U postgres -d eduops -c "SELECT 1"')
        finally:
            compose("down", "--volumes", "--timeout", "5")
    print("Noble candidate isolation, authentication and recreation passed.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--image", required=True)
    verify(parser.parse_args().image)
