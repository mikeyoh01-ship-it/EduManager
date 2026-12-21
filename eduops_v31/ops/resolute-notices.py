"""Collect and verify Ubuntu 26.04 recovery DB package notices against a Trivy scan."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import runpy
import subprocess

OPS = Path(__file__).resolve().parent
refresh = runpy.run_path(str(OPS / "refresh-v51-notices.py"))
review = refresh["review"]
scans = runpy.run_path(str(OPS / "docker/export-image-review.py"))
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


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scan", type=Path)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--collect", action="store_true")
    args = parser.parse_args()
    identity, packages = inventory(args.scan)
    if args.collect:
        refresh["write_zip"](args.archive, collect(identity, packages))
    count = verify(review["checked_files"](args.archive), identity, packages)
    print(identity, count, "packages verified", sha256(args.archive.read_bytes()).hexdigest())
