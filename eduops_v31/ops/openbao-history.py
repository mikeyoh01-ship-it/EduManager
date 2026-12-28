"""Trace the V51 header-review paths through OpenBao's first-parent Git history."""
import argparse
from collections import defaultdict
import csv
from hashlib import sha1, sha256
from io import StringIO
import json
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[2] / "output/security-v51"
BASE = "0439ef5812538733afb277b4445a54706edc1db7"
HEAD = "d4c90227aed1b223f313500d5aaccef7c39fdc3f"
HEADER_SHA = "77d40bab709471755dd542487269199def6dd76a9da65b0122b92a4b367cec10"
MARKERS = re.compile(rb"spdx|copyright|licen[cs]e|permission is hereby|redistribution", re.I)


def git(repo, *args):
    return subprocess.check_output(
        ["git", "-C", str(repo), "--no-replace-objects", *args], encoding="utf8",
        env={**os.environ, "GIT_NO_LAZY_FETCH": "1", "GIT_TERMINAL_PROMPT": "0"}).strip()


def read_history(repo, paths):
    if git(repo, "rev-parse", "--is-shallow-repository") != "false":
        raise ValueError("Complete history required")
    log = git(repo, "log", "--first-parent", "--diff-merges=first-parent", "--no-renames",
              "--raw", "--no-abbrev", "--format=@%H %cs", HEAD, "--", *sorted(paths))
    events = defaultdict(list)
    for line in log.splitlines():
        if line.startswith("@"):
            commit, date = line[1:].split()
        elif line.startswith(":"):
            raw, path = line.split("\t")
            _, _, old, new, status = raw.split()
            events[path].append((commit, date, status, old, new))
    return events


def addition(events, path):
    return next(row for row in events[path] if row[2] == "A")


def predecessor(events, path, added):
    # Only follow the internal/ reorganization if the old path disappeared
    # in the same commit. A changed blob is a lead, not an exact move.
    if not path.startswith("internal/"):
        return "", ""
    prior = path.removeprefix("internal/")
    for commit, _, status, old, _ in events.get(prior, ()):
        if status == "D" and commit == added[0]:
            return prior, "identical" if old == added[4] else "different"
    return "", ""


def blob(data):
    return sha1(b"blob %d\0" % len(data) + data).hexdigest()


def compare_move(before, after):
    if [s for s in before.splitlines() if MARKERS.search(s)] != [
            s for s in after.splitlines() if MARKERS.search(s)]:
        raise ValueError("Notice markers changed during move")

    def imports(data, moved=False):
        def normalize(match):
            block = match[1]
            if moved:
                block = block.replace(b'"github.com/openbao/openbao/v2/internal/', b'"github.com/openbao/openbao/')
            return b"import (\n" + b"\n".join(sorted(block.split(b"\n"))) + b"\n)"
        return re.sub(rb"(?ms)^import \(\n(.*?)\n\)$", normalize, data)

    normalized = imports(after, moved=True)
    if normalized == imports(before):
        return "module-path-only"
    if normalized.replace(b'"../../../../", ".release/docker/', b'"../../../", ".release/docker/') == imports(before):
        return "module-and-relative-path"
    return "other"


def compare_blobs(repo, pairs):
    ids = list(dict.fromkeys(key for pair in pairs.values() for key in pair))
    blobs = {}
    result = subprocess.run(["git", "-C", str(repo), "--no-replace-objects", "cat-file", "--batch"],
                            input="".join(k + "\n" for k in ids).encode(), stdout=subprocess.PIPE,
                            env={**os.environ, "GIT_NO_LAZY_FETCH": "1"}, check=True)
    pos = 0
    for key in ids:
        end = result.stdout.index(b"\n", pos)
        fields = result.stdout[pos:end].split()
        if fields[:2] != [key.encode(), b"blob"]:
            raise ValueError(f"Missing move evidence: {key}")
        pos = end + 1 + int(fields[2])
        data = result.stdout[end + 1:pos]
        if blob(data) != key:
            raise ValueError("Unexpected blob contents")
        blobs[key] = data
        pos += 1
    return {name: compare_move(blobs[old], blobs[new]) for name, (old, new) in pairs.items()}


