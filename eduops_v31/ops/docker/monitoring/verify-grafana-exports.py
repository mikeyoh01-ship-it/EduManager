"""Exercise the offline checker against a disposable, network-isolated Grafana."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import time


HERE = Path(__file__).resolve().parent
IMAGE = "eduops-grafana:prometheus-1341"


def docker(*args, body=None):
    return subprocess.check_output(["docker", *args], input=body, timeout=90)


def exercise(container, folder):
    def request(path, payload=None):
        options = [] if payload is None else ["-H", "Content-Type: application/json", "--data-binary", "@-"]
        flags = "-fs" if path == "health" else "-fsS"
        return docker("exec", "-i", container, "curl", flags, "--max-time", "10",
                      "-u", "fixture:fixture-grafana", *options, "http://127.0.0.1:3000/api/" + path,
                      body=None if payload is None else json.dumps(payload).encode())

    for _ in range(60):
        try:
            if json.loads(request("health"))["database"] == "ok":
                break
        except subprocess.CalledProcessError:
            pass
        time.sleep(2)
    else:
        raise RuntimeError("Grafana did not start")

    sources, alerts, dashboard = (folder / name for name in ("sources.json", "alerts.json", "dashboard.json"))
    sources.write_bytes(request("datasources"))
    alerts.write_bytes(request("v1/provisioning/alert-rules"))
    source, = json.loads(sources.read_bytes())
    rule, = json.loads(alerts.read_bytes())
    if (source["uid"] != "eduops-test" or rule["uid"] != "export-check"
            or rule.get("isPaused") is not True
            or {q["datasourceUid"] for q in rule["data"]} != {"eduops-test", "__expr__"}):
        raise RuntimeError("Unexpected datasource or alert fixture")
    for uid, expected in (("eduops-test", 0), ("missing-source", 1)):
        ref = {"type": "prometheus", "uid": uid}
        model = {"uid": "review-" + uid, "title": "Review " + uid, "schemaVersion": 41,
                 "panels": [{"id": 1, "title": "Health", "type": "timeseries", "datasource": ref,
                             "targets": [{"refId": "A", "expr": "up", "datasource": ref}]}]}
        request("dashboards/db", {"dashboard": model})
        dashboard.write_bytes(request("dashboards/uid/" + model["uid"]))
        if json.loads(dashboard.read_bytes())["dashboard"]["panels"][0]["datasource"] != ref:
            raise RuntimeError("Dashboard datasource changed during round trip")
        result = subprocess.run([sys.executable, "-B", HERE.parent / "check-grafana-sources.py",
                                 "--sources", sources, "--alerts", alerts, dashboard],
                                capture_output=True, timeout=30)
        print(result.stdout.decode().strip())
        if result.returncode != expected or (expected and b"dashboard[0]:" not in result.stdout):
            raise RuntimeError("Unexpected Grafana export review result")


def main():
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        provision = "/etc/grafana/provisioning"
        container = docker("run", "--rm", "--pull=never", "--network", "none", "-d",
                           "-e", "GF_SECURITY_ADMIN_USER=fixture",
                           "-e", "GF_SECURITY_ADMIN_PASSWORD=fixture-grafana",
                           "-e", "GF_PLUGINS_PREINSTALL_DISABLED=true",
                           "-v", f"{HERE / 'datasource.yml'}:{provision}/datasources/test.yml:ro",
                           "-v", f"{HERE / 'export-alert.yml'}:{provision}/alerting/test.yml:ro",
                           IMAGE).decode().strip()
        try:
            exercise(container, folder)
        finally:
            docker("stop", "-t", "3", container)
    print("Grafana export checks passed.")


if __name__ == "__main__":
    main()
