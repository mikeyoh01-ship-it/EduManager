"""Check local security reports. Return 1 for findings and 2 for incomplete evidence."""
import csv
from hashlib import sha256
import json
import os
import re
from collections import Counter
from pathlib import Path
import sys


def require(condition, message):
    if not condition:
        raise ValueError(message)


def summary(line):
    print(line)
    if os.getenv("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf8") as stream:
            print(line, file=stream)


def check_npm(report):
    counts = report["metadata"]["vulnerabilities"]
    packages = report["metadata"]["dependencies"]["total"]
    levels = ("info", "low", "moderate", "high", "critical")
    require(report["auditReportVersion"] == 2 and "error" not in report and packages > 0,
            "Invalid npm audit report")
    actual = Counter(item["severity"] for item in report["vulnerabilities"].values())
    require(counts["total"] == sum(actual.values()) and not actual.keys() - set(levels)
            and all(counts[s] == actual[s] for s in levels), "Inconsistent npm totals")
    summary(f"npm: {packages} dependencies, {counts['total']} affected, "
            f"{counts['high']} high, {counts['critical']} critical.")
    return bool(counts["high"] or counts["critical"])


REVIEW = Path(__file__).resolve().parents[3] / "output/security-v51/1215"


def check_sources(notices, review=REVIEW):
    missing = []
    for notice in notices:
        files = notice["embeddedSha256"]
        require(isinstance(files, dict) and all(name and re.fullmatch("[a-f0-9]{64}", digest)
                for name, digest in files.items()), "Invalid embedded notices")
        if not files:
            missing.append(notice)
    if not missing:
        return
    evidence = json.loads((review / "source-review.json").read_bytes())
    sources = {entry["purl"]: entry for entry in evidence["components"]}
    require(len(sources) == len(evidence["components"]), "Duplicate source records")
    for notice in missing:
        entry = sources[notice["purl"]]
        group, artifact = notice["purl"][len("pkg:maven/"):].split("/")
        name, version = artifact.split("@")
        url = f"https://repo.maven.apache.org/maven2/{group.replace('.', '/')}/{name}/{version}/{name}-{version}-sources.jar"
        require(entry["jarSha256"] == notice["jarSha256"] and entry["declared"] == notice["declared"]
                and entry["sources"] == url and re.fullmatch("[a-f0-9]{64}", entry["sourceSha256"]),
                "Source evidence differs from packaged library")
    hashes = {item["file"]: item["sha256"] for item in evidence["upstream"]}
    require(set(hashes) == {"client_java-LICENSE.txt", "client_java-NOTICE.txt",
                            "SparseBitSet-LICENSE.txt", "protobuf-LICENSE.txt"}
            and len(evidence["upstream"]) == len(hashes), "Unexpected upstream evidence")
    hashes["curvesapi-BSD.txt"] = "c50055ef8d22659729fbb103c8c9ccb9d409a4ed47d8391bd11463ec0c4e2c54"
    for filename, digest in hashes.items():
        require(sha256((review / filename).read_bytes()).hexdigest() == digest, "Notice checksum mismatch")
    summary(f"Maven: {len(missing)} libraries without embedded notices matched source records. "
            "Distribution approval remains pending.")


def check_maven(folder):
    components = json.loads((folder / "application.cdx.json").read_bytes())["components"]
    maven = [c for c in components if c["purl"].startswith("pkg:maven/")]
    require(maven and any(c["purl"].startswith("pkg:npm/") for c in components)
            and all(c["licenses"] for c in components), "Incomplete inventory or license declarations")
    notices = json.loads((folder / "backend-notices.json").read_bytes())
    require(Counter((c["purl"], c["hashes"][0]["content"]) for c in maven)
            == Counter((n["purl"], n["jarSha256"]) for n in notices), "Notice inventory mismatch")
    check_sources(notices)
    osv = json.loads((folder / "osv.json").read_bytes())
    require(osv["checked"] == len(maven) and isinstance(osv["findings"], dict),
            "Incomplete Maven advisory results")
    coordinates = {f"{c['group']}:{c['name']}@{c['version']}" for c in maven}
    require(all(k in coordinates and isinstance(v, list) and v and all(a["id"] for a in v)
                for k, v in osv["findings"].items()), "Unexpected OSV package or advisory")
    summary(f"Maven: {len(maven)} libraries, {len(osv['findings'])} affected. "
            f"Runtime inventory: {len(components)} components.")
    return bool(osv["findings"])


