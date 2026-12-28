"""Verify pinned OpenBao module ZIP contents and archived notices without extracting or running code."""
import argparse
from base64 import b64encode
from concurrent.futures import ThreadPoolExecutor
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import runpy
import time
from urllib.error import URLError
from urllib.request import urlopen
from zipfile import BadZipFile, ZipFile


check = runpy.run_path(str(Path(__file__).with_name("check-openbao-source.py")))
go = check["refresh"]["go"]
ROOT = check["ROOT"]
LIMIT = 128 * 1024 * 1024


def module_hash(raw, module, version):
    # Go h1 covers the sorted paths and file contents, not the ZIP container bytes.
    prefix = f"{module}@{version}/"
    digest = sha256()
    with ZipFile(BytesIO(raw)) as archive:
        names = archive.namelist()
        if not names or len(names) != len(set(names)) or sum(i.file_size for i in archive.infolist()) > (500 << 20):
            raise ValueError("Invalid module inventory")
        for name in sorted(names):
            if not name.startswith(prefix) or "\n" in name:
                raise ValueError("Unexpected module path")
            content = sha256()
            with archive.open(name) as stream:
                for block in iter(lambda: stream.read(1024 * 1024), b""):
                    content.update(block)
            digest.update(f"{content.hexdigest()}  {name}\n".encode())
    return "h1:" + b64encode(digest.digest()).decode()


def retrieve(url):
    if not url or not url.startswith("https://proxy.golang.org/"):
        raise ValueError("Expected public Go proxy URL")
    for attempt in range(3):
        try:
            with urlopen(url, timeout=60) as response:
                data = response.read(LIMIT + 1)
            if len(data) > LIMIT:
                raise ValueError("Module exceeds size limit")
            return data
        except (URLError, TimeoutError):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)


def verify_one(item, sums, cache, download):
    module, version = item["module"], item["version"]
    expected = sums[module, version]
    path = cache / (sha256(expected.encode()).hexdigest() + ".zip")
    if path.exists():
        if path.stat().st_size > LIMIT:
            raise ValueError("Cached module exceeds size limit")
        data = path.read_bytes()
    elif download:
        data = retrieve(go["link"](module, version))
    else:
        raise ValueError("Not cached")
    actual = module_hash(data, module, version)
    if actual != expected:
        raise ValueError("Module checksum mismatch")
    notices = go["notices"](data, module, version)
    if {k: sha256(v).hexdigest() for k, v in notices.items()} != item["files"]:
        raise ValueError("Module notices differ")
    if not path.exists():
        path.write_bytes(data)
    return dict(module=module, version=version, checksum=actual, notices=len(notices))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--download", action="store_true", help="Fetch missing ZIPs from the public Go proxy")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    review = check["review_source"](args.source)
    with ZipFile(args.source) as archive:
        lines = archive.read("openbao-" + review["commit"] + "/go.sum").decode().splitlines()
        sums = {(m, v): h for m, v, h in map(str.split, lines)}
    with ZipFile(ROOT / "1218-notices/openbao-notices-v51.zip") as archive:
        items = [i for i in json.loads(archive.read("index.json"))
                 if i["version"] and i["module"] not in ("stdlib", check["MAIN"])]
    if len(items) != review["externalRequirementsWithSum"]:
        parser.error("Unexpected external module count")
    cache = ROOT / "1218-artifact-check/openbao-module-cache"
    if args.download:
        cache.mkdir(exist_ok=True)
    verified, failures = [], []
    with ThreadPoolExecutor(max_workers=6) as pool:
        tasks = [(i, pool.submit(verify_one, i, sums, cache, args.download)) for i in items]
        for item, task in tasks:
            try:
                verified.append(task.result())
            except (OSError, ValueError, BadZipFile) as error:
                failures.append(dict(module=item["module"], error=str(error)))
                print(item["module"], error, flush=True)
    missing = [i["module"] for i in verified if not i["notices"]]
    print("Verified", len(verified), "Failed", len(failures), "No root notices:", missing)
    print("Distribution pending. This check covers module integrity only.")
    if args.output:
        result = dict(image=review["image"], sourceSha256=check["SOURCE"], noticeSha256=check["NOTICES"],
                      securityBlocked=review["securityBlocked"], pendingNotices=review["pendingNotices"],
                      verified=verified, failures=failures, distributionApproved=False)
        args.output.write_bytes((json.dumps(result, indent=2) + "\n").encode())
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
