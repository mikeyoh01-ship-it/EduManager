"""Compare archived V51 candidate scans by service and advisory. Never approves deployment."""
import argparse
from collections import Counter, defaultdict
import csv
from io import StringIO
import json
from pathlib import Path
import runpy


review = runpy.run_path(str(Path(__file__).with_name("summarize-v51-review.py")))
ROOT = Path(__file__).resolve().parents[3] / "output/security-v51"
BAO = "sha256:02d3c47ff969828f1e5731a54ccedfa1ee1156692a0b9204c251bee19f4ebe2d"
SELECTION = {
    "1228-metrics/report": ["eduops-backend:metrics-1228"],
    "1228-db/noble-report": ["eduops-db-noble:review-1228"],
    "1228-bao/report": [BAO],
    "1228-comparison/os": ["eduops-web:candidate-619d2ed-busybox", "eduops-clamav:review-1223"],
    "1228-comparison/monitor": ["prom/alertmanager:v0.35.1", "prom/node-exporter:v1.13.1",
                                "prometheuscommunity/postgres-exporter:v0.21.1",
                                "prom/prometheus:v3.17.0"],
    "1228-comparison/grafana": ["eduops-grafana:metrics-1228"],
    "1228-comparison/restic": ["eduops-restic:review-1228"],
}
REPLACEMENTS = {
    "eduops-app:runtime-qa-v51": "eduops-backend:metrics-1228",
    "eduops-web:roles-hardened-v51": "eduops-web:candidate-619d2ed-busybox",
    "eduops-db:review-v51-1215": "eduops-db-noble:review-1228",
    "eduops-bao:review-v51-p1": BAO,
    "clamav/clamav:1.5.5": "eduops-clamav:review-1223",
    "eduops-restic:review-v51-1215": "eduops-restic:review-1228",
    "eduops-grafana:metrics-v51": "eduops-grafana:metrics-1228",
}
PRIORITY = {"CRITICAL", "HIGH"}


def group(rows):
    groups = defaultdict(list)
    for row in rows:
        groups[row["image"], row["advisory"]].append(row)
    return groups


def levels(rows):
    return " | ".join(s for s in review["LEVELS"] if any(r["severity"] == s for r in rows))


def compare(old_rows, new_rows, mapping):
    old, new = group(old_rows), group(new_rows)
    result = []
    for old_name, new_name in sorted(mapping.items()):
        ids = {key for groups, name in ((old, old_name), (new, new_name))
               for (image, key), rows in groups.items()
               if image == name and any(r["severity"] in PRIORITY for r in rows)}
        for key in sorted(ids):
            before, after = old.get((old_name, key), []), new.get((new_name, key), [])
            prior = [r for r in before if r["severity"] in PRIORITY]
            active = [r for r in after if r["severity"] in PRIORITY]
            if active:
                state = "retained" if prior else ("raised" if before else "new")
            elif not after:
                state = "not-detected"
            elif any(r["severity"] == "UNKNOWN" for r in after):
                state = "unclassified"
            else:
                state = "lower"
            result.append(dict(advisory=key, before=old_name, after=new_name, status=state,
                               priorSeverity=levels(before), currentSeverity=levels(after),
                               priorPriorityRows=len(prior), currentPriorityRows=len(active),
                               currentPackages=" | ".join(sorted({r["package"] for r in after})),
                               listedFixes=" | ".join(sorted({r["package"] + " " + r["fixed"]
                                                               for r in active if r["fixed"]}))))
    return result


def verify_refresh(root, report):
    old_names = ["eduops-grafana:metrics-v51", "eduops-restic:review-v51-1215"]
    old, _ = review["summarize"](root, {"1228-comparison/monitor": old_names})
    if (old["scanner"], old["version"]) != (report["scanner"], report["version"]):
        raise ValueError("Mixed scanner versions in refresh")
    refresh = {}
    for name in old_names:
        replacement = REPLACEMENTS[name]
        before, after = old["images"][name], report["images"][replacement]
        def inventory(item, tag):
            rows = review["read_rows"](root / item["source"] / "packages.csv")
            return Counter((r["target"], r["package"], r["version"]) for r in rows
                           if r["image"] == tag and r["type"] == "gobinary")
        packages = inventory(before, name)
        if not packages or packages != inventory(after, replacement):
            raise ValueError(f"Go module inventory changed for {name}")
        refresh[name] = dict(previousId=before["id"], candidate=replacement,
                             previousSeverity=before["severity"], candidateSeverity=after["severity"],
                             matchedGoRows=sum(packages.values()))
    return refresh


