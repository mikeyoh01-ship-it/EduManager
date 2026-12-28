"""Collect Ubuntu notices from immutable local images and verify V51 evidence offline."""
import argparse
import csv
from hashlib import sha256
import io
import json
from pathlib import Path
import re
import runpy
import subprocess
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

OPS = Path(__file__).resolve().parent
runtime = runpy.run_path(str(OPS / "package-runtime-notices.py"))
ROOT = runtime["ROOT"]
APP = "application-notices-v51.zip"
OS = "ubuntu-notices-v51.zip"
# Pin the archived evidence independently of the submitted ZIP and its own checksums.
APP_1228_MANIFEST = "54d624a8aacd7a23d827d24cf0279a8c39a8ab6d830385cd3764709eb5003324"
COMPARISON_1228 = "8a4363ea9df33fadc8a1d7186069b78a5e7ab41b72231add4a2aa29312841fa1"


def manifest(files):
    return "".join(f"{sha256(data).hexdigest()}  {path}\n"
                   for path, data in sorted(files.items())).encode()


def checked_files(bundle):
    with ZipFile(bundle) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate archive entry")
        files = {name: archive.read(name) for name in names}
    hashes = files.pop("SHA256SUMS")
    if hashes != manifest(files):
        raise ValueError("Archive contents differ from the manifest")
    return files


def verify_maven_files(files, entries, inventory):
    # Compare against the separately retained V51 inventory, even if the ZIP was rehashed.
    reference = ROOT / "1215"
    original = json.loads(inventory.read_bytes())
    if {e["purl"]: e for e in entries} != {e["purl"]: e for e in original}:
        raise ValueError("Maven inventory differs from reviewed V51 snapshot")
    expected = {}
    for entry in original:
        jar = entry["purl"].rsplit("/", 1)[1].replace("@", "-") + ".jar"
        for path, digest in entry["embeddedSha256"].items():
            expected[f"maven/{jar}/{path}"] = digest
    for name in ("source-review.json", "curvesapi-BSD.txt", "client_java-LICENSE.txt",
                 "client_java-NOTICE.txt", "SparseBitSet-LICENSE.txt", "protobuf-LICENSE.txt"):
        expected[f"evidence/{name}"] = sha256((reference / name).read_bytes()).hexdigest()
    actual = {path: sha256(data).hexdigest() for path, data in files.items()
              if path.startswith(("maven/", "evidence/"))}
    for path in sorted(expected.keys() | actual.keys()):
        if expected.get(path) != actual.get(path):
            raise ValueError(f"Maven evidence mismatch: {path}")


def verify_app(files, *, inventory=ROOT / "1215/backend-notices.json"):
    components = json.loads(files["application.cdx.json"])["components"]
    entries = json.loads(files["backend-notices.json"])
    backend = {entry["purl"]: entry for entry in entries}
    headers = set(files["web/THIRD-PARTY-NOTICES.txt"].decode().splitlines())
    if (not entries or len(entries) != len(backend) or len(entries) >= len(components)
            or len({item["purl"] for item in components}) != len(components)):
        raise ValueError("Incomplete or duplicate application inventory")
    for item in components:
        purl = item["purl"]
        licenses = [lic["license"]["name"] for lic in item["licenses"]]
        if not licenses or not all(licenses):
            raise ValueError("Missing license declarations")
        if purl.startswith("pkg:npm/"):
            name = purl[8:].replace("%40", "@")
            if f"{name} ({licenses[0]})" not in headers:
                raise ValueError(f"Missing web notice: {name}")
        else:
            entry = backend.pop(purl, None)
            if (not purl.startswith("pkg:maven/") or not entry or entry["declared"] != licenses
                    or {"alg": "SHA-256", "content": entry["jarSha256"]} not in item["hashes"]):
                raise ValueError(f"Backend notice mismatch: {purl}")
    if backend:
        raise ValueError("Unmatched backend notices")
    verify_maven_files(files, entries, inventory)
    return len(components)


def verify_app_1228(folder, jar=None):
    comparison = (folder / "comparison.json").read_bytes()
    if sha256(comparison).hexdigest() != COMPARISON_1228:
        raise ValueError("December 28 comparison record changed")
    expected = json.loads(comparison)["newJar"]
    files = checked_files(folder / "application-notices.zip")
    if f"Application SHA-256 {expected}" not in files["README.txt"].decode().splitlines():
        raise ValueError("JAR hash missing from application notices")
    count = verify_app(files, inventory=ROOT / "1224-application/backend-notices.json")
    if sha256(manifest(files)).hexdigest() != APP_1228_MANIFEST:
        raise ValueError("December 28 application notice contents differ")
    if jar is not None:
        digest = sha256()
        with jar.open("rb") as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(block)
        if digest.hexdigest() != expected:
            raise ValueError("JAR differs from December 28 application notices")
    return count


