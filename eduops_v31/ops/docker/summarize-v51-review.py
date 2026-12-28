"""Reconcile the selected V51 local reports. Does not authorize deployment."""
import argparse
import csv
import json
from collections import Counter
from pathlib import Path


SELECTION = {
    "runtime-split": ["eduops-app:runtime-qa-v51"],
    "hardened": ["eduops-web:roles-hardened-v51", "eduops-db:review-v51-1215"],
    "metrics": ["eduops-grafana:metrics-v51"],
    "current": [
        "eduops-bao:review-v51-p1", "clamav/clamav:1.5.5",
        "eduops-restic:review-v51-1215", "prom/prometheus:v3.17.0",
        "prom/alertmanager:v0.35.1", "prom/node-exporter:v1.13.1",
        "prometheuscommunity/postgres-exporter:v0.21.1",
    ],
}
LEVELS = ("CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN")


def read_rows(path):
    with path.open(encoding="utf-8-sig", newline="") as stream:
        return list(csv.DictReader(stream))


def summarize(root, selection=SELECTION):
    images, findings = {}, []
    versions = set()
    for source, names in selection.items():
        folder = root / source
        summary = json.loads((folder / "summary.json").read_bytes())
        if source == "current":
            records = list(summary["images"].values())
        else:
            report, = summary
            if not report["complete"]:
                raise ValueError(f"Incomplete scan in {folder}")
            records = [dict(item, **{k: report[k] for k in ("scanner", "version", "scope", "started")})
                       for item in report["images"]]
        rows = read_rows(folder / "findings.csv")
        packages = Counter(row["image"] for row in read_rows(folder / "packages.csv"))
        for name in names:
            item, = [record for record in records if record["image"] == name]
            versions.add((item["scanner"], item["version"]))
            selected = [row for row in rows if row["image"] == name]
            counts = Counter(row["severity"] for row in selected)
            if (name in images or packages[name] != item["packages"] or not packages[name]
                    or counts != Counter(item["severity"]) or counts.keys() - set(LEVELS)
                    or ("withFix" in item and Counter(r["severity"] for r in selected if r["fixed"])
                        != Counter(item["withFix"]))
                    or any(not r["advisory"] for r in selected)):
                raise ValueError(f"Inconsistent image results for {name}")
            images[name] = dict(source=source, **{k: item[k] for k in
                                ("id", "scope", "started", "packages", "severity", "sha256")})
            findings.extend(selected)
    if len(versions) != 1 or len({im["id"] for im in images.values()}) != len(images):
        raise ValueError("Different scan databases or duplicate image IDs")
    scanner, version = versions.pop()
    findings.sort(key=lambda r: (LEVELS.index(r["severity"]), r["advisory"], r["image"], r["package"]))
    priority = [r for r in findings if r["severity"] in ("CRITICAL", "HIGH")]
    totals = dict(packages=sum(im["packages"] for im in images.values()), rows=len(findings),
                  severity=Counter(r["severity"] for r in findings),
                  priorityRows=len(priority), priorityIds=len({r["advisory"] for r in priority}),
                  priorityRowsWithFix=sum(bool(r["fixed"]) for r in priority))
    return dict(scanner=scanner, version=version, totals=totals, images=images), findings


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    args = parser.parse_args()
    report, rows = summarize(args.root)
    out = args.root / "candidate"
    out.mkdir(exist_ok=True)
    (out / "summary.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf8")
    with (out / "findings.csv").open("w", newline="", encoding="utf-8-sig") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    # Keep review decisions outside generated files so reruns cannot erase approvals.
    groups = {}
    for row in rows:
        if row["severity"] in ("CRITICAL", "HIGH"):
            groups.setdefault(row["advisory"], []).append(row)
    with (out / "priority.csv").open("w", newline="", encoding="utf-8-sig") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(["severity", "advisory", "rows", "images", "packages", "reportedFixes"])
        for advisory, group in groups.items():
            fixes = sorted({r["package"] + " " + r["fixed"] for r in group if r["fixed"]})
            writer.writerow([group[0]["severity"], advisory, len(group),
                             " | ".join(sorted({r["image"] for r in group})),
                             " | ".join(sorted({r["package"] for r in group})), " | ".join(fixes)])
    print(json.dumps(report["totals"]))
