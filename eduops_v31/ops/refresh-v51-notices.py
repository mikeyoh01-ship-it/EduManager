"""Reconcile the 1218 scan IDs with new V51 review archives. No deployment approval."""
import argparse
from collections import Counter
import csv
from datetime import datetime, timezone
from hashlib import sha256
import io
import json
from pathlib import Path
import runpy
import subprocess
import tempfile
import zlib
from zipfile import BadZipFile, ZipFile, ZipInfo, ZIP_DEFLATED

OPS = Path(__file__).resolve().parent
review = runpy.run_path(str(OPS / "review-v51-notices.py"))
app = runpy.run_path(str(OPS / "package-notices.py"))
go = runpy.run_path(str(OPS / "go-notices.py"))
go["DIRECT"].update({
    ("stdlib", "v1.27.5"): "golang/go/go1.27.5/LICENSE",
    ("github.com/openbao/openbao/v2", "v2.7.4"): "openbao/openbao/v2.7.4/LICENSE",
})
SCAN = review["ROOT"] / "1218-current"
SERVICES = {"app": "app", "db": "db-noble", "rollback": "db-bookworm-xml", "bao": "bao"}
APP = review["APP"]
OS = "os-notices-v51.zip"
BAO = "openbao-notices-v51.zip"
SOURCES = "openbao-sources.json"
NOTICE_DIR = OPS.parent / "docs/notices/openbao-2.7.4"
NOTICE_HASHES = {
    "pq-MIT.txt": "77a51324ebc99f4282347cdd2df310adb07e51e60afd183a50c34714f13484fa",
    "Snowflake-Apache-2.0.txt": "3376624f734322a3be32be001dab57cdfe2e414cec7a3babbb64bd7854db5f95",
}


def identities(blockers=None):
    result = {}
    for service, name in SERVICES.items():
        report, = json.loads((SCAN / name / "summary.json").read_bytes())
        image, = report["images"]
        if report["complete"] is not True:
            raise ValueError(name)
        if blockers is not None:
            with (SCAN / name / "findings.csv").open(encoding="utf-8-sig", newline="") as stream:
                blockers.extend(scan_blockers(image, csv.DictReader(stream)))
        result[service] = image["id"]
    return result


def scan_blockers(image, findings):
    counts = Counter()
    for row in findings:
        if row["image"] != image["image"] or row["severity"] not in {
                "CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN"}:
            raise ValueError("Unexpected image or severity in findings")
        counts[row["severity"]] += 1
    if dict(counts) != image["severity"]:
        raise ValueError("Finding counts differ from scan summary")
    return [f'{image["image"]} {level}: {counts[level]}'
            for level in ("CRITICAL", "HIGH") if counts[level]]


def bao_inventory():
    data = (SCAN / "bao/packages.csv").read_bytes()
    rows = list(csv.DictReader(io.StringIO(data.decode("utf-8-sig"))))
    pairs = [(r["package"], r["version"]) for r in rows if r["type"] == "gobinary"]
    if not pairs or len(set(pairs)) != len(pairs):
        raise ValueError("Missing or duplicate Go inventory")
    return data, sorted(pairs)


def bao_files():
    data, pairs = bao_inventory()
    files = {"packages.csv": data}
    index = []
    previous = json.loads((go["ROOT"] / "go-notices.json").read_bytes())
    saved = {(m["module"], m["version"]): m for m in previous["modules"] if m["status"] == "collected"}
    archive = go["ROOT"] / "go-notices.zip"
    if sha256(archive.read_bytes()).hexdigest() != previous["sha256"]:
        raise ValueError("Previous Go archive changed")
    with ZipFile(archive) as z:
        for pair in pairs:
            module, version = pair
            if pair in saved:
                item = saved[pair]
                if item["rows"] < 1:
                    raise ValueError(module)
                for digest in item["files"].values():
                    files["texts/" + digest] = z.read("texts/" + digest)
                index.append(dict(item, rows=1))
                continue
            status, texts = go["collect"](pair)
            hashes = {name: sha256(raw).hexdigest() for name, raw in texts.items()}
            files.update({"texts/" + hashes[name]: raw for name, raw in texts.items()})
            index.append(dict(module=module, version=version, rows=1, status=status,
                              url=go["link"](*pair), files=hashes))
    files["index.json"] = json.dumps(index, indent=2).encode()
    return files


def write_zip(path, files):
    with ZipFile(path, "x") as z:
        for name, raw in sorted(files.items()):
            z.writestr(ZipInfo(name), raw, compress_type=ZIP_DEFLATED)


def bundle_files(folder, notice_dir=NOTICE_DIR):
    files = {name: (folder / name).read_bytes() for name in (APP, OS, BAO)}
    for name, expected in NOTICE_HASHES.items():
        data = (notice_dir / name).read_bytes()
        if sha256(data).hexdigest() != expected:
            raise ValueError(f"Changed OpenBao notice: {name}")
        files["openbao-2.7.4/" + name] = data
    return files


