import io
import json
from pathlib import Path
import runpy
import unittest
from zipfile import ZipFile


review = runpy.run_path(str(Path(__file__).resolve().parents[2] / "review-v51-notices.py"))
folder = review["ROOT"] / "1217-notices"
refresh = runpy.run_path(str(Path(__file__).resolve().parents[2] / "refresh-v51-notices.py"))
current = review["ROOT"] / "1218-notices"


class RefreshedNoticesTest(unittest.TestCase):
    def test_current_archives(self):
        refresh["verify"](current, refresh["identities"]())

    def test_nested_module_cannot_supply_parent_license_evidence(self):
        source = json.loads((current / refresh["SOURCES"]).read_bytes())
        source["files"] = [f for f in source["files"] if f["path"] != "api/client.go"]
        with ZipFile(current / refresh["BAO"]) as archive:
            with self.assertRaisesRegex(ValueError, "Missing module source evidence: ./api$"):
                refresh["verify_sources"](source, json.loads(archive.read("index.json")))

    def test_different_rollback_image(self):
        ids = refresh["identities"]()
        with self.assertRaisesRegex(ValueError, "Scanned images differ"):
            refresh["verify"](current, dict(ids, rollback=ids["db"]))

    def test_changed_go_text(self):
        files = review["checked_files"](current / refresh["BAO"])
        files[next(name for name in files if name.startswith("texts/"))] = b"changed"
        with self.assertRaisesRegex(ValueError, "Changed module text"):
            refresh["verify_bao"](files)

    def test_missing_go_module(self):
        files = review["checked_files"](current / refresh["BAO"])
        files["index.json"] = json.dumps(json.loads(files["index.json"])[1:])
        with self.assertRaisesRegex(ValueError, "OpenBao inventory mismatch"):
            refresh["verify_bao"](files)


class NoticeReviewTest(unittest.TestCase):
    def setUp(self):
        self.app = review["checked_files"](folder / review["APP"])
        self.os = review["checked_files"](folder / review["OS"])

    def test_snapshot(self):
        self.assertEqual(review["verify_app"](self.app), 170)
        self.assertEqual(review["verify_images"](self.os), {"app": 140, "db": 140})
        self.assertEqual(review["pending_modules"](), (folder / "go-review.csv").read_bytes())

    def test_changed_archive(self):
        data = io.BytesIO()
        with ZipFile(data, "w") as archive:
            archive.writestr("notice", b"changed")
            archive.writestr("SHA256SUMS", review["manifest"]({"notice": b"original"}))
        with self.assertRaisesRegex(ValueError, "manifest"):
            review["checked_files"](data)

    def test_swapped_copyright(self):
        images = json.loads(self.os["images.json"])
        packages = images["db"]["packages"]
        packages[0]["copyright"] = packages[1]["copyright"]
        self.os["images.json"] = json.dumps(images)
        with self.assertRaisesRegex(ValueError, "Invalid package"):
            review["verify_images"](self.os)

    def test_missing_web_notice(self):
        self.app["web/THIRD-PARTY-NOTICES.txt"] = b""
        with self.assertRaisesRegex(ValueError, "Missing web"):
            review["verify_app"](self.app)

    def test_maven_evidence(self):
        embedded = next(path for path in self.app if path.startswith("maven/"))
        for path in (embedded, "evidence/source-review.json", "evidence/client_java-NOTICE.txt"):
            with self.subTest(path=path):
                files = self.app.copy()
                del files[path]
                with self.assertRaisesRegex(ValueError, "Maven evidence mismatch"):
                    review["verify_app"](files)
                files[path] = b"changed"
                with self.assertRaisesRegex(ValueError, "Maven evidence mismatch"):
                    review["verify_app"](files)

    def test_removed_embedded_record(self):
        entries = json.loads(self.app["backend-notices.json"])
        entry = next(e for e in entries if e["embeddedSha256"])
        entry["embeddedSha256"] = {}
        self.app["backend-notices.json"] = json.dumps(entries)
        with self.assertRaisesRegex(ValueError, "Maven inventory differs"):
            review["verify_app"](self.app)

    def test_wrong_jar(self):
        entries = json.loads(self.app["backend-notices.json"])
        entries[0]["jarSha256"] = "0" * 64
        self.app["backend-notices.json"] = json.dumps(entries)
        with self.assertRaisesRegex(ValueError, "Backend notice"):
            review["verify_app"](self.app)