def bao_binary(row):
    return row.get("type") == "gobinary" and row.get("target") in ("usr/bin/bao", "/usr/bin/bao")


def summarize_bao(packages, findings):
    require(all(row.get("type") and row.get("target") for row in packages + findings),
            "Missing OpenBao scan target")
    inventory = {(row["package"], row["version"]) for row in packages if bao_binary(row)}
    require(any(name == "stdlib" and version for name, version in inventory),
            "Missing Go runtime version for bao")
    blocked = [row for row in findings if bao_binary(row) and row["severity"] in ("HIGH", "CRITICAL")]
    require(all((row["package"], row["installed"]) in inventory for row in blocked),
            "OpenBao finding does not match binary inventory")
    # Only emit known module names and validated versions into the Actions summary.
    for module in ("github.com/go-jose/go-jose/v3", "github.com/go-jose/go-jose/v4",
                   "golang.org/x/net", "stdlib"):
        versions = sorted(version for name, version in inventory if name == module)
        display = [v if re.fullmatch(r"v?[0-9]+(?:\.[0-9]+){2}", v) else "other" for v in versions]
        rows = [row for row in blocked if row["package"] == module]
        fixed = sum(bool(row["fixed"].strip()) for row in rows)
        summary(f"- bao {module} ({', '.join(display) or 'not listed'}): "
                f"blocking rows {len(rows)}, with a listed fix {fixed}.")


def image_annotation(findings):
    rows = [r for r in findings if r["severity"] in ("CRITICAL", "HIGH")]
    if not rows:
        return ""
    ids = {r["advisory"] for r in rows}
    # Do not interpolate raw scanner fields into GitHub workflow commands.
    safe = sorted(key for key in ids if re.fullmatch(
        r"(?:CVE|GO)-[0-9]{4}-[0-9]{4,12}|GHSA-[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}", key))
    shown = safe[:10]
    if len(shown) < len(ids):
        shown.append(f"{len(ids) - len(shown)} more in findings.csv")
    counts = Counter(r["severity"] for r in rows)
    fixed = sum(bool(r["fixed"].strip()) for r in rows)
    return (f"{counts['CRITICAL']} critical, {counts['HIGH']} high, "
            f"{len(ids)} unique blocking advisories, {fixed} of {len(rows)} rows with a listed fix. "
            + ", ".join(shown))


def check_image(folder, tag, candidate=None):
    return bool(review_image(folder, tag, candidate))