def check_bundle(path, expected):
    actual = review["checked_files"](path)
    if actual != expected:
        changed = sorted(k for k in actual.keys() | expected.keys() if actual.get(k) != expected.get(k))
        raise ValueError(f"Notice bundle differs: {changed}")


def collect(folder, ids):
    with tempfile.TemporaryDirectory() as tmp:
        jar = Path(tmp) / "app.jar"
        jar.write_bytes(subprocess.check_output([
            "docker", "run", "--rm", "--network", "none", "--read-only", "--pull=never",
            "--entrypoint", "cat", ids["app"], "/app/app.jar"]))
        with ZipFile(review["ROOT"] / "1217-notices" / APP) as old:
            for name in ("application.cdx.json", "backend-notices.json"):
                (jar.parent / name).write_bytes(old.read(name))
        metadata = dict(images=ids, jarSha256=sha256(jar.read_bytes()).hexdigest())
        application = app["assemble"](jar)
    os_files = review["collect_images"](ids["app"], ids["db"], rollback=ids["rollback"])
    bao = bao_files()
    bao["SHA256SUMS"] = review["manifest"](bao)
    folder.mkdir(parents=True, exist_ok=False)
    for name, files in ((APP, application), (OS, os_files), (BAO, bao)):
        write_zip(folder / name, files)
    (folder / "images.json").write_text(json.dumps(metadata, indent=2), encoding="utf8")
    (folder / SOURCES).write_bytes((review["ROOT"] / "1218-notices" / SOURCES).read_bytes())
    (folder / "SHA256SUMS").write_bytes(checksums(folder))


def checksums(folder):
    return review["manifest"]({name: (folder / name).read_bytes() for name in (APP, OS, BAO, "images.json", SOURCES)})


def verify(folder, ids, jar=None):
    if checksums(folder) != (folder / "SHA256SUMS").read_bytes():
        raise ValueError("Archive checksum mismatch")
    metadata = json.loads((folder / "images.json").read_bytes())
    application, os_files, bao = [review["checked_files"](folder / name) for name in (APP, OS, BAO)]
    images = json.loads(os_files["images.json"])
    if metadata["images"] != ids or {k: v["id"] for k, v in images.items()} != {
            k: ids[k] for k in ("app", "db", "rollback")}:
        raise ValueError("Scanned images differ")
    if "Application SHA-256 " + metadata["jarSha256"] not in application["README.txt"].decode().splitlines():
        raise ValueError("JAR checksum mismatch")
    pending = verify_bao(bao)
    verify_sources(json.loads((folder / SOURCES).read_bytes()), json.loads(bao["index.json"]))
    print("Components", review["verify_app"](application), "OS", review["verify_images"](os_files))
    try:
        issues = jar_blockers(jar, metadata["jarSha256"])
    except OSError as error:
        issues = [f"Backend JAR unreadable: {error}"]
    return application["web/THIRD-PARTY-NOTICES.txt"], pending, issues


def jar_blockers(jar, expected):
    if jar is None:
        return []
    digest = sha256()
    with jar.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        return ["Backend JAR differs from archived notices"]
    return []


def verify_sources(source, index):
    files = {f["path"]: f for f in source["files"]}
    if len(files) != len(source["files"]):
        raise ValueError("Duplicate OpenBao source path")
    modules = {i["module"]: i for i in index}
    root = modules["github.com/openbao/openbao/v2"]
    if (root["version"] != "v2.7.4" or source["commit"] != "d4c90227aed1b223f313500d5aaccef7c39fdc3f"
            or files["LICENSE"]["sha256"] != root["files"]["LICENSE"]):
        raise ValueError("OpenBao source version or license mismatch")
    paths = {p for p in modules if p.startswith("./")}
    bindings = {line.split(" => ")[-1] for line in source["bindings"] if line.startswith("replace ")}
    for path in paths:
        samples = [f for name, f in files.items() if ("./" + name).startswith(path + "/")
                   and not any(other.startswith(path + "/") and ("./" + name).startswith(other + "/")
                               for other in bindings)]
        if path not in bindings or not any(
                "// SPDX-License-Identifier: MPL-2.0" in f["headers"] for f in samples):
            raise ValueError(f"Missing module source evidence: {path}")
    external = modules["github.com/yeqown/reedsolomon"]
    if source["external"]["url"] != external["url"] or source["external"]["markers"]:
        raise ValueError("Review external module evidence")
    print("Internal modules with sampled MPL-2.0 headers:", len(paths))


def verify_bao(bao):
    data, pairs = bao_inventory()
    index = json.loads(bao["index.json"])
    if bao["packages.csv"] != data or [(i["module"], i["version"]) for i in index] != pairs:
        raise ValueError("OpenBao inventory mismatch")
    for item in index:
        if item["status"] == "collected" and (not item["files"] or not item["url"]):
            raise ValueError("Missing module text")
        for digest in item["files"].values():
            if sha256(bao["texts/" + digest]).hexdigest() != digest:
                raise ValueError("Changed module text")
    pending = [(i["module"], i["status"]) for i in index if i["status"] != "collected"]
    print("OpenBao Go modules", len(index), "pending", pending)
    return pending


