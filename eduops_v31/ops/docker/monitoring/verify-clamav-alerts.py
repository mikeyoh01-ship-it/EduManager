"""Exercise FreshClam, node_exporter, Prometheus and Alertmanager on an internal Docker network."""
import argparse
import json
import subprocess
import tempfile
import time
import uuid
from contextlib import ExitStack
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROM = "prom/prometheus:v3.17.0"
AM = "prom/alertmanager@sha256:4e3d029e69c7f61dd53a2b31a3dc427a2b81736cffca185c0854075e07969e36"
CLAM = "clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd"


def docker(*args):
    return subprocess.check_output(["docker", *args], encoding="utf8", timeout=120).strip()


def notification(receiver, name, state):
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        for line in docker("logs", receiver).splitlines():
            if not line.startswith("{"):
                continue
            event = json.loads(line)
            if event["receiver"] != "operations" or event["status"] != state:
                continue
            for alert in event["alerts"]:
                labels = alert["labels"]
                if (alert["status"] == state and labels["alertname"] == name
                        and labels["instance"] == "clam-metrics:9100" and labels["job"] == "clamav"
                        and labels["severity"] == "critical" and alert["fingerprint"] and alert["startsAt"]):
                    print("Webhook:", name, state, flush=True)
                    return alert["fingerprint"], alert["startsAt"]
        time.sleep(2)
    raise TimeoutError(f"Missing {name} {state} notification")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", default=CLAM, help="Local ClamAV image (default: pinned official image)")
    args = parser.parse_args()
    rules = f"{HERE.parent / 'eduops.rules.yml'}:/etc/prometheus/eduops.rules.yml:ro"
    print(docker("run", "--rm", "--pull=never", "--network", "none", "-v", rules,
                 "-v", f"{HERE / 'rules.test.yml'}:/test.yml:ro", "--entrypoint", "/bin/promtool",
                 PROM, "test", "rules", "/test.yml"), flush=True)
    with ExitStack() as cleanup:
        tmp = Path(cleanup.enter_context(tempfile.TemporaryDirectory()))
        name = "eduops-clam-" + uuid.uuid4().hex
        network = docker("network", "create", "--internal", name)
        cleanup.callback(docker, "network", "rm", network)
        db, metrics = name + "-db", name + "-metrics"
        for volume in (db, metrics):
            docker("volume", "create", volume)
            cleanup.callback(docker, "volume", "rm", volume)

        def start(alias, *args):
            cid = docker("run", "-d", "--pull=never", "--network", network,
                         "--network-alias", alias, *args)
            cleanup.callback(docker, "rm", "-fv", cid)
            return cid

        clam = start("clam", "-v", db + ":/var/lib/clamav", "-v", metrics + ":/metrics",
                     "--entrypoint", "sleep", args.image, "900")
        start("mirror", "-v", db + ":/signatures:ro", "python:3.12-bookworm",
              "python", "-m", "http.server", "8000", "--directory", "/signatures")
        exporter = start("clam-metrics", "-v", metrics + ":/metrics:ro", "prom/node-exporter:v1.13.1",
                         "--collector.disable-defaults", "--collector.textfile", "--collector.textfile.directory=/metrics")

        def update(mirror, expected):
            output = docker("exec", clam, "sh", "-ec", """
printf 'DatabaseOwner clamav\nPrivateMirror http://%s\nMaxAttempts 1\n' "$1" >/tmp/check.conf
status=0
timeout 45 freshclam --config-file=/tmp/check.conf --stdout --update-db=daily >/tmp/update.log 2>&1 || status=$?
failed=0
if [ "$status" -ne 0 ]; then failed=1; fi
echo "eduops_clamav_update_failed $failed" >/metrics/state.tmp
echo "eduops_clamav_update_deadline_seconds $(( $(date +%s) + 3600 ))" >>/metrics/state.tmp
mv /metrics/state.tmp /metrics/state.prom
cat /tmp/update.log
echo "status=$status"
""", "sh", mirror)
            print(output, flush=True)
            if not output.endswith(f"status={expected}"):
                raise RuntimeError("Unexpected FreshClam result")

        receiver = start("receiver", "-v", f"{HERE / 'Receiver.java'}:/Receiver.java:ro",
                         "--entrypoint", "java", "maven:3.9-eclipse-temurin-21", "/Receiver.java")
        (tmp / "webhook").write_text("http://receiver:8099/test", encoding="utf8")
        start("alertmanager", "-v", f"{HERE / 'alertmanager.yml'}:/etc/alertmanager/alertmanager.yml:ro",
              "-v", f"{tmp / 'webhook'}:/run/secrets/alert_webhook:ro", AM,
              "--config.file=/etc/alertmanager/alertmanager.yml", "--cluster.listen-address=")
        config = (HERE.parent / "prometheus.yml").read_text(encoding="utf8").split("scrape_configs:")[0]
        config = config.replace("interval: 30s", "interval: 3s") + """scrape_configs:
  - job_name: clamav
    static_configs:
      - targets: ['clam-metrics:9100']
"""
        (tmp / "prometheus.yml").write_text(config, encoding="utf8")
        update("mirror:8000", 0)
        start("prometheus", "-v", rules, "-v", f"{tmp / 'prometheus.yml'}:/etc/prometheus/prometheus.yml:ro",
              "-v", f"{HERE / 'targets.json'}:/etc/prometheus/alertmanagers/targets.json:ro", PROM)

        def verify_recovery(alert, restore):
            incident = notification(receiver, alert, "firing")
            restore()
            if notification(receiver, alert, "resolved") != incident:
                raise RuntimeError(f"{alert} recovery did not match the original incident")

        update("127.0.0.1:1", 11)
        verify_recovery("EduOpsClamAVUpdateFailed", lambda: update("mirror:8000", 0))
        # Keep the successful result visible while simulating a missed run.
        docker("exec", clam, "sed", "-i", "s/^eduops_clamav_update_deadline_seconds .*/eduops_clamav_update_deadline_seconds 1/",
               "/metrics/state.prom")
        verify_recovery("EduOpsClamAVUpdateOverdue", lambda: update("mirror:8000", 0))
        # Simulate a writer emitting a raw exit code instead of a binary flag.
        docker("exec", clam, "sed", "-i", "s/^eduops_clamav_update_failed 0$/eduops_clamav_update_failed 11/",
               "/metrics/state.prom")
        verify_recovery("EduOpsClamAVUpdateResultInvalid", lambda: update("mirror:8000", 0))
        docker("exec", clam, "mv", "/metrics/state.prom", "/metrics/state.hidden")
        verify_recovery("EduOpsClamAVMetricMissing", lambda: update("mirror:8000", 0))
        docker("stop", "-t", "3", exporter)
        verify_recovery("EduOpsTargetDown", lambda: docker("start", exporter))


if __name__ == "__main__":
    main()