def validate_targets(root, selection=SELECTION):
    for source in selection:
        folder = root / source
        report, = json.loads((folder / "summary.json").read_bytes())
        if report["scope"] != "OS and application libraries":
            continue
        packages = review["read_rows"](folder / "packages.csv")
        findings = review["read_rows"](folder / "findings.csv")
        expected = {(i["image"], t["type"], t["target"]): t["packages"]
                    for i in report["images"] for t in i["targets"]}
        actual = Counter((r["image"], r["type"], r["target"]) for r in packages)
        if actual != expected or not all(any(k[0] == name and k[1] == "gobinary" for k in actual)
                                        for name in selection[source]):
            raise ValueError(f"Missing or inconsistent scan targets: {source}")
        inventory = {(r["image"], r["type"], r["target"], r["package"], r["version"]) for r in packages}
        if any((r["image"], r["type"], r["target"], r["package"], r["installed"]) not in inventory
               for r in findings):
            raise ValueError(f"Finding does not match installed package: {source}")


def component_review(findings):
    """Group only targets with identical advisory and fix information."""
    by_target = defaultdict(dict)
    for row in findings:
        if row["severity"] not in (*PRIORITY, "UNKNOWN"):
            continue
        key = tuple(row[k] for k in ("image", "severity", "type", "package", "installed", "target"))
        entries = by_target[key]
        if row["advisory"] in entries:
            raise ValueError(f"Duplicate advisory for {key}")
        entries[row["advisory"]] = row["fixed"]
    groups = defaultdict(list)
    for (*component, target), entries in by_target.items():
        groups[(*component, tuple(sorted(entries.items())))].append(target)
    output = StringIO()
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(["image", "severity", "type", "package", "installed", "targetCount",
                     "findingCount", "advisoryAndScannerFix", "targets"])
    for (*component, entries), targets in sorted(groups.items()):
        fixes = " | ".join(f"{name}: {fix or 'not listed'}" for name, fix in entries)
        writer.writerow([*component, len(targets), len(entries) * len(targets),
                         fixes, " | ".join(sorted(targets))])
    return output.getvalue().encode()


def generate(root):
    base, old = review["summarize"](root / "1215")
    archived = root / "1215/candidate"
    if base != json.loads((archived / "summary.json").read_bytes()):
        raise ValueError("Baseline summary differs")
    baseline = review["read_rows"](archived / "priority.csv")
    counts = Counter(r["advisory"] for r in old if r["severity"] in PRIORITY)
    if len(counts) != 44 or len(baseline) != 44 or counts != {r["advisory"]: int(r["rows"]) for r in baseline}:
        raise ValueError("Baseline priority list differs")
    report, new = review["summarize"](root, SELECTION)
    validate_targets(root)
    mapping = {name: REPLACEMENTS.get(name, name) for name in base["images"]}
    if len(mapping) != 11 or len(report["images"]) != 11 or set(mapping.values()) != set(report["images"]):
        raise ValueError("Incomplete service comparison")
    for name, target in mapping.items():
        prior, current = base["images"][name], report["images"][target]
        if prior["scope"] != current["scope"] or (name == target and prior["id"] != current["id"]):
            raise ValueError(f"Changed scope or reused tag: {name}")
    rows = compare(old, new, mapping)
    previous = set(counts)
    current = {r["advisory"] for r in rows if r["currentPriorityRows"]}
    report.update(distributionApproved=False, baselinePriorityIds=len(previous),
                  refreshedImages=verify_refresh(root, report),
                  unclassified=[r for r in new if r["severity"] == "UNKNOWN"],
                  baselineScannerVersion=base["version"],
                  retainedIds=sorted(previous & current), newlyPrioritizedIds=sorted(current - previous),
                  noLongerPriorityIds=sorted(previous - current), serviceStatuses=Counter(r["status"] for r in rows))
    output = StringIO()
    writer = csv.DictWriter(output, fieldnames=list(rows[0]), lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return {"comparison.json": (json.dumps(report, indent=2) + "\n").encode(),
            "priority-changes.csv": output.getvalue().encode(),
            "component-review.csv": component_review(new)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--create", action="store_true")
    args = parser.parse_args()
    outputs = generate(ROOT)
    folder = ROOT / "1228-comparison/candidate"
    if args.create:
        folder.mkdir(exist_ok=True)
    for name, data in outputs.items():
        path = folder / name
        if args.create:
            with path.open("xb") as stream:
                stream.write(data)
        elif path.read_bytes() != data:
            parser.error(f"Archived comparison differs: {name}")
    print(json.loads(outputs["comparison.json"])["totals"], "Distribution pending.")
