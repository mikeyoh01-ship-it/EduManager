"""Scan immutable local Docker image IDs offline after refreshing Trivy's database."""
import argparse
from collections import Counter
from datetime import datetime, timezone
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import tarfile
import tempfile

TRIVY = "aquasec/trivy@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36"
CACHE = "eduops-review-trivy:/root/.cache/trivy"


def docker(*args):
    return subprocess.check_output(["docker", *args], text=True, encoding="utf8").strip()


def inspect_image(ref, out):
    image = json.loads(docker("image", "inspect", ref))[0]
    identity = image["Id"]
    print(ref, identity, flush=True)
    with tempfile.TemporaryDirectory(dir=out) as tmp:
        archive = Path(tmp) / "image.tar"
        docker("image", "save", "-o", str(archive), identity)
        with tarfile.open(archive) as tar:
            manifest = json.load(tar.extractfile("manifest.json"))
            config_ids = {"sha256:" + sha256(tar.extractfile(entry["Config"]).read()).hexdigest()
                          for entry in manifest}
        data = docker("run", "--rm", "--pull=never", "--network", "none", "-v", CACHE,
                      "-v", f"{archive}:/input.tar:ro", TRIVY, "image", "--input", "/input.tar",
                      "--offline-scan", "--skip-db-update", "--skip-java-db-update", "--no-progress",
                      "--cache-backend", "memory", "--timeout", "15m",
                      "--scanners", "vuln", "--pkg-types", "os", "--list-all-pkgs", "--format", "json")
    report = json.loads(data)
    packages = [p for r in report.get("Results", []) for p in r.get("Packages", [])]
    if report["Metadata"].get("ImageID") not in config_ids or not packages:
        raise ValueError(f"Image ID mismatch or no OS package inventory for {ref}")
    findings = [v for r in report["Results"] for v in r.get("Vulnerabilities", [])]
    file = out / (identity.split(":")[1] + ".json")
    file.write_bytes(data.encode())
    item = dict(image=ref, id=identity, platform=image["Os"] + "/" + image["Architecture"],
                os=report["Metadata"]["OS"], packages=len(packages),
                severity=dict(Counter(v["Severity"] for v in findings)),
                withFix=dict(Counter(v["Severity"] for v in findings if v.get("FixedVersion"))),
                report=file.name, sha256=sha256(file.read_bytes()).hexdigest())
    print(item["severity"], "with fix", item["withFix"], flush=True)
    return item


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("out", type=Path)
    parser.add_argument("images", nargs="+")
    args = parser.parse_args()
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=False)
    version = docker("run", "--rm", "--pull=never", "--network", "none", "-v", CACHE, TRIVY, "--version")
    print(version, flush=True)
    result = dict(scanner=TRIVY, version=version, started=datetime.now(timezone.utc).isoformat(),
                  scope="OS packages only", complete=False, images=[])
    for ref in args.images:
        result["images"].append(inspect_image(ref, out))
        result["complete"] = len(result["images"]) == len(args.images)
        (out / "summary.json").write_text(json.dumps(result, indent=2), encoding="utf8")
    if any(i["severity"].get(s) for i in result["images"] for s in ("HIGH", "CRITICAL")):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
