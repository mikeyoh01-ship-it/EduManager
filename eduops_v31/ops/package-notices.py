"""Build an application-only notice review archive from the JAR and locked web dependencies."""
import argparse
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import runpy
import subprocess
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

OPS = Path(__file__).resolve().parent
WEB = OPS.parent / "frontend"
SECURITY = runpy.run_path(str(OPS / "github/check-security.py"))
REVIEW = SECURITY["REVIEW"]
index = runpy.run_path(str(OPS / "review-dependencies.py"))["notice_index"]


def assemble(jar):
    bom = (jar.parent / "application.cdx.json").read_bytes()
    components = json.loads(bom)["components"]
    entries = index(jar, components)
    if entries != json.loads((jar.parent / "backend-notices.json").read_bytes()):
        raise ValueError("Embedded notice inventory has changed")
    SECURITY["check_sources"](entries)
    web = subprocess.check_output([
        "node", "--input-type=module", "-e",
        "import { notices } from './scripts/notices.mjs';process.stdout.write(notices(process.cwd()))"
    ], cwd=WEB)
    headers = set(web.decode().splitlines())
    npm = [item for item in components if item["purl"].startswith("pkg:npm/")]
    if not npm or len(npm) + len(entries) != len(components):
        raise ValueError("Incomplete application inventory")
    for item in npm:
        name = item["purl"][8:].replace("%40", "@")
        if f"{name} ({item['licenses'][0]['license']['name']})" not in headers:
            raise ValueError(f"Web notice missing for {name}")
    files = {"web/THIRD-PARTY-NOTICES.txt": web, "application.cdx.json": bom,
             "backend-notices.json": (jar.parent / "backend-notices.json").read_bytes()}
    libraries = {e["jarSha256"]: e for e in entries}
    lines = ["V51 application notice review", "Distribution approval pending. Excludes OS, JRE and services.",
             "Application SHA-256 " + sha256(jar.read_bytes()).hexdigest(), ""]
    with ZipFile(jar) as app:
        for member in app.namelist():
            if not member.startswith("BOOT-INF/lib/") or not member.endswith(".jar"):
                continue
            data = app.read(member)
            entry = libraries.pop(sha256(data).hexdigest())
            folder = "maven/" + Path(member).name + "/"
            lines.append(entry["purl"] + "  " + " | ".join(entry["declared"]) + "  " +
                         (folder if entry["embeddedSha256"] else "see evidence/source-review.json"))
            with ZipFile(BytesIO(data)) as lib:
                for path, digest in entry["embeddedSha256"].items():
                    key = folder + path
                    if any(x in ("", ".", "..") for x in key.split("/")) or "\\" in key or ":" in key or key in files:
                        raise ValueError("Invalid notice path")
                    content = lib.read(path)
                    if sha256(content).hexdigest() != digest:
                        raise ValueError("Notice hash mismatch")
                    files[key] = content
    if libraries:
        raise ValueError("Missing nested libraries")
    for name in ["source-review.json", "curvesapi-BSD.txt", "client_java-LICENSE.txt",
                 "client_java-NOTICE.txt", "SparseBitSet-LICENSE.txt", "protobuf-LICENSE.txt"]:
        files["evidence/" + name] = (REVIEW / name).read_bytes()
    files["README.txt"] = ("\n".join(lines) + "\n").encode()
    files["SHA256SUMS"] = "".join(f"{sha256(files[k]).hexdigest()}  {k}\n" for k in sorted(files)).encode()
    return files


def package(jar, output):
    files = assemble(jar)
    with ZipFile(output, "x") as bundle:
        for key in sorted(files):
            bundle.writestr(ZipInfo(key), files[key], compress_type=ZIP_DEFLATED)
    with ZipFile(output) as bundle:
        if bundle.namelist() != sorted(files) or any(bundle.read(k) != v for k, v in files.items()):
            raise ValueError("Archive verification failed")
    print(len(files), "files verified", sha256(output.read_bytes()).hexdigest())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    package(args.jar, args.output)
