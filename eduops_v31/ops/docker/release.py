"""Switch only a compatible app/web pair on an existing Linux Compose host."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time

SERVICES = ("app", "web")
TAG = r"[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}"
BASE = ["docker", "compose", "--env-file", ".env", "-f", "compose.yaml", "-f", "compose.backup.yaml"]


def run(command, tag, timeout=45):
    # Avoid printing resolved environment variables, response bodies or tokens.
    return subprocess.run(command, env=dict(os.environ, EDUOPS_TAG=tag), check=True,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout,
                          encoding="utf-8").stdout.strip()


def images(base, tag):
    config = json.loads(run(base + ["config", "--format", "json"], tag))
    result = {}
    for service in SERVICES:
        ref = config["services"][service]["image"]
        if ref != f"eduops-{service}:{tag}":
            raise ValueError("Unexpected resolved image")
        result[service] = run(["docker", "image", "inspect", "--format", "{{.Id}}", ref], tag)
        if not re.fullmatch(r"sha256:[a-f0-9]{64}", result[service]):
            raise ValueError("Invalid image ID")
    return result


def verify(base, tag, expected):
    for service in SERVICES:
        cid = run(base + ["ps", "-q", service], tag)
        if not re.fullmatch(r"[a-f0-9]{64}", cid):
            raise ValueError("Expected one running container per service")
        if run(["docker", "inspect", "--format", "{{.Image}}", cid], tag) != expected[service]:
            raise ValueError("Running image differs from approved tag")
    run(base + ["exec", "-T", "web", "httpd", "-t"], tag)
    probe = """set -eu
curl -fs --max-time 4 http://127.0.0.1:8081/actuator/health/readiness >/dev/null
curl -fs --max-time 4 http://web:8080/ | grep -q /assets/
curl -fs --max-time 4 http://web:8080/api/auth/csrf | grep -q token"""
    for attempt in range(5):
        try:
            run(base + ["exec", "-T", "app", "sh", "-ec", probe], tag)
            return
        except subprocess.CalledProcessError:
            if attempt == 4:
                raise
            time.sleep(2)


def activate(base, tag, expected):
    if images(base, tag) != expected:
        raise ValueError("Tag changed during release")
    run(base + ["up", "-d", "--no-deps", "--no-build", "--pull", "never",
                "--force-recreate", "--wait", "--wait-timeout", "180", *SERVICES], tag, 240)
    verify(base, tag, expected)


def switch(base, previous, target, apply, commit):
    if previous == target or not all(re.fullmatch(TAG, t) for t in (previous, target)):
        raise ValueError("Invalid release pair")
    old = images(base, previous)
    new = images(base, target)
    verify(base, previous, old)
    print(json.dumps({"previous": old, "target": new}), flush=True)
    if not apply:
        print("Dry run only. No containers changed.")
        return 0
    try:
        activate(base, target, new)
        commit()
    except (Exception, KeyboardInterrupt):
        print("Release failed. Checking previous images for rollback.", file=sys.stderr)
        try:
            activate(base, previous, old)
        except (Exception, KeyboardInterrupt):
            print("Rollback unverified. Stop rollout and inspect both services.", file=sys.stderr)
            return 3
        print("Previous images restored and verified.", file=sys.stderr)
        return 2
    print("Release verified.")
    return 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("tag")
    parser.add_argument("--apply", action="store_true", help="Switch after release approval and compatibility review")
    args = parser.parse_args()
    if sys.platform != "linux" or not re.fullmatch(TAG, args.tag):
        parser.error("Expected Linux Compose host and a valid local release tag")
    import fcntl
    os.chdir(Path(__file__).resolve().parent)
    with open(__file__, "rb") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        env = Path(".env")
        if env.is_symlink() or "EDUOPS_TAG" in os.environ:
            raise ValueError("Use the deployment .env only")
        raw = env.read_bytes()
        pattern = rb"(?m)^EDUOPS_TAG=(" + TAG.encode() + rb")(?=\r?$)"
        previous, = re.findall(pattern, raw)
        if len(re.findall(rb"(?m)^[ \t]*(?:export[ \t]+)?EDUOPS_TAG[ \t]*=", raw)) != 1:
            raise ValueError("Ambiguous release tag")
        subprocess.run(["bash", "./preflight.sh"], check=True)

        def commit():
            if env.read_bytes() != raw:
                raise ValueError("Deployment configuration changed")
            stat = env.stat()
            with tempfile.NamedTemporaryFile(dir=".", delete=False) as tmp:
                path = Path(tmp.name)
            try:
                with path.open("wb") as out:
                    out.write(re.sub(pattern, b"EDUOPS_TAG=" + args.tag.encode(), raw))
                    out.flush()
                    os.fsync(out.fileno())
                    os.fchown(out.fileno(), stat.st_uid, stat.st_gid)
                    os.fchmod(out.fileno(), stat.st_mode & 0o777)
                os.replace(path, env)
            finally:
                if path.exists():
                    path.unlink()

        return switch(BASE, previous.decode(), args.tag, args.apply, commit)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError, subprocess.SubprocessError):
        sys.exit("Release prerequisites failed. Check .env, local tags, Compose and running services.")
