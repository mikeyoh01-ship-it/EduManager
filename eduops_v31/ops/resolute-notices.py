"""Collect and verify Ubuntu 26.04 recovery DB package notices against a Trivy scan."""
import argparse
import csv
from hashlib import sha256
from io import BytesIO
import json
import re
from pathlib import Path
import runpy
import subprocess

OPS = Path(__file__).resolve().parent
refresh = runpy.run_path(str(OPS / "refresh-v51-notices.py"))
review = refresh["review"]
scans = runpy.run_path(str(OPS / "docker/export-image-review.py"))
BASE_SHA = "3e5fc48d8bd3a1097e5e8ef29923f8152e4d7e34ceefbaf5f040c3fdbde7eb3a"
RESOLUTE_SHA = "39584546a38308b6f8c108e0383e4a4a6bf1bbbcd0bffe3c11dfc89617537d47"
RECOVERY = "resolute-notices.zip"
COMMON = ("Apache-2.0 Artistic BSD CC0-1.0 GFDL GFDL-1.2 GFDL-1.3 GPL GPL-1 GPL-2 GPL-3 "
          "LGPL LGPL-2 LGPL-2.1 LGPL-3 MPL-1.1 MPL-2.0").split()


def inventory(folder):
    (image, results, _), = scans["collect"](folder)
    if image["os"]["Family"] != "ubuntu" or image["os"]["Name"] != "26.04":
        raise ValueError("Expected Ubuntu 26.04")
    packages = [pkg for result in results if result.get("Type") == "ubuntu"
                for pkg in result["Packages"]]
    if len(packages) != image["packages"]:
        raise ValueError("Incomplete OS scan")
    return image["id"], packages


def report_inventory(folder):
    """Cross-check exported evidence without using Docker or the raw scanner output."""
    report, = json.loads((folder / "summary.json").read_bytes())
    image, = report["images"]
    identity, tag = image["id"], image["image"]
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", identity):
        raise ValueError("Invalid image ID")
    if tag != identity and not tag.startswith(("eduops-db-resolute-review:", "eduops-db:resolute-review-")):
        raise ValueError("Expected a Resolute DB report")
    check = runpy.run_path(str(OPS / "github/check-security.py"))["check_image"]
    if check(folder, tag, "db-resolute-review" if tag == identity else None):
        raise ValueError("Blocking DB findings")
    with (folder / "packages.csv").open(encoding="utf-8-sig", newline="") as stream:
        packages = [{"ID": row["package"] + "@" + row["version"], "Arch": row["arch"]}
                    for row in csv.DictReader(stream)]
    return identity, packages


def verify(files, identity, packages):
    evidence = json.loads(files["inventory.json"])
    if evidence["image"] != identity:
        raise ValueError("Candidate image mismatch")
    installed = evidence["packages"]
    actual = {(p["name"] + "@" + p["version"], p["arch"]) for p in installed}
    if (len(actual) != len(installed) or len(actual) != len(packages)
            or actual != {(p["ID"], p["Arch"]) for p in packages}):
        raise ValueError("Package inventory differs from Trivy")
    if not {"pgbackrest", "postgresql-17"} <= {p["name"] for p in installed}:
        raise ValueError("Missing database packages")
    if any(not files.get("db/common-licenses/" + name, b"").strip() for name in COMMON):
        raise ValueError("Missing common licenses")
    for item in installed:
        name = item["name"]
        raw = files.get(f"db/doc/{name}/copyright", b"")
        if not raw.strip() or sha256(raw).hexdigest() != item["sha256"]:
            raise ValueError(f"Missing or changed notice: {name}")
    return len(installed)


def collect(identity, packages):
    files = {}
    review["runtime"]["add_runtime"](files, "db", identity)
    query = r"${Package}\t${Version}\t${Architecture}\t${db:Status-Status}\n"
    rows = subprocess.check_output([
        "docker", "run", "--rm", "--pull=never", "--read-only", "--network", "none",
        "--entrypoint", "dpkg-query", identity, "-W", "-f=" + query], text=True)
    installed = []
    for line in rows.splitlines():
        name, version, arch, status = line.split("\t")
        if status == "installed":
            raw = files.get(f"db/doc/{name}/copyright", b"")
            installed.append(dict(name=name, version=version, arch=arch, sha256=sha256(raw).hexdigest()))
    files["inventory.json"] = json.dumps(dict(image=identity, packages=installed), indent=2).encode()
    verify(files, identity, packages)
    files["SHA256SUMS"] = review["manifest"](files)
    return files


