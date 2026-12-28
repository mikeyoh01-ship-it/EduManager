"""Build or check supplemental attribution evidence for the pinned OpenBao binary."""
import argparse
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import re
import runpy
from zipfile import ZipFile


OPS = Path(__file__).resolve().parent
source = runpy.run_path(str(OPS / "check-openbao-source.py"))
refresh = source["refresh"]
review = refresh["review"]
BINARY = "5c89a3f9548bcde54f33f2c55b7eb378814d100c63a7ce8f332ba9330f9ec04a"
MANIFEST = "26741f4af5c9224b8f29787b94ac0f0223217a751c262dd14e9c38efdcce16b7"
BUILD_ROOT = b"/home/runner/work/openbao/openbao/"
LINE = {
    "pq-MIT.txt": ("sdk/database/helper/dbutil/parseurl.go", "sdk/database/helper/dbutil/quoteidentifier.go"),
    "GoGo.txt": ("internal/physical/raft/io.go", "internal/physical/raft/varint.go"),
    "hostutil.txt": ("internal/helper/hostutil/hostinfo_util.go",),
}
BLOCK = {"Snowflake-Apache-2.0.txt": "sdk/helper/ocsp/client.go",
         "CloudFlare.txt": "internal/builtin/credential/cert/test_responder.go"}
LICENSE = {"OpenBao.txt": "LICENSE", "scram-MIT.txt": "internal/builtin/database/postgresql/scram/LICENSE",
           "homedir-MIT.txt": "internal/helper/homedir/LICENSE"}


def line_notice(raw):
    lines = raw.split(b"\n\n", 1)[0].splitlines()
    if not lines or not all(line.startswith(b"//") for line in lines):
        raise ValueError("Missing license header")
    return b"".join(line[2:].removeprefix(b" ") + b"\n" for line in lines)


def collect(archive, binary):
    result = source["review_source"](archive)
    raw = binary.read_bytes()
    if sha256(raw).hexdigest() != BINARY:
        raise ValueError("Unexpected OpenBao executable")
    paths = {s.decode() for s in re.findall(re.escape(BUILD_ROOT) + rb"([a-zA-Z0-9_./-]+\.go)\x00", raw)}
    prefix = "openbao-" + result["commit"] + "/"
    counts, missing, origins = Counter(), [], {}
    with ZipFile(archive) as z:
        def read(path):
            return z.read(prefix + path)

        names = [n[len(prefix):] for n in z.namelist() if not n.endswith("/")]
        boundaries = sorted((n[:-6] for n in names if n.endswith("/go.mod")), key=len, reverse=True)
        for name in sorted(names):
            if not name.endswith(".go"):
                continue
            module = next(("./" + p[:-1] for p in boundaries if name.startswith(p)), ".")
            if module != "." and module not in result["localModules"]:
                continue
            data = read(name)
            counts[module] += 1
            if b"SPDX-License-Identifier: MPL-2.0" not in data.split(b"package ", 1)[0]:
                missing.append(dict(module=module, path=name, sha256=sha256(data).hexdigest(),
                                    binaryPathFound=name in paths))
        files = {key: read(path) for key, path in LICENSE.items()}
        for key, names in LINE.items():
            texts = {line_notice(read(n)) for n in names}
            if len(texts) != 1:
                raise ValueError("Source headers differ: " + key)
            files[key] = texts.pop()
        for key, name in BLOCK.items():
            notice = read(name).rsplit(b"/*\n", 1)
            if len(notice) != 2 or not notice[1].endswith(b"*/\n"):
                raise ValueError("Missing final license block: " + name)
            files[key] = notice[1][:-3]
        sources = dict(LINE)
        sources.update({key: (path,) for key, path in {**BLOCK, **LICENSE}.items()})
        for key, paths_for_notice in sources.items():
            origins[key] = [{"path": name, "sha256": sha256(read(name)).hexdigest()} for name in paths_for_notice]
    for key, digest in refresh["NOTICE_HASHES"].items():
        if sha256(files[key]).hexdigest() != digest:
            raise ValueError("Notice differs from retained evidence: " + key)
    pending = runpy.run_path(str(OPS / "resolute-notices.py"))["openbao_review"]()
    files.update({"pending/" + Path(name).name: data for name, data in pending.items()})
    files["index.json"] = json.dumps(dict(**result, binarySha256=BINARY, goFiles=counts,
                                         withoutMplHeader=missing, noticeOrigins=origins),
                                     sort_keys=True, indent=2).encode()
    files["README.txt"] = (
        b"OpenBao 2.7.4 supplemental review only. Distribution pending.\n"
        b"See index.json for source paths and digests. A binary path match does not prove execution.\n"
        b"A missing path or header does not determine inclusion or license terms.\n"
        b"The pending folder contains a draft and a later license with unconfirmed scope.\n"
    )
    return files


def verify(path):
    files = review["checked_files"](path)
    if sha256(review["manifest"](files)).hexdigest() != MANIFEST:
        raise ValueError("Supplemental attribution snapshot mismatch")
    return files


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--inputs", nargs=2, type=Path, metavar=("SOURCE_ZIP", "BAO_BINARY"))
    parser.add_argument("--create", action="store_true")
    args = parser.parse_args()
    if args.create and not args.inputs:
        parser.error("--create requires --inputs")
    expected = collect(*args.inputs) if args.inputs else None
    if args.create:
        refresh["write_zip"](args.output, {**expected, "SHA256SUMS": review["manifest"](expected)})
    actual = verify(args.output)
    if expected is not None and actual != expected:
        parser.error("Contents differ from source evidence")
    print("Source and binary compared." if expected else "Archived snapshot verified.", "Distribution pending.")
