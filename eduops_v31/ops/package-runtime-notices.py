"""Rebuild the V51 runtime review archive from saved inventories and local images."""
import argparse
import csv
from collections import Counter
import io
import json
import re
import subprocess
import tarfile
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[2] / "output/security-v51"
OUT = ROOT / "1216-notices"
OLD = ROOT / "1215"


def digest(data):
    return sha256(data).hexdigest()


def read(path):
    return json.loads(path.read_bytes())


def collect(identity, command):
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", identity):
        raise ValueError("Expected local image ID")
    raw = subprocess.check_output(["docker", "run", "--pull=never", "--rm", "--network", "none",
                                   "--read-only", "--entrypoint", "sh", identity, "-ec", command])
    result = {}
    with tarfile.open(fileobj=io.BytesIO(raw)) as archive:
        for entry in archive:
            if entry.isfile() or entry.islnk():
                if not re.fullmatch(r"[a-zA-Z0-9_+./:-]+", entry.name) or ".." in entry.name or entry.name.startswith("/"):
                    raise ValueError(entry.name)
                result[entry.name] = archive.extractfile(entry).read()
    return result


def add_runtime(files, service, identity):
    if service == "app":
        refs = OLD / "runtime/licenses"
        origin = read(refs / "jre-origin.json")
        cmd = "cd /opt/java/openjdk; sha256sum bin/java lib/server/libjvm.so lib/modules release"
        actual = subprocess.check_output(["docker", "run", "--rm", "--pull=never", "--network", "none",
                                          "--read-only", "--entrypoint", "sh", identity, "-ec", cmd])
        if {name: value for value, name in (s.split() for s in actual.decode().splitlines())} != origin["matched"]:
            raise ValueError("JRE binary mismatch")
        java = collect(identity, "cd /opt/java/openjdk; tar cf - NOTICE legal")
        expected = {name: value for value, name in (s.split() for s in (refs / "jre-docs.txt").read_text().splitlines())}
        if {k: digest(v) for k, v in java.items() if k.startswith("legal/")} != expected:
            raise ValueError("JRE legal files differ")
        files.update({"jre/" + k: v for k, v in java.items()})
        files["jre/origin.json"] = (refs / "jre-origin.json").read_bytes()
    if service in ("db", "app"):
        docs = collect(identity, "cd /usr/share; tar chf - doc/*/copyright common-licenses/*")
        if not docs or (service == "db" and not {"doc/pgbackrest/copyright", "doc/postgresql-17/copyright"} <= docs.keys()):
            raise ValueError("Missing runtime notices")
        files.update({service + "/" + k: v for k, v in docs.items()})


