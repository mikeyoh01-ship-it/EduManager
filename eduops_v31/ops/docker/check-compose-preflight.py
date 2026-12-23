"""Validate resolved Compose settings from stdin. Never echo configuration values."""
import json
import os
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit


def webhook_valid(path):
    try:
        value = path.read_bytes().decode("utf-8")
        value = re.sub(r"\r?\n\Z", "", value)
        url = urlsplit(value)
        return (value.startswith("https://") and bool(url.hostname) and url.username is None
                and not url.netloc.endswith(":") and url.port != 0
                and not url.fragment and "REPLACE_" not in value
                and not any(c.isspace() or not c.isprintable() or c == "\\" for c in value))
    except (ValueError, OSError):
        return False


def network_errors(config):
    services = config["services"]
    expected = {"web": ("18080", 8080), "grafana": ("13000", 3000)}
    errors = []
    valid = expected.keys() <= services.keys()
    for name, service in services.items():
        ports = service.get("ports", [])
        if service.get("network_mode") or not isinstance(ports, list):
            valid = False
        elif name not in expected:
            valid = valid and not ports
        elif len(ports) != 1:
            valid = False
        else:
            port = ports[0]
            valid = valid and (port.get("host_ip") == "127.0.0.1"
                               and port.get("protocol", "tcp") == "tcp"
                               and (str(port["published"]), port["target"]) == expected[name])
    if not valid:
        errors.append("Check published ports and network mode")
    transit_members = {name for name, service in services.items() if "transit" in service.get("networks", {})}
    if (any(config["networks"][key].get("internal") is not True for key in ("edge", "data", "metrics", "transit"))
            or transit_members != {"app", "bao"}
            or set(services["bao"]["networks"]) != {"transit"}
            or set(services["db"]["networks"]) != {"data"}):
        errors.append("Check internal network isolation")
    return errors


def extra_webhook_mount(config):
    webhook = Path("secrets/alert_webhook").resolve()
    for service in config["services"].values():
        for kind in ("secrets", "configs"):
            for entry in service.get(kind, []):
                # The caller checks the owner, target and count of the standard secret.
                if kind == "secrets" and entry["source"] == "alert_webhook":
                    continue
                source = config[kind][entry["source"]].get("file")
                if source and Path(source).resolve() == webhook:
                    return True
        for volume in service.get("volumes", []):
            if volume["type"] == "bind":
                source = Path(volume["source"]).resolve()
                if source == webhook or source in webhook.parents:
                    return True
    return False