def collect_images(app, db, *, rollback=None):
    files, images = {}, {}
    targets = {"app": app, "db": db}
    if rollback:
        targets["rollback"] = rollback
    for service, tag in targets.items():
        identity = subprocess.check_output(
            ["docker", "image", "inspect", "--format", "{{.Id}}", tag], text=True).strip()
        if service == "rollback":
            docs = runtime["collect"](identity, "cd /usr/share; tar chf - doc/*/copyright common-licenses/*")
            files.update({"rollback/" + k: v for k, v in docs.items()})
        else:
            runtime["add_runtime"](files, service, identity)
        cmd = ["docker", "run", "--rm", "--network", "none", "--read-only", "--pull=never",
               "--entrypoint", "sh", identity, "-ec"]
        release = subprocess.check_output(cmd + ['. /etc/os-release; echo "$ID-$VERSION_CODENAME"'],
                                          text=True).strip()
        if not valid_release(service, release):
            raise ValueError(f"Unexpected OS for {service}")
        query = "dpkg-query -W -f='${Package}\\t${Version}\\t${Architecture}\\t${db:Status-Status}\\n'"
        packages = []
        for line in subprocess.check_output(cmd + [query], text=True).splitlines():
            name, version, arch, status = line.split("\t")
            if status == "installed":
                packages.append(dict(name=name, version=version, architecture=arch,
                                     copyright=f"{service}/doc/{name}/copyright"))
        images[service] = dict(image=tag, id=identity, os=release, packages=packages)
    files["images.json"] = json.dumps(images, indent=2).encode()
    verify_images(files)
    files["SHA256SUMS"] = manifest(files)
    return files


def valid_release(service, release):
    if service == "app":
        return release.startswith("ubuntu-")
    return release == {"db": "ubuntu-noble", "rollback": "debian-bookworm"}[service]


def verify_images(files):
    images = json.loads(files["images.json"])
    if (set(images) not in ({"app", "db"}, {"app", "db", "rollback"})
            or not all(valid_release(k, v["os"]) for k, v in images.items())):
        raise ValueError("Expected application and Noble database")
    for service, image in images.items():
        if not re.fullmatch("sha256:[0-9a-f]{64}", image["id"]) or not image["packages"]:
            raise ValueError("Missing image identity or inventory")
        seen = set()
        for item in image["packages"]:
            key = (item["name"], item["architecture"])
            path = f"{service}/doc/{item['name']}/copyright"
            if (key in seen or not item["version"] or item["copyright"] != path
                    or not files.get(path, b"").strip()):
                raise ValueError(f"Invalid package notice: {path}")
            seen.add(key)
    refs = ROOT / "1215/runtime/licenses"
    # V51 Temurin 21.0.13.1+2 NOTICE is outside the legal/ tree.
    expected = {
        "jre/NOTICE": "c02756bcd9fa8191bf0fda4451bc018414dd44ee35bf09922c24377a475e4b5a",
        "jre/origin.json": sha256((refs / "jre-origin.json").read_bytes()).hexdigest(),
    }
    for line in (refs / "jre-docs.txt").read_text().splitlines():
        checksum, name = line.split()
        expected["jre/" + name] = checksum
    paths = {name for name in files if name.startswith("jre/")}
    if paths != set(expected):
        raise ValueError(f"JRE file list differs: {sorted(paths.symmetric_difference(expected))}")
    for name, checksum in expected.items():
        if sha256(files[name]).hexdigest() != checksum:
            raise ValueError(f"JRE file differs: {name}")
    return {key: len(value["packages"]) for key, value in images.items()}


def pending_modules():
    folder = ROOT / "1216-notices"
    with (folder / "go-pending.csv").open(encoding="utf-8-sig", newline="") as stream:
        pending = {(r["module"], r["version"]): r for r in csv.DictReader(stream)}
    with ZipFile(folder / "runtime-notices-v51.zip") as archive:
        rows = csv.DictReader(io.StringIO(archive.read("inventory.csv").decode("utf-8-sig")))
        groups = {key: [] for key in pending}
        for row in rows:
            key = row["package"], row["version"]
            if row["type"] == "gobinary" and key in groups:
                groups[key].append((row["service"], row["target"]))
    out = io.StringIO()
    writer = csv.writer(out)
    writer.writerow(["service", "target", "module", "version", "status"])
    for key, entries in sorted(groups.items()):
        if len(entries) != int(pending[key]["rows"]):
            raise ValueError(f"Unmatched Go inventory: {key}")
        for service, target in sorted(entries):
            writer.writerow([service, target, *key, pending[key]["status"]])
    return out.getvalue().encode("utf-8-sig")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--collect", nargs=3, metavar=("APP_ZIP", "APP_IMAGE", "DB_IMAGE"))
    mode.add_argument("--app-1228", action="store_true", help="Verify only the December 28 application notices")
    parser.add_argument("--jar", type=Path, help="Also compare the packaged backend JAR with --app-1228")
    args = parser.parse_args()
    folder = args.folder
    if args.app_1228:
        count = verify_app_1228(folder, args.jar)
        print("App components:", count, "JAR verified" if args.jar else "Archive only", "Distribution pending")
        return
    if args.jar:
        parser.error("--jar requires --app-1228")
    if args.collect:
        app, app_image, db_image = args.collect
        verify_app(checked_files(app))
        files = collect_images(app_image, db_image)
        pending = pending_modules()
        folder.mkdir(parents=True, exist_ok=False)
        (folder / APP).write_bytes(Path(app).read_bytes())
        with ZipFile(folder / OS, "x") as bundle:
            for name, data in sorted(files.items()):
                bundle.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
        (folder / "go-review.csv").write_bytes(pending)
        (folder / "SHA256SUMS").write_bytes(manifest(
            {name: (folder / name).read_bytes() for name in (APP, OS, "go-review.csv")}))
    if (folder / "SHA256SUMS").read_bytes() != manifest(
            {name: (folder / name).read_bytes() for name in (APP, OS, "go-review.csv")}):
        raise ValueError("Review evidence checksum mismatch")
    if (folder / "go-review.csv").read_bytes() != pending_modules():
        raise ValueError("Go review list changed")
    print("App components:", verify_app(checked_files(folder / APP)),
          "OS packages:", verify_images(checked_files(folder / OS)))


if __name__ == "__main__":
    main()
