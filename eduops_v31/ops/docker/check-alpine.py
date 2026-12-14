"""Cross-check Alpine source package versions against published Alpine secfixes."""
import argparse
import hashlib
import json
import re
import subprocess
import urllib.request
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("report", type=Path)
args = parser.parse_args()
raw_report = args.report.read_bytes()
summary = json.loads(args.report.with_name("summary.json").read_bytes())
entry, = [i for i in summary["images"] if i["report"] == args.report.name]
if not summary["complete"] or hashlib.sha256(raw_report).hexdigest() != entry["sha256"]:
    raise ValueError("Incomplete scan or report digest mismatch")
report = json.loads(raw_report)
os_info = report["Metadata"]["OS"]
if os_info["Family"] != "alpine" or not re.fullmatch(r"3\.\d+\.\d+", os_info["Name"]):
    raise ValueError("Expected a versioned Alpine report")
branch = "v" + os_info["Name"].rsplit(".", 1)[0]
sources = {(p["SrcName"], p["SrcVersion"]) for r in report["Results"] for p in r.get("Packages", [])}
if not sources:
    raise ValueError("Missing source package inventory")
checks = set()
dbs = {}
for repo in ("main", "community"):
    url = f"https://secdb.alpinelinux.org/{branch}/{repo}.json"
    with urllib.request.urlopen(url, timeout=45) as response:
        raw = response.read()
    db = json.loads(raw)
    if db["distroversion"] != branch or db["reponame"] != repo:
        raise ValueError("Unexpected Alpine branch or repository")
    dbs[url] = hashlib.sha256(raw).hexdigest()
    for record in db["packages"]:
        pkg = record["pkg"]
        for name, installed in sources:
            if name == pkg["name"]:
                for fixed in pkg.get("secfixes", {}):
                    if fixed != "0":
                        checks.add((name, installed, fixed))
ordered = sorted(checks)
if not ordered:
    raise ValueError("No security fix versions to compare")
# Use Alpine's version ordering. Database values are passed as data, never shell commands.
pairs = "".join(f"{installed} {fixed}\n" for _, installed, fixed in ordered)
# Docker Desktop may reference the image by index digest instead of config digest.
ref = entry["id"]
if not re.fullmatch(r"sha256:[0-9a-f]{64}", ref):
    raise ValueError("Invalid image digest")
item = json.loads(subprocess.check_output(["docker", "image", "inspect", ref]))[0]
if item["Id"] != ref:
    raise ValueError("Image identity mismatch")
cmd = ["docker", "run", "--rm", "-i", "--network", "none", "--pull=never", "--read-only",
       "--cap-drop", "ALL", "--entrypoint", "sh", ref, "-ec",
       'while read -r a b; do apk version -t "$a" "$b"; done']
results = subprocess.check_output(cmd, input=pairs.encode("ascii")).decode().splitlines()
if len(results) != len(ordered) or set(results) - {"<", "=", ">"}:
    raise ValueError("Incomplete apk comparison")
pending = [c for c, result in zip(ordered, results) if result == "<"]
print(json.dumps(dict(image=ref, databases=dbs, sources=len(sources), comparisons=len(ordered),
                      pending=pending), indent=2))
if pending:
    raise SystemExit(1)
