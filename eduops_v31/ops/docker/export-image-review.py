"""Collect verified local scan results without Docker history, environment or layer contents."""
import argparse
import csv
import hashlib
import json
from pathlib import Path


def package_version(package, ecosystem):
    version = package.get("Version", "")
    if ecosystem in ("debian", "ubuntu"):
        if package.get("Epoch"):
            version = f"{package['Epoch']}:{version}"
        if package.get("Release"):
            version += "-" + package["Release"]
    return version


def collect(folder):
    summary = json.loads((folder / "summary.json").read_bytes())
    if not summary["complete"]:
        raise ValueError(f"Incomplete scan: {folder}")
    for image in summary["images"]:
        raw = (folder / image["report"]).read_bytes()
        if hashlib.sha256(raw).hexdigest() != image["sha256"]:
            raise ValueError("Report digest mismatch")
        yield image, json.loads(raw)["Results"], summary


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--targets", action="store_true", help="Include package ecosystem and binary path")
    parser.add_argument("out", type=Path)
    parser.add_argument("scans", nargs="+", type=Path)
    args = parser.parse_args()
    inventory, findings, summaries = [], [], []
    for folder in args.scans:
        for image, results, summary in collect(folder):
            if summary not in summaries:
                summaries.append(summary)
            pinned_db = image["image"].startswith("sha256:") and any(
                p["Name"] == "postgresql-17" for r in results for p in r.get("Packages", []))
            for result in results:
                target = [result.get("Type", ""), result["Target"]] if args.targets else []
                for package in result.get("Packages", []):
                    version = package.get("Version", "")
                    if pinned_db or image["image"].startswith(("eduops-backend:", "eduops-db-bookworm:", "eduops-db-noble:",
                                                  "eduops-db-resolute-review:", "eduops-db:resolute-review-")):
                        version = package_version(package, result.get("Type"))
                    inventory.append([image["image"], package["Name"], version,
                                      package.get("Arch", ""), " | ".join(package.get("Licenses", []))] + target)
                for vuln in result.get("Vulnerabilities", []):
                    findings.append([image["image"], vuln["Severity"], vuln["VulnerabilityID"],
                                     vuln["PkgName"], vuln["InstalledVersion"], vuln.get("FixedVersion", "")] + target)
    args.out.mkdir(parents=True, exist_ok=True)
    for name, header, rows in [
            ("packages", ["image", "package", "version", "arch", "licenses"], inventory),
            ("findings", ["image", "severity", "advisory", "package", "installed", "fixed"], findings)]:
        with (args.out / (name + ".csv")).open("w", encoding="utf-8-sig", newline="") as output:
            writer = csv.writer(output)
            writer.writerow(header + (["type", "target"] if args.targets else []))
            for row in sorted(rows):
                writer.writerow(["'" + v if v.startswith(("=", "+", "-", "@")) else v for v in row])
    (args.out / "summary.json").write_text(json.dumps(summaries, indent=2), encoding="utf8")
    print(f"{len(inventory)} package rows, {len(findings)} advisory/package rows")


if __name__ == "__main__":
    main()
