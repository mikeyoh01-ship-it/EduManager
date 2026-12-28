from collections import Counter
import csv
from hashlib import sha256
import json
from pathlib import Path
import runpy
import unittest


history = runpy.run_path(str(Path(__file__).resolve().parents[2] / "openbao-history.py"))


class OpenBaoHistory(unittest.TestCase):
    def test_archived_scope_and_changes(self):
        folder = history["ROOT"] / "1228-bao"
        report = json.loads((folder / "history.json").read_bytes())
        source = (folder / "header-review.csv").read_bytes()
        self.assertEqual(report["headerReviewSha256"], sha256(source).hexdigest())
        self.assertEqual((report["base"], report["head"]), (history["BASE"], history["HEAD"]))
        self.assertFalse(report["distributionApproved"])
        rows = report["paths"]
        headers = list(csv.DictReader(source.decode().splitlines()))
        self.assertEqual([row["path"] for row in rows], [h["path"] for h in headers])
        for row, header in zip(rows, headers):
            self.assertEqual(row["binaryPathFound"], header["binary_path"] == "True")
            self.assertEqual(row["oldBlob"] != row["newBlob"], header["changed"] == "True")
            self.assertEqual(bool(row["releaseChanges"]), header["changed"] == "True")
        commits = Counter(c for row in rows for c in row["releaseChanges"])
        self.assertEqual(set(commits), set(report["commits"]))
        self.assertEqual(sorted(commits.values()), [1, 1, 4])
        self.assertEqual(Counter(r["priorBlobComparison"] for r in rows),
                         {"identical": 61, "different": 22, "": 31})
        self.assertEqual(Counter(r["moveChange"] for r in rows if "moveChange" in r),
                         {"module-path-only": 19, "module-and-relative-path": 1, "other": 2})

    def test_prior_path_requires_same_commit_deletion(self):
        added = ("new", "date", "A", "0", "x")
        events = {"a.go": [("other", "date", "D", "x", "0")]}
        find = history["predecessor"]
        self.assertEqual(find(events, "internal/a.go", added), ("", ""))
        events["a.go"].append(("new", "date", "D", "y", "0"))
        self.assertEqual(find(events, "internal/a.go", added), ("a.go", "different"))

    def test_move_cannot_hide_notice_or_other_edits(self):
        old = b'import (\n\t"github.com/openbao/openbao/helper"\n\t"fmt"\n)\n'
        new = b'import (\n\t"fmt"\n\t"github.com/openbao/openbao/v2/internal/helper"\n)\n'
        compare = history["compare_move"]
        self.assertEqual(compare(old, new), "module-path-only")
        self.assertEqual(compare(old, new + b"var x int\n"), "other")
        with self.assertRaisesRegex(ValueError, "Notice markers"):
            compare(b"// Copyright holder\n" + old, new)
