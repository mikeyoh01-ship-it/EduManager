"""Check resolved deployment templates without starting services or reading deployment secrets."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


SOURCE = Path(__file__).resolve().parents[1]


def main():
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp).resolve() / "ops" / "docker"
        root.mkdir(parents=True)
        plugins = Path(os.environ.get("DOCKER_CONFIG", Path.home() / ".docker")) / "cli-plugins"
        (Path(temp) / "config.json").write_text(
            json.dumps({"cliPluginsExtraDirs": [str(plugins.resolve())]}), encoding="utf8")
        for name in ("compose.yaml", "compose.backup.yaml", "compose.migrate.yaml", "compose.alerts.yaml"):
            shutil.copyfile(SOURCE / name, root / name)
        env = {key: os.environ[key] for key in ("PATH", "SYSTEMROOT", "TEMP", "TMP", "HOME", "USERPROFILE")
               if key in os.environ}
        env.update(DOCKER_CONFIG=temp, EDUOPS_TAG="test", BACKUP_DIR=(root / "backup").as_posix(),
                   EDUOPS_PAYMENT_TAX_APPROVED_VERSIONS="")
        for key in ("POSTGRES_BASE", "JAVA_BASE", "JAVA_BUILD", "NODE_BASE", "HTTPD_BASE",
                    "BAO_IMAGE", "CLAM_IMAGE", "PROM_IMAGE", "GRAFANA_IMAGE", "POSTGRES_EXPORTER_IMAGE"):
            env[key] = "example.invalid/test:local"
        for variant in ("noble", "bookworm", "resolute-review"):
            env["DB_VARIANT"] = variant
            for mode in ("runtime", "migrate", "alerts"):
                command = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.backup.yaml"]
                if mode != "runtime":
                    command.extend(["-f", f"compose.{mode}.yaml"])
                config = subprocess.check_output(command + ["config", "--format", "json"], cwd=root, env=env)
                checker = [sys.executable, "-IB", SOURCE / "check-compose-preflight.py", mode, env["BACKUP_DIR"]]
                subprocess.run(checker, cwd=root, env=env, input=config, check=True)
                print(variant, mode, "OK")
                if mode == "alerts":
                    override = root / "duplicate.yaml"
                    override.write_text("services:\n  prometheus:\n    volumes:\n"
                                        "      - ./secrets/alert_webhook:/other:ro\n", encoding="utf8")
                    duplicate = subprocess.check_output(
                        command + ["-f", override.name, "config", "--format", "json"], cwd=root, env=env)
                    result = subprocess.run(checker, cwd=root, env=env, input=duplicate, capture_output=True)
                    if result.returncode != 1 or b"Check Alertmanager networks" not in result.stderr:
                        raise RuntimeError(f"{variant}: expected rejection of duplicate webhook mount")
                    print(variant, "duplicate webhook rejected")


if __name__ == "__main__":
    main()