def verify(folder):
    path = folder / "runtime-notices-v51.zip"
    expected = (folder / "SHA256SUMS").read_text().strip()
    if expected != f"{digest(path.read_bytes())}  {path.name}":
        raise ValueError("Archive digest mismatch")
    with ZipFile(path) as archive:
        names = set(archive.namelist())
        if len(names) != len(archive.namelist()) or archive.testzip():
            raise ValueError("Duplicate or corrupt archive entry")
        checks = "".join(f"{digest(archive.read(k))}  {k}\n" for k in sorted(names - {"SHA256SUMS"}))
        if checks.encode() != archive.read("SHA256SUMS"):
            raise ValueError("Invalid file manifest")
        for name in ("summary.json", "sources.json", "README.txt"):
            if archive.read(name) != (folder / name).read_bytes():
                raise ValueError(name)
        sources = read(folder / "sources.json")
        if len(sources) != 27 or len({s["name"] for s in sources}) != len(sources):
            raise ValueError("Incomplete V51 service sources")
        for source in sources:
            data = archive.read("services/" + source["name"])
            if digest(data) != source["sha256"] or data != (ROOT / source["file"]).read_bytes():
                raise ValueError(source["file"])
        rows = list(csv.DictReader(io.StringIO(archive.read("inventory.csv").decode("utf-8-sig"))))
        summary = read(folder / "summary.json")
        counts = Counter(row["service"] for row in rows)
        if len(summary) != 11 or counts != {k: v["packages"] for k, v in summary.items()}:
            raise ValueError("Inventory count mismatch")
        for row in rows:
            if row["image"] != summary[row["service"]]["image"]:
                raise ValueError("Image mismatch")
            if row["service"] in ("app", "db") and not archive.read(row["copyright_file"]).strip():
                raise ValueError("Missing copyright file")
        for line in (OLD / "runtime/licenses/jre-docs.txt").read_text().splitlines():
            checksum, name = line.split()
            if digest(archive.read("jre/" + name)) != checksum:
                raise ValueError(name)
        print(len(names), "files verified")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--verify", action="store_true", help="Check the saved V51 archive without Docker")
    if parser.parse_args().verify:
        return verify(OUT)
    sources = read(OUT / "sources.json")
    files = {"sources.json": (OUT / "sources.json").read_bytes()}
    for source in sources:
        data = (ROOT / source["file"]).read_bytes()
        if not data.strip() or digest(data) != source["sha256"]:
            raise ValueError(source["file"])
        files["services/" + source["name"]] = data
    selection = {}
    for key in ["1216-local/app", "1216-local/web-patched", "1216-local/clamav", "1216-recheck/db", "1216-recheck/bao"]:
        folder = ROOT / key
        report, = read(folder / "summary.json")
        item, = report["images"]
        if report["complete"] is not True:
            raise ValueError(key)
        selection[item["image"]] = (key.split("/")[-1], folder, item)
    for name, info in read(OLD / "candidate/summary.json")["images"].items():
        if name.startswith(("eduops-grafana:", "eduops-restic:", "prom/", "prometheuscommunity/")):
            selection[name] = (name.split(":")[0].split("/")[-1], OLD / info["source"], info)
    if len(selection) != 11:
        raise ValueError("Unexpected image count")
    inventory = io.StringIO()
    writer = csv.writer(inventory)
    writer.writerow(["service", "image", "type", "target", "package", "version", "licenses", "copyright_file"])
    summary = {}
    for image, (service, folder, meta) in selection.items():
        add_runtime(files, service, meta["id"])
        with (folder / "packages.csv").open(encoding="utf-8-sig", newline="") as f:
            rows = [row for row in csv.DictReader(f) if row["image"] == image]
        if not rows or len(rows) != meta["packages"]:
            raise ValueError((image, len(rows), meta))
        counts = dict(image=image, id=meta["id"], source=str(folder.relative_to(ROOT).as_posix()),
                      packages=len(rows), blank_go=0, blank_other=0, copyright_files=0)
        for row in rows:
            path = service + "/doc/" + row["package"] + "/copyright"
            if not row["licenses"].strip():
                counts["blank_go" if row["type"] == "gobinary" else "blank_other"] += 1
            counts["copyright_files"] += int(path in files)
            writer.writerow([service, image, row["type"], row["target"], row["package"], row["version"],
                             row["licenses"], path if path in files else ""])
        summary[service] = counts
    files["inventory.csv"] = inventory.getvalue().encode("utf-8-sig")
    files["summary.json"] = json.dumps(summary, indent=2).encode()
    files["README.txt"] = (OUT / "README.txt").read_bytes()
    files["SHA256SUMS"] = "".join(f"{digest(v)}  {k}\n" for k, v in sorted(files.items())).encode()
    path = OUT / "runtime-notices-v51.zip"
    with ZipFile(path, "w") as archive:
        for name, data in sorted(files.items()):
            archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
    (OUT / "summary.json").write_bytes(files["summary.json"])
    (OUT / "SHA256SUMS").write_text(f"{digest(path.read_bytes())}  {path.name}\n", encoding="ascii", newline="\n")
    verify(OUT)


if __name__ == "__main__":
    main()
