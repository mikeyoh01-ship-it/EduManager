"""Reconcile the December 28 OpenBao binary inventory with the 2.7.4 source and notices."""
import argparse
from collections import Counter
import csv
from hashlib import sha256
import json
from pathlib import Path
import re
import runpy
from zipfile import BadZipFile, ZipFile


OPS = Path(__file__).resolve().parent
refresh = runpy.run_path(str(OPS / "refresh-v51-notices.py"))
security = runpy.run_path(str(OPS / "github/check-security.py"))
ROOT = refresh["review"]["ROOT"]
IMAGE = "sha256:02d3c47ff969828f1e5731a54ccedfa1ee1156692a0b9204c251bee19f4ebe2d"
SOURCE = "272bfac13dabe784fd27c4fb037275d9e0baef67502ff60220e1c2087a12bae7"
NOTICES = "33aa4e7df494bab67ed65c1e99182f1ce4af7888375584324f9dd605e7aa18aa"
FINDINGS = "139206fe988ed407c4a777a2cf002904a5635b27a807e142fb0619fa0d827c06"
MAIN = "github.com/openbao/openbao/v2"


def match_modules(modules, mod, sums, local):
    # The pinned go.mod uses a require block and single-line local replacements.
    requirements = set(re.findall(r"^\s*([\w./-]+)\s+(v\S+)", mod, re.M))
    replacements = {path: module for module, path in re.findall(
        r"^replace (\S+) => (\./\S+)$", mod, re.M)}
    checksums = {(name, version) for name, version, digest in map(str.split, sums.splitlines())
                 if re.fullmatch(r"h1:[A-Za-z0-9+/]{43}=", digest)}
    if not mod.startswith("module " + MAIN + "\n") or modules.get(MAIN) != "v2.7.4":
        raise ValueError("Unexpected OpenBao module")
    if modules.get("stdlib") != "v1.27.5":
        raise ValueError("Unexpected Go runtime")
    external = 0
    for name, version in modules.items():
        if name in (MAIN, "stdlib"):
            continue
        if name.startswith("./"):
            if version or name not in replacements or replacements[name] != local.get(name):
                raise ValueError(f"Local module mismatch: {name}")
        elif (name, version) not in requirements or (name, version) not in checksums:
            raise ValueError(f"Missing go.mod requirement or go.sum entry: {name}")
        else:
            external += 1
    return external


def inventory(folder, index):
    report, = json.loads((folder / "summary.json").read_bytes())
    image, = report["images"]
    if image["id"] != IMAGE:
        raise ValueError("Wrong OpenBao image")
    if sha256((folder / "findings.csv").read_bytes()).hexdigest() != FINDINGS:
        raise ValueError("Changed December 28 findings")
    blocked = security["check_image"](folder, IMAGE)
    with (folder / "packages.csv").open(encoding="utf-8-sig", newline="") as stream:
        pairs = [(r["package"], r["version"]) for r in csv.DictReader(stream) if security["bao_binary"](r)]
    if len(dict(pairs)) != len(pairs) or Counter(pairs) != Counter((i["module"], i["version"]) for i in index):
        raise ValueError("Binary modules differ from notice inventory")
    return dict(pairs), blocked


def review_source(path):
    folder = ROOT / "1218-notices"
    archive = folder / "openbao-notices-v51.zip"
    if sha256(archive.read_bytes()).hexdigest() != NOTICES:
        raise ValueError("Unexpected notice archive")
    notices = refresh["review"]["checked_files"](archive)
    pending = refresh["verify_bao"](notices)
    index = json.loads(notices["index.json"])
    source = json.loads((folder / "openbao-sources.json").read_bytes())
    refresh["verify_sources"](source, index)
    modules, blocked = inventory(ROOT / "1228-bao/report", index)
    if sha256(path.read_bytes()).hexdigest() != SOURCE:
        raise ValueError("Unexpected OpenBao source archive")
    prefix = "openbao-" + source["commit"] + "/"
    with ZipFile(path) as z:
        for item in source["files"]:
            if sha256(z.read(prefix + item["path"])).hexdigest() != item["sha256"]:
                raise ValueError("Source sample mismatch")
        local = {name: z.read(prefix + name[2:] + "/go.mod").decode().splitlines()[0].removeprefix("module ")
                 for name in modules if name.startswith("./")}
        count = match_modules(modules, z.read(prefix + "go.mod").decode(), z.read(prefix + "go.sum").decode(), local)
    return dict(image=IMAGE, commit=source["commit"], sourceSha256=SOURCE, noticeSha256=NOTICES,
                findingsSha256=FINDINGS,
                binaryModules=len(modules), externalRequirementsWithSum=count, localModules=local,
                runtime=modules["stdlib"], main=modules[MAIN], pendingNotices=dict(pending),
                securityBlocked=blocked, distributionApproved=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        result = review_source(args.source)
        data = json.dumps(result, indent=2) + "\n"
        if args.output:
            args.output.write_bytes(data.encode())
    except (OSError, ValueError, KeyError, IndexError, TypeError, BadZipFile, csv.Error) as error:
        parser.error(str(error))
    print(data)
    raise SystemExit(int(result["securityBlocked"] or bool(result["pendingNotices"])))
