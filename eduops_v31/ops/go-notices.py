"""Collect version-specific Go module notices for the V51 runtime review only."""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import csv
from hashlib import sha256
from io import BytesIO, StringIO
import json
from pathlib import Path
import re
from urllib.error import HTTPError
from urllib.request import urlopen
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, BadZipFile

ROOT = Path(__file__).resolve().parents[2] / "output/security-v51/1216-notices"
PUBLIC = set("github.com go.opentelemetry.io golang.org google.golang.org k8s.io gopkg.in cloud.google.com sigs.k8s.io go.uber.org go.yaml.in go.etcd.io filippo.io connectrpc.com cel.dev dario.cat go4.org gocloud.dev gomodules.xyz gonum.org modernc.org software.sslmate.com xorm.io zgo.at".split())
LIMIT = 64 * 1024 * 1024
DIRECT = {
    ("stdlib", "v1.27.3"): "golang/go/go1.27.3/LICENSE",
    ("stdlib", "v1.27.4"): "golang/go/go1.27.4/LICENSE",
    ("github.com/RoaringBitmap/roaring/v2", "v2.14.5"): "RoaringBitmap/roaring/v2.14.5/LICENSE",
}


def digest(data):
    return sha256(data).hexdigest()


def link(module, version):
    if (module, version) in DIRECT:
        return "https://raw.githubusercontent.com/" + DIRECT[module, version]
    parts = module.split("/")
    if parts[0] not in PUBLIC or any(not re.fullmatch(r"[\w-][\w.+-]*", s, re.ASCII) for s in parts):
        return None
    if not re.fullmatch(r"v\d+\.\d+\.\d+(?:-[A-Za-z0-9.-]+)?(?:\+incompatible)?", version):
        return None
    path = re.sub("[A-Z]", lambda m: "!" + m[0].lower(), f"{module}/@v/{version}.zip")
    return "https://proxy.golang.org/" + path


def notices(raw, module, version):
    prefix = f"{module}@{version}/"
    result = {}
    with ZipFile(BytesIO(raw)) as z:
        for item in z.infolist():
            if not item.filename.startswith(prefix):
                raise ValueError("unexpected module")
            name = item.filename[len(prefix):]
            if name.lower().endswith(".go"):
                continue
            if not re.fullmatch(r"(?:licen[cs]e|copying|notice|copyright|unlicense|open_source_license)(?:[._-][a-z0-9._-]+)?", name, re.I):
                continue
            if item.file_size > 8 * 1024 * 1024 or len(result) >= 32 or name in result:
                raise ValueError("invalid notice")
            data = z.read(item)
            if data.strip() and b"\0" not in data:
                result[name] = data
    return result


def collect(pair):
    module, version = pair
    url = link(module, version)
    if not url:
        return "manual", {}
    try:
        with urlopen(url, timeout=12) as response:
            if int(response.headers.get("Content-Length", 0)) > LIMIT:
                return "size_limit", {}
            raw = response.read(LIMIT + 1)
        if len(raw) > LIMIT:
            return "size_limit", {}
        if pair in DIRECT:
            if not raw.strip() or len(raw) > 512 * 1024 or b"\0" in raw or b"<html" in raw.lower():
                return "read_error", {}
            return "collected", {"LICENSE": raw}
        files = notices(raw, module, version)
        if not files:
            return "no_root_notice", {}
        if not any(k.lower().startswith(("licen", "copying", "unlicense")) for k in files):
            return "notice_only", files
        return "collected", files
    except HTTPError as err:
        return f"http_{err.code}", {}
    except (OSError, ValueError, BadZipFile, RuntimeError, EOFError):
        return "read_error", {}


def inventory():
    path = ROOT / "runtime-notices-v51.zip"
    if (ROOT / "SHA256SUMS").read_text().strip() != f"{digest(path.read_bytes())}  {path.name}":
        raise ValueError("Runtime archive mismatch")
    with ZipFile(path) as z:
        rows = csv.DictReader(StringIO(z.read("inventory.csv").decode("utf-8-sig")))
        return Counter((r["package"], r["version"]) for r in rows if r["type"] == "gobinary")