def check(config, mode, backup):
    services = config["services"]
    app = services["app"]
    env = app["environment"]
    errors = network_errors(config)
    versions = env.get("EDUOPS_PAYMENT_TAX_APPROVED_VERSIONS", "")
    if not isinstance(versions, str) or any(
            version == "fixture-v27" or version.startswith("REPLACE_")
            or len(version.encode("utf-16-le")) > 200 or not version.isprintable()
            for version in map(str.strip, versions.split(","))):
        errors.append("Check approved tax versions: remove test values, placeholders or invalid identifiers")
    variant = os.environ.get("DB_VARIANT", "noble")
    db = services["db"]
    data = [v for v in db["volumes"] if v["target"] == "/var/lib/postgresql/data"]
    if (variant not in ("noble", "bookworm", "resolute-review")
            or db.get("build", {}).get("dockerfile") != f"ops/docker/Dockerfile.db-{variant}"
            or not db.get("image", "").startswith(f"eduops-db-{variant}:")
            or len(data) != 1 or data[0]["type"] != "volume" or data[0]["source"] != "pgdata"
            or config["volumes"]["pgdata"] != {"name": f"{config['name']}_pgdata_{variant}"}):
        errors.append("Check DB variant, image and isolated data volume")
    db_env = services["db"].get("environment", {})
    if db.get("privileged") or "no-new-privileges:true" not in db.get("security_opt", []):
        errors.append("Check database privilege restrictions")
    if (db_env.get("POSTGRES_INITDB_ARGS") != "--auth-local=peer --auth-host=scram-sha-256"
            or db_env.get("POSTGRES_HOST_AUTH_METHOD") != "scram-sha-256"
            or db_env.get("POSTGRES_PASSWORD_FILE") != "/run/secrets/db_admin"
            or "POSTGRES_PASSWORD" in db_env):
        errors.append("Check PostgreSQL initialization authentication")

    def bind(service, target, expected, readonly):
        mounts = [v for v in service["volumes"] if v["target"] == target]
        if len(mounts) != 1:
            return False
        mount = mounts[0]
        return (mount["type"] == "bind" and Path(mount["source"]) == Path(expected).absolute()
                and mount.get("read_only", False) is readonly)

    if mode == "alerts":
        manager = services["alertmanager"]
        notification_members = {name for name, service in services.items()
                                if "notifications" in service.get("networks", {})}
        webhook_mounts = [(name, secret["target"]) for name, service in services.items()
                          for secret in service.get("secrets", []) if secret["source"] == "alert_webhook"]
        if (set(manager["networks"]) != {"metrics", "notifications"}
                or notification_members != {"alertmanager"}
                or extra_webhook_mount(config)
                or not bind(manager, "/etc/alertmanager/alertmanager.yml", "monitoring/alertmanager.yml", True)
                or not bind(services["prometheus"], "/etc/prometheus/alertmanagers/targets.json",
                            "monitoring/targets.json", True)
                or Path(config["secrets"]["alert_webhook"]["file"]) != Path("secrets/alert_webhook").absolute()
                or webhook_mounts not in ([("alertmanager", "alert_webhook")],
                                          [("alertmanager", "/run/secrets/alert_webhook")])):
            errors.append("Check Alertmanager networks, configuration and webhook mount")
    bao = services["bao"]
    bao_env = bao["environment"]
    if (bao_env.get("BAO_ADDR") != "https://bao:8200"
            or bao_env.get("BAO_CACERT") != "/openbao/tls/ca.crt"
            or not bind(bao, "/openbao/tls", "secrets/bao-tls", True)
            or not bind(bao, "/openbao/config/openbao.hcl", "openbao.hcl", True)):
        errors.append("Check OpenBao TLS settings and read-only mounts")
    if not bind(services["db"], "/backup/pgbackrest", Path(backup) / f"pgbackrest-{variant}", False):
        errors.append("Resolved backup mount differs from checked location")
    if not bind(services["db"], "/etc/pgbackrest/pgbackrest.conf", "secrets/pgbackrest.conf", True):
        errors.append("Check pgBackRest configuration mount")
    if (not app["image"].startswith("eduops-app:")
            or str(app["build"].get("args", {}).get("MIGRATION_REVIEW", "false")).lower() != "false"
            or env.get("EDUOPS_MIGRATION_ROOT")
            or any(v["target"].startswith("/srv/eduops-review") for v in app["volumes"])):
        errors.append("Use the standard app without migration review tools")
    if (app.get("read_only") is not True or "ALL" not in app.get("cap_drop", [])
            or "no-new-privileges:true" not in app.get("security_opt", [])
            or app.get("privileged") or app.get("cap_add")):
        errors.append("Check app runtime restrictions")
    migration = mode == "migrate"
    expected = "secrets/migrate" if migration else "secrets/app"
    if not bind(app, "/run/eduops-secrets", expected, True):
        errors.append("Check database credential mount and read-only mode")
    if (env.get("SPRING_DATASOURCE_USERNAME", "edu_app") != ("edu_migrate" if migration else "edu_app")
            or env.get("SPRING_FLYWAY_INIT_SQLS", "") != ("SET ROLE edu_owner" if migration else "")):
        errors.append("Check database role overrides")
    return errors


def credentials_separated(folder):
    groups = [
        ["db_admin", "grafana_admin", "monitor_password",
         "app/spring.datasource.password", "migrate/spring.datasource.password"],
        ["app/eduops.bao.encryption-role-id", "app/eduops.bao.decryption-role-id"],
        ["app/eduops.bao.encryption-secret-id", "app/eduops.bao.decryption-secret-id"],
    ]
    for group in groups:
        values = set()
        for name in group:
            path = folder / name
            if not path.is_file():
                return False
            raw = path.read_bytes()
            value = raw.strip()
            if (not re.fullmatch(rb"[^\r\n\x00]+(?:\r?\n)?", raw)
                    or not value or value.startswith(b"REPLACE_") or value in values):
                return False
            values.add(value)
    return True


def main():
    if sys.argv[1:] == ["webhook"]:
        return int(not webhook_valid(Path("secrets/alert_webhook")))
    if sys.argv[1:] == ["credentials"]:
        try:
            return int(not credentials_separated(Path("secrets")))
        except OSError:
            return 1
    try:
        mode, backup = sys.argv[1:]
        if mode not in ("runtime", "migrate", "alerts"):
            return 1
        errors = check(json.load(sys.stdin), mode, backup)
    except (ValueError, TypeError, KeyError, AttributeError, OSError):
        print("Invalid resolved Compose configuration", file=sys.stderr)
        return 1
    for error in errors:
        print(f"{mode}: {error}", file=sys.stderr)
    return int(bool(errors))


if __name__ == "__main__":
    sys.exit(main())