def verify_tree(repo, ref, archive, prefix, rows, field):
    tree = {}
    for line in git(repo, "ls-tree", "-r", ref, "--", "LICENSE", *(r["path"] for r in rows)).splitlines():
        meta, path = line.split("\t")
        tree[path] = meta.split()[2]
    with ZipFile(archive) as z:
        for row in rows:
            path = row["path"]
            data = z.read(prefix + path)
            if sha256(data).hexdigest() != row[field] or blob(data) != tree[path]:
                raise ValueError(f"Git and source archive differ: {path}")
            if row["changed"] == "True" and MARKERS.search(data):
                raise ValueError(f"Reassess notice markers in changed file: {path}")
        if blob(z.read(prefix + "LICENSE")) != tree["LICENSE"]:
            raise ValueError("License mismatch")
    return tree


def collect(repo, inputs):
    raw = (ROOT / "1228-bao/header-review.csv").read_bytes()
    if sha256(raw).hexdigest() != HEADER_SHA:
        raise ValueError("Unexpected header review")
    rows = list(csv.DictReader(StringIO(raw.decode())))
    previous = verify_tree(repo, BASE, inputs / "notice-inputs/openbao-2.7.3.zip",
                           "openbao-2.7.3/", rows, "sha256_273")
    current = verify_tree(repo, HEAD, inputs / "openbao-source.zip",
                          "openbao-" + HEAD + "/", rows, "sha256_274")
    if git(repo, "rev-parse", HEAD + "~19") != BASE:
        raise ValueError("Unexpected release ancestry")
    commits = git(repo, "rev-list", "--first-parent", BASE + ".." + HEAD).splitlines()
    paths = {r["path"] for r in rows}
    history = read_history(repo, paths | {p.removeprefix("internal/") for p in paths} | {"LICENSE"})
    result, metadata, pairs = [], {}, {}
    for row in rows:
        path = row["path"]
        added = addition(history, path)
        prior, match = predecessor(history, path, added)
        prior_added = addition(history, prior) if prior else None
        if match == "different":
            removed = next(e for e in history[prior] if e[0] == added[0] and e[2] == "D")
            pairs[path] = (removed[3], added[4])
        changes = [event[0] for event in history[path] if event[0] in commits]
        if history[path][0][4] != current[path]:
            raise ValueError(f"History tip differs: {path}")
        for commit in changes:
            if commit not in metadata:
                headers, message = git(repo, "cat-file", "commit", commit).split("\n\n", 1)
                metadata[commit] = dict(signatureHeader="\ngpgsig " in headers,
                                        signOffLine=any(l.startswith("Signed-off-by:") for l in message.splitlines()))
        result.append(dict(path=path, binaryPathFound=row["binary_path"] == "True",
                           oldBlob=previous[path], newBlob=current[path], releaseChanges=changes,
                           pathAdded=added[0], pathAddedDate=added[1], priorPath=prior,
                           priorBlobComparison=match, priorPathAdded=prior_added[0] if prior_added else ""))
    comparisons = compare_blobs(repo, pairs)
    for entry in result:
        if entry["path"] in comparisons:
            entry["moveChange"] = comparisons[entry["path"]]
    return dict(base=BASE, head=HEAD, headerReviewSha256=HEADER_SHA, firstParentCommits=len(commits),
                licenseBlobs=[previous["LICENSE"], current["LICENSE"]], commits=metadata,
                paths=result, distributionApproved=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--create", type=Path)
    args = parser.parse_args()
    inputs = ROOT / "1218-artifact-check"
    result = collect(inputs / "notice-inputs/openbao-history.git", inputs)
    if args.create:
        with args.create.open("x", encoding="utf8", newline="\n") as stream:
            json.dump(result, stream, indent=2)
            stream.write("\n")
    elif result != json.loads((ROOT / "1228-bao/history.json").read_bytes()):
        parser.error("Archived Git history differs")
    print(len(result["paths"]), "paths checked. Distribution pending.")
