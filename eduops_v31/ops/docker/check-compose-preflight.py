"""Validate resolved Compose settings from stdin. Never echo configuration values."""
import json
import sys
from pathlib import Path


def check(config, mode, backup):
    services = config["services"]
    app = services["app"]
    env = app["environment"]
    errors = []

    def bind(service, target, expected, readonly):
        mounts = [v for v in service["volumes"] if v["target"] == target]
        if len(mounts) != 1:
            return False
        mount = mounts[0]
        return (mount["type"] == "bind" and Path(mount["source"]) == Path(expected).absolute()
                and mount.get("read_only", False) is readonly)

    if not bind(services["db"], "/backup/pgbackrest", Path(backup) / "pgbackrest", False):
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
        ["db_admin", "app/spring.datasource.password", "migrate/spring.datasource.password"],
        ["app/eduops.bao.encryption-role-id", "app/eduops.bao.decryption-role-id"],
        ["app/eduops.bao.encryption-secret-id", "app/eduops.bao.decryption-secret-id"],
    ]
    for group in groups:
        values = set()
        for name in group:
            path = folder / name
            if not path.is_file():
                return False
            value = path.read_bytes().strip()
            if not value or value in values:
                return False
            values.add(value)
    return True


def main():
    if sys.argv[1:] == ["credentials"]:
        try:
            return int(not credentials_separated(Path("secrets")))
        except OSError:
            return 1
    try:
        mode, backup = sys.argv[1:]
        if mode not in ("runtime", "migrate"):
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
