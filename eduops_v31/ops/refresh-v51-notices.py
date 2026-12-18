"""Reconcile the 1218 scan IDs with new V51 review archives. No deployment approval."""
import argparse
import csv
from hashlib import sha256
import io
import json
from pathlib import Path
import runpy
import subprocess
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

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


def identities():
    result = {}
    for service, name in SERVICES.items():
        report, = json.loads((SCAN / name / "summary.json").read_bytes())
        image, = report["images"]
        if not report["complete"]:
            raise ValueError(name)
        result[service] = image["id"]
    return result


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


def verify(folder, ids):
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
    verify_bao(bao)
    verify_sources(json.loads((folder / SOURCES).read_bytes()), json.loads(bao["index.json"]))
    print("Components", review["verify_app"](application), "OS", review["verify_images"](os_files))


def verify_sources(source, index):
    files = {f["path"]: f for f in source["files"]}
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
    print("OpenBao Go modules", len(index), "pending",
          [(i["module"], i["status"]) for i in index if i["status"] != "collected"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    parser.add_argument("--collect", action="store_true")
    args = parser.parse_args()
    ids = identities()
    if args.collect:
        collect(args.folder, ids)
    verify(args.folder, ids)
