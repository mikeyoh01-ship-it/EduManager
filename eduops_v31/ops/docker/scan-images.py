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


def docker(*args, timeout=None):
    return subprocess.check_output(["docker", *args], text=True, encoding="utf8", timeout=timeout).strip()


def scanner_limits(low_memory):
    if not low_memory:
        return []
    return ["--cpus=1", "--memory=1g", "--memory-swap=1g",
            "-e", "GOMAXPROCS=1", "-e", "GOMEMLIMIT=768MiB"]


def require_bao_inventory(results, family):
    if not family or not any(r.get("Class") == "os-pkgs" and r.get("Type") == family
                             and r.get("Packages") for r in results):
        raise ValueError("Missing OpenBao OS inventory")
    for result in results:
        if (result.get("Type") == "gobinary"
                and result.get("Target", "").lstrip("/") == "usr/bin/bao"
                and result.get("Packages")):
            return
    raise ValueError("Missing Go package inventory for /usr/bin/bao")


def inspect_image(ref, out, cache, libraries, require_bao=False, low_memory=False):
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
        data = docker("run", "--rm", "--pull=never", *scanner_limits(low_memory), "--network", "none", "-v", cache,
                      "-v", f"{archive}:/input.tar:ro", TRIVY, "image", "--input", "/input.tar",
                      "--offline-scan", "--skip-db-update", "--skip-java-db-update", "--no-progress",
                      "--cache-backend", "memory", "--timeout", "15m",
                      "--scanners", "vuln", "--pkg-types", "os,library" if libraries else "os",
                      "--list-all-pkgs", "--format", "json")
    report = json.loads(data)
    packages = [p for r in report.get("Results", []) for p in r.get("Packages", [])]
    if report["Metadata"].get("ImageID") not in config_ids or not packages:
        raise ValueError(f"Image ID mismatch or no OS package inventory for {ref}")
    if libraries and not any(r.get("Type") == "gobinary" and r.get("Packages") for r in report["Results"]):
        raise ValueError(f"No Go binary inventory for {ref}")
    if require_bao:
        require_bao_inventory(report["Results"], report["Metadata"].get("OS", {}).get("Family"))
    findings = [v for r in report["Results"] for v in r.get("Vulnerabilities", [])]
    file = out / (identity.split(":")[1] + ".json")
    file.write_bytes(data.encode())
    item = dict(image=ref, id=identity, platform=image["Os"] + "/" + image["Architecture"],
                os=report["Metadata"].get("OS", {}), packages=len(packages),
                severity=dict(Counter(v["Severity"] for v in findings)),
                withFix=dict(Counter(v["Severity"] for v in findings if v.get("FixedVersion"))),
                report=file.name, sha256=sha256(file.read_bytes()).hexdigest())
    if libraries:
        item["targets"] = [dict(target=r["Target"], type=r.get("Type"), packages=len(r["Packages"]))
                           for r in report["Results"] if r.get("Packages")]
    print(item["severity"], "with fix", item["withFix"], flush=True)
    return item


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--low-memory", action="store_true",
                        help="Limit each scanner container to 1 CPU and 1 GiB on small local hosts")
    parser.add_argument("--go-tools", action="store_true", help="Include libraries and require a Go binary inventory")
    parser.add_argument("--require-bao", action="store_true", help="Require Go package inventory for /usr/bin/bao")
    parser.add_argument("--cache-volume", default=CACHE.split(":")[0])
    parser.add_argument("--refresh-db", action="store_true", help="Pull pinned Trivy and update its DB before offline inspection")
    parser.add_argument("out", type=Path)
    parser.add_argument("images", nargs="+")
    args = parser.parse_args()
    if args.low_memory:
        try:
            docker("version", "--format", "{{.Server.Version}}", timeout=15)
        except (OSError, subprocess.SubprocessError):
            parser.error("Docker server unavailable or did not respond within 15 seconds. No scan started.")
    if args.require_bao:
        args.go_tools = True
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=False)
    if not args.cache_volume.replace("-", "").replace("_", "").isalnum():
        parser.error("Expected a named Docker cache volume")
    cache = args.cache_volume + ":/root/.cache/trivy"
    if args.refresh_db:
        docker("pull", TRIVY)
        docker("run", "--rm", "--pull=never", *scanner_limits(args.low_memory), "-v", cache, TRIVY,
               "image", "--download-db-only", "--no-progress")
    version = docker("run", "--rm", "--pull=never", "--network", "none", "-v", cache, TRIVY, "--version")
    print(version, flush=True)
    result = dict(scanner=TRIVY, version=version, started=datetime.now(timezone.utc).isoformat(),
                  scope="OS and application libraries" if args.go_tools else "OS packages only", complete=False, images=[])
    for ref in args.images:
        result["images"].append(inspect_image(ref, out, cache, args.go_tools, args.require_bao, args.low_memory))
        result["complete"] = len(result["images"]) == len(args.images)
        (out / "summary.json").write_text(json.dumps(result, indent=2), encoding="utf8")
    if any(i["severity"].get(s) for i in result["images"] for s in ("HIGH", "CRITICAL")):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