def review_image(folder, tag, candidate=None):
    report, = json.loads((folder / "summary.json").read_bytes())
    item, = report["images"]
    require(report["complete"] is True and item["image"] == tag and item["packages"] > 0,
            "Missing or unexpected image")
    def read(name, columns, required):
        with (folder / name).open(encoding="utf-8-sig", newline="") as stream:
            reader = csv.DictReader(stream, strict=True)
            require(reader.fieldnames in (columns, columns + ["type", "target"]),
                    "Missing or invalid image report header")
            rows = list(reader)
            require(all(None not in row and None not in row.values()
                        and all(row[key].strip() for key in required) for row in rows),
                    "Invalid image report row")
            return rows
    packages = read("packages.csv", ["image", "package", "version", "arch", "licenses"], ["package"])
    findings = read("findings.csv", ["image", "severity", "advisory", "package", "installed", "fixed"],
                    ["advisory", "package"])
    counts = Counter(row["severity"] for row in findings)
    fixes = Counter(row["severity"] for row in findings if row["fixed"].strip())
    require(all(row["image"] == tag for row in packages + findings)
            and len(packages) == item["packages"] and counts == Counter(item["severity"])
            and isinstance(item["withFix"], dict) and fixes == Counter(item["withFix"])
            and not counts.keys() - {"CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN"},
            "Image inventory or advisory counts disagree")
    targets = item.get("targets", [])
    repository = tag.partition(":")[0]
    if candidate is not None:
        require(re.fullmatch(r"sha256:[0-9a-f]{64}", tag) and item.get("id") == tag,
                "Expected matching pinned PostgreSQL image ID")
        repository = "eduops-" + candidate
    elif tag.startswith("sha256:"):
        require(not any(re.fullmatch(r"postgresql-[0-9]+", row["package"]) for row in packages),
                "Specify the expected PostgreSQL candidate for a pinned image")
    db_release = {
        "eduops-db-bookworm": ("debian", "12"),
        "eduops-db-noble": ("ubuntu", "24.04"),
        "eduops-db-resolute-review": ("ubuntu", "26.04"),
    }.get(repository)
    require(candidate is None or db_release is not None, "Unknown PostgreSQL candidate")
    if tag.startswith("eduops-db:resolute-review-"):
        db_release = ("ubuntu", "26.04")
    postgres = db_release is not None
    clamav = tag.startswith(("clamav/clamav:", "eduops-clamav:"))
    bao = tag.startswith("eduops-bao:ci-") or any(map(bao_binary, targets + packages + findings))
    product = "ClamAV" if clamav else "PostgreSQL" if postgres else "OpenBao"
    if postgres or clamav:
        family = "alpine" if clamav else db_release[0]
        require(item["os"]["Family"] == family
                and all(row.get("type") == family and row.get("target", "").strip()
                        and row["version"].strip() for row in packages)
                and len({row["target"] for row in packages}) == 1,
                f"Invalid {product} OS inventory")
    if postgres:
        release = db_release[1]
        require(re.fullmatch(re.escape(release) + r"(?:\.[0-9]+)*", item["os"].get("Name", "")),
                f"Unexpected PostgreSQL OS release, expected {family} {release}")
        servers = [row["version"] for row in packages if row["package"] == "postgresql-17"]
        require(servers and all(re.fullmatch(r"(?:[0-9]+:)?17\.[0-9]+(?:[-+~].+)?", v) for v in servers),
                "Missing or inconsistent PostgreSQL 17 package")
    if bao:
        actual = Counter((row.get("type"), row.get("target")) for row in packages)
        expected = {(row["type"], row["target"]): row["packages"] for row in targets}
        require(len(expected) == len(targets) and actual == expected, "OpenBao target counts disagree")
        family = item.get("os", {}).get("Family")
        require(family and family != "gobinary" and any(
            row["type"] == family and row["target"].strip() and row["version"].strip()
            for row in packages), "Missing OpenBao OS inventory")
    if bao or postgres or clamav:
        inventory = {(row["type"], row["target"], row["package"], row["version"])
                     for row in packages}
        require(all((row.get("type"), row.get("target"), row["package"], row["installed"])
                    in inventory for row in findings),
                f"{product} finding does not match target inventory")
    if bao:
        summarize_bao(packages, findings)
    if clamav:
        summary("ClamAV: Alpine OS packages only. Engine and signature freshness not verified.")
    summary(f"Image: {len(packages)} package rows, {counts['CRITICAL']} critical, "
            f"{counts['HIGH']} high, {counts['UNKNOWN']} unclassified.")
    details = image_annotation(findings)
    if details:
        summary(details)
    return details


def main(args):
    kind, path, *extra, status = args
    folder = Path(path)
    details = ""
    if kind == "image":
        tag, *candidate = extra
        require(len(candidate) <= 1, "Unexpected image arguments")
        details = review_image(folder, tag, *candidate)
        blocked = bool(details)
    elif kind == "npm":
        blocked = check_npm(json.loads((folder / "npm-audit.json").read_bytes()))
    elif kind == "maven":
        blocked = check_maven(folder)
    else:
        raise ValueError("Unknown check")
    require(int(status) == int(blocked), "Scanner exit status disagrees with evidence")
    if blocked:
        print(f"::error::{kind} findings require review" + (f". {details}" if details else ""))
    return int(blocked)


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (OSError, ValueError, KeyError, TypeError, IndexError, AttributeError, csv.Error):
        print("::error::Security check incomplete or inconsistent. Inspect scanner logs.", file=sys.stderr)
        sys.exit(2)
