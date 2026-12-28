"""Compare the pinned OpenBao header review with v2.7.3 and upstream notices."""
import argparse
from collections import Counter
import csv
from hashlib import sha256
from io import BytesIO, StringIO
import json
from pathlib import Path
import re
import runpy
from urllib.request import urlopen
from zipfile import ZipFile


OPS = Path(__file__).resolve().parent
attr = runpy.run_path(str(OPS / "openbao-attributions.py"))
modules = runpy.run_path(str(OPS / "verify-openbao-modules.py"))
ROOT = modules["ROOT"]
PREVIOUS = "openbao-2.7.3.zip"
INPUTS = {
    PREVIOUS: ("https://codeload.github.com/openbao/openbao/zip/refs/tags/v2.7.3",
               "b670536aee3e8f8fe422abcc0f270cdd234a23ffba51dec08512a92b3227054d"),
    "scram.txt": ("https://raw.githubusercontent.com/supercaracal/scram-sha-256/d3c05cd927770a11c6e12de3e3a99c3446a1f78d/LICENSE",
                  "d65135bff7d4b23d74a959fc7e9b193d12f29585d9414e3db96d98aff0d96700"),
    "host.txt": ("https://raw.githubusercontent.com/shirou/gopsutil/b49f37e9f30f49530cf2ad6038a4dac1b746c8f7/LICENSE",
                 "8db64481897d4b1604821103bf9621244fa257c0a80eecb643630ae22e890289"),
    "pq1.txt": ("https://raw.githubusercontent.com/lib/pq/v1.10.4/LICENSE.md",
                "3e2d79d27727d59ab1c9752f57654733d6c8824936c22800594dccfe8864ec28"),
    "pq2.txt": ("https://raw.githubusercontent.com/lib/pq/v1.10.6/LICENSE.md",
                "3e2d79d27727d59ab1c9752f57654733d6c8824936c22800594dccfe8864ec28"),
}


def load_input(folder, name, download):
    url, expected = INPUTS[name]
    path = folder / name
    if download and not path.exists():
        with urlopen(url, timeout=90) as response:
            data = response.read(64 * 1024 * 1024)
    else:
        data = path.read_bytes()
    if sha256(data).hexdigest() != expected:
        raise ValueError(f"Changed upstream input: {name}")
    if not path.exists():
        path.write_bytes(data)
    return data


def check_texts(files, inputs, cache):
    for filename, notice in (("pq1.txt", "pq-MIT.txt"), ("pq2.txt", "pq-MIT.txt"),
                             ("scram.txt", "scram-MIT.txt"), ("host.txt", "hostutil.txt")):
        text = inputs[filename]
        if filename == "host.txt":
            text = text.split(b"-------", 1)[0].split(b"\n", 1)[1]
        if text.split() != files[notice].split():
            raise ValueError(f"Notice mismatch: {filename}")
    for module, version, digest, paths, key in (
        ("github.com/gogo/protobuf", "v1.3.2", "h1:Ov1cvc58UF3b5XjBnZv7+opcTcQFZebYjWzi34vdm4Q=",
         ("io/io.go", "io/varint.go"), "GoGo.txt"),
        ("github.com/mitchellh/go-homedir", "v1.1.0", "h1:lukF9ziXFxDFPkA1vsr5zpc1XuPDn/wFntq5mG+4E0Y=",
         ("LICENSE",), "homedir-MIT.txt"),
    ):
        raw = (cache / (sha256(digest.encode()).hexdigest() + ".zip")).read_bytes()
        if modules["module_hash"](raw, module, version) != digest:
            raise ValueError(f"Module mismatch: {module}")
        with ZipFile(BytesIO(raw)) as z:
            for path in paths:
                data = z.read(f"{module}@{version}/{path}")
                if path.endswith(".go"):
                    data = attr["line_notice"](data)
                if data != files[key]:
                    raise ValueError(f"Notice mismatch: {path}")


def evidence(path, data, origins):
    if path in origins:
        return "embedded-notice", origins[path]
    for key, name in attr["LICENSE"].items():
        if "/" in name and path.startswith(name.removesuffix("LICENSE")):
            return "directory-license", key
    if path == "sdk/helper/ocsp/ocsp_test.go":
        return "copyright", "pending/Snowflake-OCSP-attribution.txt"
    if path.endswith(".pb.go"):
        proto = path.removesuffix(".pb.go") + ".proto"
        if not re.search(rb"^// source: " + re.escape(proto.encode()) + rb"$", data, re.M):
            raise ValueError(f"Unexpected protobuf source: {path}")
        return "generated", proto
    return "review", ""


def build_report(index, current, previous):
    origins = {i["path"]: name for name, items in index["noticeOrigins"].items() for i in items}
    prefix = "openbao-" + index["commit"] + "/"
    rows = []
    for entry in index["withoutMplHeader"]:
        path = entry["path"]
        data = current.read(prefix + path)
        if sha256(data).hexdigest() != entry["sha256"]:
            raise ValueError(f"Source mismatch: {path}")
        old = previous.read("openbao-2.7.3/" + path)
        kind, ref = evidence(path, data, origins)
        proto = sha256(current.read(prefix + ref)).hexdigest() if kind == "generated" else ""
        rows.append(dict(path=path, binary_path=entry["binaryPathFound"], changed=old != data,
                         test_file=path.endswith("_test.go"), evidence=kind, reference=ref,
                         sha256_274=entry["sha256"], sha256_273=sha256(old).hexdigest(), proto_sha256=proto))
    rows.sort(key=lambda r: (not r["binary_path"], not r["changed"], r["path"]))
    output = StringIO()
    writer = csv.DictWriter(output, fieldnames=list(rows[0]), lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    print("Evidence:", dict(Counter(r["evidence"] for r in rows)), "Distribution pending.")
    return output.getvalue().encode()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--download", action="store_true", help="Fetch missing upstream comparison inputs")
    parser.add_argument("--create", type=Path, help="Write a new CSV instead of checking the archived one")
    args = parser.parse_args()
    base = ROOT / "1218-artifact-check"
    folder = base / "notice-inputs"
    if args.download:
        folder.mkdir(exist_ok=True)
    files = attr["verify"](ROOT / "1228-bao/attributions.zip")
    inputs = {name: load_input(folder, name, args.download) for name in INPUTS}
    check_texts(files, inputs, base / "openbao-module-cache")
    index = json.loads(files["index.json"])
    raw = (base / "openbao-source.zip").read_bytes()
    if sha256(raw).hexdigest() != index["sourceSha256"]:
        parser.error("Unexpected OpenBao 2.7.4 ZIP")
    with ZipFile(BytesIO(raw)) as current, ZipFile(BytesIO(inputs[PREVIOUS])) as previous:
        report = build_report(index, current, previous)
    if args.create:
        with args.create.open("xb") as out:
            out.write(report)
    elif report != (ROOT / "1228-bao/header-review.csv").read_bytes():
        parser.error("Archived file review differs from source evidence")