SERVICE_REVIEWS = {
    "1221-grafana/grafana-review.zip":
        "22ad288b85da8548b9aa6a57a0a024c0804faca15a851f0f6a557ee207a9909a",
    "1221-prom-restic/prom-restic-review.zip":
        "720e7a5c908bc2cefde34c5a5f48a0c2e44cc1b9c030dc23c52095ae3b768294",
}
SUPPLEMENTAL = {
    "1221-alpine/apache-alpine-review.zip":
        "b8d3cfa8558d8b103a46ef4dbb10fc359d4821c1c7ef70d518908c50b26cdbd8",
    **SERVICE_REVIEWS,
}


def supplemental_issues(root):
    issues = []
    for name, digest in SUPPLEMENTAL.items():
        try:
            data = (root / name).read_bytes()
        except OSError:
            issues.append(f"Supplemental notice unreadable: {name}")
            continue
        if sha256(data).hexdigest() != digest:
            issues.append(f"Supplemental notice SHA-256 mismatch: {name}")
            continue
        try:
            review["checked_files"](io.BytesIO(data))
        except (OSError, BadZipFile, KeyError, ValueError, RuntimeError, zlib.error):
            issues.append(f"Supplemental notice manifest or ZIP invalid: {name}")
    return issues


def notice_checks(archived, pending, web):
    modules = [f"OpenBao {module}: {status}" for module, status in pending]
    web_issues = [] if archived.strip() and archived == web else ["Web notice missing or different"]
    return modules, web_issues


def notice_blockers(archived, pending, web):
    modules, web_issues = notice_checks(archived, pending, web)
    return modules + web_issues


def write_report(path, ids, checks, error=None):
    if not path:
        return
    statuses = {name: "skipped" if issues is None else "blocked" if issues else "passed"
                for name, issues in checks.items()}
    issues = [issue for group in checks.values() if group for issue in group]
    status = "blocked" if issues else "incomplete" if "skipped" in statuses.values() else "passed"
    report = dict(generatedAt=datetime.now(timezone.utc).isoformat(), images=ids,
                  status="error" if error else status, checks=statuses, blockers=issues,
                  blockerCount=len(issues), error=error, deploymentApproved=False)
    with path.open("x", encoding="utf-8") as stream:
        json.dump(report, stream, ensure_ascii=False, indent=2)
        stream.write("\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--collect", action="store_true")
    mode.add_argument("--bundle", type=Path, help="Create and verify a new notice bundle ZIP")
    parser.add_argument("--verify-bundle", type=Path, help="Verify an existing ZIP, optionally with --check-blockers")
    mode.add_argument("--check-blockers", type=Path, metavar="WEB_NOTICE",
                      help="Check archived scan findings and notices against a built web notice")
    parser.add_argument("--jar", type=Path, help="Compare a backend JAR with the archived SHA-256")
    parser.add_argument("--report", type=Path, help="Write blocker check results to a new JSON file")
    args = parser.parse_args()
    if args.verify_bundle and (args.collect or args.bundle):
        parser.error("--verify-bundle cannot be combined with --collect or --bundle")
    if args.jar and not args.check_blockers:
        parser.error("--jar requires --check-blockers")
    if args.report and not args.check_blockers:
        parser.error("--report requires --check-blockers")
    scan_issues = []
    ids = {}
    try:
        ids = identities(scan_issues if args.check_blockers else None)
        if args.collect:
            collect(args.folder, ids)
        archived, pending, jar_issues = verify(args.folder, ids, args.jar)
    except Exception as error:
        write_report(args.report, ids, {}, f"{type(error).__name__}: {error}")
        raise
    bundle_issues = []
    if args.bundle:
        expected = bundle_files(args.folder)
        write_zip(args.bundle, {**expected, "SHA256SUMS": review["manifest"](expected)})
        check_bundle(args.bundle, expected)
        print("Notice bundle verified. Deployment blockers must be checked separately.")
    if args.verify_bundle:
        try:
            check_bundle(args.verify_bundle, bundle_files(args.folder))
        except (OSError, BadZipFile, KeyError, ValueError, RuntimeError, zlib.error) as error:
            if not args.check_blockers:
                raise
            bundle_issues.append(f"Notice bundle verification failed: {error}")
        else:
            print("Notice bundle verified.")
    if args.check_blockers:
        if not args.jar:
            print("Backend JAR comparison skipped (--jar omitted)")
        if not args.verify_bundle:
            print("Notice bundle comparison skipped (--verify-bundle omitted)")
        try:
            web = args.check_blockers.read_bytes()
        except OSError:
            web = None
        modules, web_issues = notice_checks(archived, pending, web)
        checks = dict(scan=scan_issues, bundle=bundle_issues if args.verify_bundle else None,
                      supplemental=supplemental_issues(review["ROOT"]),
                      jar=jar_issues if args.jar else None, modules=modules, web=web_issues)
        blockers = [issue for group in checks.values() if group for issue in group]
        for issue in blockers:
            print("BLOCKED", issue)
        write_report(args.report, ids, checks)
        if blockers:
            raise SystemExit(3)
        print("No archived blockers found. Deployment approval still required.")