def outstanding(modules):
    output = StringIO()
    writer = csv.writer(output)
    writer.writerow(["module", "version", "rows", "status"])
    for item in modules:
        if item["status"] != "collected":
            writer.writerow([item[key] for key in ("module", "version", "rows", "status")])
    return output.getvalue().encode("utf-8-sig")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int)
    parser.add_argument("--verify", action="store_true")
    args = parser.parse_args()
    counts = inventory()
    pairs = sorted(counts, key=lambda k: (-counts[k], k))
    path = ROOT / "go-notices.zip"
    manifest = ROOT / "go-notices.json"
    review = ROOT / "go-pending.csv"
    saved = {}
    if path.exists() or manifest.exists():
        index = json.loads(manifest.read_bytes())
        if digest(path.read_bytes()) != index["sha256"]:
            raise ValueError("Go notice archive mismatch")
        with ZipFile(path) as z:
            if z.testzip() or json.loads(z.read("index.json")) != index["modules"]:
                raise ValueError("Go notice index mismatch")
            for item in index["modules"]:
                pair = item["module"], item["version"]
                if not args.verify and item["status"] != "collected" and item["url"] != link(*pair):
                    saved[pair] = "pending", {}
                    continue
                if item["rows"] != counts[pair] or item["url"] != link(*pair):
                    raise ValueError("Module mismatch")
                files = {k: z.read("texts/" + v) for k, v in item["files"].items()}
                if any(digest(v) != item["files"][k] for k, v in files.items()):
                    raise ValueError("Notice mismatch")
                if item["status"] == "collected" and not files:
                    raise ValueError("Missing notice")
                saved[pair] = item["status"], files
            if list(saved) != pairs or len(saved) != len(index["modules"]):
                raise ValueError("Incomplete module index")
    if args.verify:
        if not saved:
            raise ValueError("Missing archive")
        if any(k.lower().endswith(".go") for _, files in saved.values() for k in files):
            raise ValueError("Unexpected Go source file")
        if Counter(status for status, _ in saved.values()) != index["counts"]:
            raise ValueError("Status count mismatch")
        rows = Counter()
        for pair, (status, _) in saved.items():
            rows[status] += counts[pair]
        if rows != index["rows"] or review.read_bytes() != outstanding(index["modules"]):
            raise ValueError("Pending module inventory mismatch")
        print("Verified", len(saved), "module/version pairs")
        return
    pending = [p for p in pairs if link(*p) and (saved.get(p, ("pending",))[0] in
               ("pending", "size_limit", "read_error", "http_429", "http_502", "http_503", "http_504")
               or any(k.lower().endswith(".go") for k in saved[p][1]))]
    with ThreadPoolExecutor(max_workers=2) as pool:
        batch = pending[:args.limit]
        saved.update(zip(batch, pool.map(collect, batch)))
    modules, texts = [], {}
    totals, rows = Counter(), Counter()
    for pair in pairs:
        status, files = saved.get(pair, ("pending" if link(*pair) else "manual", {}))
        totals[status] += 1
        rows[status] += counts[pair]
        texts.update({digest(v): v for v in files.values()})
        modules.append(dict(module=pair[0], version=pair[1], rows=counts[pair], status=status,
                            url=link(*pair), files={k: digest(v) for k, v in files.items()}))
    with ZipFile(path, "w") as z:
        for key, data in sorted(texts.items()):
            z.writestr(ZipInfo("texts/" + key), data, compress_type=ZIP_DEFLATED)
        z.writestr(ZipInfo("index.json"), json.dumps(modules, indent=2), compress_type=ZIP_DEFLATED)
    index = dict(sha256=digest(path.read_bytes()), counts=totals, rows=rows, modules=modules)
    manifest.write_bytes(json.dumps(index, indent=2).encode())
    review.write_bytes(outstanding(modules))
    print(totals, rows, len(texts))


if __name__ == "__main__":
    main()