def openbao_review(folder=OPS.parent / "docs/notices/openbao-2.7.4"):
    hashes = {
        "Snowflake-OCSP-attribution.txt": "d343dfd2b015b80d2d29675c219cec56279ab39e3a5ea60c79c54b7fffaa03c1",
        "reedsolomon-MIT.txt": "58fb0c85bfc183bad46c47dd38ac17e3372d86c1fcb65bce880fa1d964424f69",
    }
    prefix = "openbao-2.7.4/pending-review/"
    files = {prefix + "README.txt": (
        b"Review only. Redistribution approval pending.\n"
        b"Snowflake attribution is a draft. See ../Snowflake-Apache-2.0.txt.\n"
        b"reedsolomon MIT was added after v1.0.0 in c5f4bc9af094852b52e593a5f964647c43028c51.\n"
        b"Coverage of v1.0.0 is unconfirmed.\n"
    )}
    for name, digest in hashes.items():
        data = (folder / name).read_bytes()
        if sha256(data).hexdigest() != digest:
            raise ValueError(f"Changed OpenBao review file: {name}")
        files[prefix + name] = data
    return files


SERVICE_REVIEWS = refresh["SERVICE_REVIEWS"]


def service_reviews(root):
    files = {}
    for relative, digest in SERVICE_REVIEWS.items():
        path = root / relative
        raw = path.read_bytes()
        if sha256(raw).hexdigest() != digest:
            raise ValueError(f"Changed service review: {relative}")
        contents = review["checked_files"](BytesIO(raw))
        prefix = f"pending-review/{path.stem}/"
        files[prefix + path.name] = raw
        for name, data in contents.items():
            if Path(name).name in {"LICENSE", "LICENSE.txt", "LICENSING.md", "NOTICE"}:
                files[prefix + name] = data
    return files


def bundle_inputs(base, recovery):
    # Only the two reviewed snapshots may be combined. Keep the originals intact.
    raw = base.read_bytes()
    if sha256(raw).hexdigest() != BASE_SHA or sha256(recovery).hexdigest() != RESOLUTE_SHA:
        raise ValueError("Unreviewed candidate archive")
    files = review["checked_files"](BytesIO(raw))
    runtime = review["checked_files"](BytesIO(files.pop(refresh["OS"])))
    review["verify_images"](runtime)
    images = json.loads(runtime["images.json"])
    del images["rollback"]
    runtime = {k: v for k, v in runtime.items() if not k.startswith("rollback/")}
    runtime["images.json"] = json.dumps(images, indent=2).encode()
    review["verify_images"](runtime)
    files[RECOVERY] = recovery
    return files, runtime


def write_bundle(path, files, runtime):
    nested = BytesIO()
    refresh["write_zip"](nested, {**runtime, "SHA256SUMS": review["manifest"](runtime)})
    contents = {**files, refresh["OS"]: nested.getvalue()}
    refresh["write_zip"](path, {**contents, "SHA256SUMS": review["manifest"](contents)})


def verify_bundle(path, files, runtime):
    actual = review["checked_files"](path)
    nested = review["checked_files"](BytesIO(actual.pop(refresh["OS"])))
    if actual != files or nested != runtime:
        raise ValueError("Unexpected recovery bundle contents")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scan", type=Path, help="Raw scan directory or exported --targets report with --report")
    parser.add_argument("archive", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--collect", action="store_true")
    mode.add_argument("--report", action="store_true", help="Verify archived notices against an exported DB report")
    mode.add_argument("--bundle", type=Path, metavar="NEW_ZIP")
    mode.add_argument("--verify-bundle", type=Path, metavar="ZIP")
    parser.add_argument("--base", type=Path, help="Reviewed 619d2ed candidate notice ZIP")
    parser.add_argument("--openbao-review", action="store_true",
                        help="Include or require the pending OpenBao review documents")
    parser.add_argument("--service-reviews", type=Path, metavar="SECURITY_V51",
                        help="Include or require Grafana, Prometheus and restic review archives")
    args = parser.parse_args()
    if args.service_reviews and not args.base:
        parser.error("--service-reviews requires --base and a bundle operation")
    if args.openbao_review and not args.base:
        parser.error("--openbao-review requires --base and a bundle operation")
    if bool(args.base) != bool(args.bundle or args.verify_bundle):
        parser.error("--base requires --bundle or --verify-bundle and vice versa")
    identity, packages = report_inventory(args.scan) if args.report else inventory(args.scan)
    if args.collect:
        refresh["write_zip"](args.archive, collect(identity, packages))
    recovery = args.archive.read_bytes()
    count = verify(review["checked_files"](BytesIO(recovery)), identity, packages)
    print(identity, count, "packages verified", sha256(recovery).hexdigest())
    if args.base:
        files, runtime = bundle_inputs(args.base, recovery)
        if args.openbao_review:
            files.update(openbao_review())
        if args.service_reviews:
            files.update(service_reviews(args.service_reviews))
        path = args.bundle or args.verify_bundle
        if args.bundle:
            write_bundle(path, files, runtime)
        verify_bundle(path, files, runtime)
        print("Candidate bundle verified. Approval pending.", sha256(path.read_bytes()).hexdigest())
