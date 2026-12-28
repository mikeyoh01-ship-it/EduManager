from collections import Counter
import csv
from hashlib import sha256
from io import StringIO
import json
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory
import unittest


headers = runpy.run_path(str(Path(__file__).resolve().parents[2] / "review-openbao-headers.py"))


class OpenBaoHeaders(unittest.TestCase):
    def test_snapshot_matches_all_review_paths(self):
        folder = headers["ROOT"] / "1228-bao"
        files = headers["attr"]["verify"](folder / "attributions.zip")
        index = json.loads(files["index.json"])
        raw = (folder / "header-review.csv").read_bytes()
        self.assertEqual(sha256(raw).hexdigest(),
                         "77d40bab709471755dd542487269199def6dd76a9da65b0122b92a4b367cec10")
        rows = list(csv.DictReader(StringIO(raw.decode())))
        expected = [(r["path"], r["sha256"], str(r["binaryPathFound"])) for r in index["withoutMplHeader"]]
        self.assertCountEqual([(r["path"], r["sha256_274"], r["binary_path"]) for r in rows], expected)
        self.assertEqual(Counter(r["evidence"] for r in rows),
                         {"embedded-notice": 6, "directory-license": 4, "copyright": 1, "generated": 2, "review": 101})
        for row in rows:
            self.assertEqual(row["changed"], str(row["sha256_273"] != row["sha256_274"]))
            if row["evidence"] == "generated":
                self.assertRegex(row["proto_sha256"], r"^[a-f0-9]{64}$")
            elif row["reference"]:
                self.assertIn(row["reference"], files)

    def test_directory_scope_and_generated_source(self):
        classify = headers["evidence"]
        self.assertEqual(classify("internal/helper/homedir/example.go", b"", {})[1], "homedir-MIT.txt")
        self.assertEqual(classify("internal/helper/homedir-extra/example.go", b"", {}), ("review", ""))
        self.assertEqual(classify("a.pb.go", b"// source: a.proto\n", {}), ("generated", "a.proto"))
        with self.assertRaisesRegex(ValueError, "protobuf source"):
            classify("a.pb.go", b"// source: b.proto\n", {})

    def test_changed_upstream_file_rejected_before_comparison(self):
        with TemporaryDirectory() as tmp:
            (Path(tmp) / "scram.txt").write_bytes(b"other license")
            with self.assertRaisesRegex(ValueError, "Changed upstream"):
                headers["load_input"](Path(tmp), "scram.txt", False)

    def test_unrelated_license_section_cannot_supply_host_notice(self):
        files = {"pq-MIT.txt": b"pq", "scram-MIT.txt": b"scram", "hostutil.txt": b"host"}
        inputs = {"pq1.txt": b"pq", "pq2.txt": b"pq", "scram.txt": b"scram",
                  "host.txt": b"title\nother\n-------\nhost"}
        with self.assertRaisesRegex(ValueError, "host.txt"):
            headers["check_texts"](files, inputs, None)
