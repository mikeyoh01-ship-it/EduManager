from collections import Counter
import json
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory
import unittest


review = runpy.run_path(str(Path(__file__).resolve().parents[2] / "openbao-attributions.py"))
archive = review["source"]["ROOT"] / "1228-bao/attributions.zip"


class OpenBaoAttributions(unittest.TestCase):
    def test_archive_scope_and_status(self):
        files = review["verify"](archive)
        index = json.loads(files["index.json"])
        self.assertFalse(index["distributionApproved"])
        self.assertTrue(index["securityBlocked"])
        self.assertEqual(set(index["goFiles"]), {".", *index["localModules"]})
        self.assertEqual(sum(index["goFiles"].values()), 1534)
        rows = index["withoutMplHeader"]
        self.assertEqual(Counter(r["module"] for r in rows), {".": 88, "./api": 3, "./sdk": 23})
        self.assertEqual(sum(r["binaryPathFound"] for r in rows), 51)
        for name in index["noticeOrigins"]:
            self.assertTrue(files[name].strip())

    def test_rehashed_missing_or_changed_notice(self):
        with TemporaryDirectory() as folder:
            for name in ("scram-MIT.txt", "pending/reedsolomon-MIT.txt", "GoGo.txt"):
                files = review["verify"](archive)
                if name == "GoGo.txt":
                    files[name] += b"changed"
                else:
                    del files[name]
                path = Path(folder) / (Path(name).stem + ".zip")
                files["SHA256SUMS"] = review["review"]["manifest"](files)
                review["refresh"]["write_zip"](path, files)
                with self.assertRaisesRegex(ValueError, "snapshot mismatch"):
                    review["verify"](path)

    def test_line_notice_stops_before_code(self):
        self.assertEqual(review["line_notice"](b"// A\n//\n// B\n\npackage x"), b"A\n\nB\n")
        with self.assertRaises(ValueError):
            review["line_notice"](b"package x")
