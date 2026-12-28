from collections import Counter
import csv
import io
from hashlib import sha256
from tempfile import TemporaryDirectory
import json
from pathlib import Path
import runpy
import subprocess
import sys
import unittest
from zipfile import ZipFile


review = runpy.run_path(str(Path(__file__).resolve().parents[2] / "review-v51-notices.py"))
folder = review["ROOT"] / "1217-notices"
refresh = runpy.run_path(str(Path(__file__).resolve().parents[2] / "refresh-v51-notices.py"))
current = review["ROOT"] / "1218-notices"


class SupplementalNoticesTest(unittest.TestCase):
    def test_service_indexes_cover_pending_go_targets(self):
        with (folder / "go-review.csv").open(encoding="utf-8-sig", newline="") as stream:
            rows = csv.DictReader(stream)
            fields = rows.fieldnames
            expected = [row for row in rows if row["service"] != "bao"]
        actual = []
        for name in refresh["SERVICE_REVIEWS"]:
            files = review["checked_files"](review["ROOT"] / name)
            index = json.loads(files["index.json"])
            self.assertIs(index["approved"], False)
            for row in index["rows"]:
                actual.append({key: row[key] for key in fields})
                if row["service"] == "eduops-grafana":
                    self.assertTrue(row["paths"], row["module"])
                    for path in row["paths"]:
                        self.assertTrue(files[path], path)
        self.assertEqual(len(expected), 56)
        self.assertCountEqual(actual, expected)

    def test_alpine_sources_match_recipes_and_notice_paths(self):
        files = review["checked_files"](review["ROOT"] / "1221-alpine/apache-alpine-review.zip")
        index = json.loads(files["index.json"])
        self.assertIs(index["approved"], False)
        packages = index["packages"]
        self.assertEqual(Counter(row["status"] for row in packages),
                         {"source-notice-review": 56, "pending": 12, "virtual": 1})
        sources = set()
        recipes = set()
        for row in packages:
            if row["status"] == "virtual":
                continue
            recipe = files[row["recipe"]]
            recipes.add(row["recipe"])
            has_notice = False
            for path in row["sources"]:
                sources.add(path)
                origin = json.loads(files[path])
                digest = origin["sha512"]
                self.assertRegex(digest, r"^[0-9a-f]{128}$")
                self.assertIn(digest.encode(), recipe, path)
                for name in origin["files"]:
                    notice = path.removesuffix("origin.json") + name
                    self.assertTrue(files[notice], notice)
                    has_notice = True
            self.assertEqual(has_notice, row["status"] == "source-notice-review", row["package"])
        self.assertEqual((len(recipes), len(sources)), (41, 39))

    def test_december_21_archives(self):
        self.assertEqual(refresh["supplemental_issues"](review["ROOT"]), [])

    def test_reports_all_missing_and_changed_archives(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            names = list(refresh["SUPPLEMENTAL"])
            changed = root / names[0]
            changed.parent.mkdir()
            changed.write_bytes(b"changed")
            issues = refresh["supplemental_issues"](root)
            self.assertEqual(len(issues), 3)
            for name, issue in zip(names, issues):
                self.assertIn(name, issue)
            self.assertIn("SHA-256", issues[0])
            self.assertIn("unreadable", issues[1])

    def test_manifest_rejects_missing_and_modified_files(self):
        for files in ({}, {"LICENSE": b"changed"}):
            with self.subTest(files=files):
                data = io.BytesIO()
                with ZipFile(data, "w") as archive:
                    archive.writestr("SHA256SUMS", review["manifest"]({"LICENSE": b"original"}))
                    for name, content in files.items():
                        archive.writestr(name, content)
                with self.assertRaisesRegex(ValueError, "manifest"):
                    review["checked_files"](data)


class RefreshedNoticesTest(unittest.TestCase):
    def test_combined_check_reports_all_artifact_and_scan_blockers(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = root / "invalid.zip"
            bundle.write_bytes(b"invalid")
            command = [sys.executable, "-B", refresh["__file__"], current,
                       "--verify-bundle", bundle, "--check-blockers", root / "missing.txt",
                       "--jar", root / "missing.jar", "--report", root / "report.json"]
            result = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(result.returncode, 3, result.stderr)
            for message in ("Notice bundle verification failed", "Backend JAR unreadable",
                            "Web notice missing or different", "CRITICAL: 2", "OpenBao ./sdk"):
                self.assertIn(message, result.stdout)
            self.assertNotIn("skipped", result.stdout)
            report = json.loads((root / "report.json").read_bytes())
            self.assertEqual(report["status"], "blocked")
            self.assertEqual(report["checks"].pop("supplemental"), "passed")
            self.assertEqual(report["checks"], dict.fromkeys(["scan", "bundle", "jar", "modules", "web"], "blocked"))
            self.assertEqual(report["blockerCount"], 11)
            self.assertEqual(report["blockers"], [line[8:] for line in result.stdout.splitlines()
                                                  if line.startswith("BLOCKED ")])

    def test_report_status_and_no_overwrite(self):
        with TemporaryDirectory() as directory:
            for status, jar in (("passed", []), ("incomplete", None)):
                path = Path(directory) / status
                refresh["write_report"](path, {}, {"jar": jar, "web": []})
                report = json.loads(path.read_bytes())
                self.assertEqual(report["status"], status)
                self.assertFalse(report["deploymentApproved"])
                self.assertEqual(report["checks"]["jar"], "skipped" if jar is None else "passed")
                with self.assertRaises(FileExistsError):
                    refresh["write_report"](path, {}, {})

    def test_report_on_missing_archive(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / "report.json"
            result = subprocess.run([sys.executable, "-B", refresh["__file__"], root,
                                     "--check-blockers", root / "web", "--report", path],
                                    capture_output=True)
            self.assertNotEqual(result.returncode, 0)
            report = json.loads(path.read_bytes())
            self.assertEqual(report["status"], "error")
            self.assertIn("FileNotFoundError", report["error"])
            self.assertFalse(report["deploymentApproved"])

    def test_verify_bundle_rejects_write_modes(self):
        for mode in (["--collect"], ["--bundle", "new.zip"]):
            result = subprocess.run([sys.executable, "-B", refresh["__file__"], current,
                                     "--verify-bundle", "existing.zip", *mode],
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode, 2)
            self.assertIn("--verify-bundle cannot be combined", result.stderr)

    def test_bundle_requires_both_original_notices(self):
        expected = refresh["bundle_files"](current)
        self.assertEqual(set(expected), {refresh["APP"], refresh["OS"], refresh["BAO"],
                                         "openbao-2.7.4/pq-MIT.txt",
                                         "openbao-2.7.4/Snowflake-Apache-2.0.txt"})
        with TemporaryDirectory() as directory:
            path = Path(directory) / "bundle.zip"
            refresh["write_zip"](path, {**expected, "SHA256SUMS": review["manifest"](expected)})
            refresh["check_bundle"](path, expected)
            with self.assertRaises(FileExistsError):
                refresh["write_zip"](path, expected)
            for name in expected:
                for replacement in (None, b"changed"):
                    with self.subTest(name=name, replacement=replacement):
                        files = expected.copy()
                        if replacement is None:
                            del files[name]
                        else:
                            files[name] = replacement
                        data = io.BytesIO()
                        with ZipFile(data, "w") as archive:
                            for key, value in files.items():
                                archive.writestr(key, value)
                            archive.writestr("SHA256SUMS", review["manifest"](files))
                        with self.assertRaisesRegex(ValueError, "Notice bundle differs"):
                            refresh["check_bundle"](data, expected)

    def test_bundle_rejects_missing_or_changed_local_notice(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            for name in refresh["NOTICE_HASHES"]:
                with self.assertRaises(FileNotFoundError):
                    refresh["bundle_files"](current, root)
                (root / name).write_bytes(b"changed")
                with self.assertRaisesRegex(ValueError, "Changed OpenBao notice"):
                    refresh["bundle_files"](current, root)
                (root / name).write_bytes((refresh["NOTICE_DIR"] / name).read_bytes())

    def test_backend_jar_comparison(self):
        check = refresh["jar_blockers"]
        data = b"a" * (1024 * 1024)
        expected = sha256(data).hexdigest()
        with TemporaryDirectory() as directory:
            jar = Path(directory) / "app.jar"
            with self.assertRaises(FileNotFoundError):
                check(jar, expected)
            jar.write_bytes(data)
            self.assertEqual(check(jar, expected), [])
            jar.write_bytes(data + b"x")
            self.assertEqual(check(jar, expected), ["Backend JAR differs from archived notices"])

    def test_archived_blockers(self):
        issues = []
        refresh["identities"](issues)
        self.assertCountEqual(issues, [
            "eduops-db-bookworm:xml-review-1218 CRITICAL: 2",
            "eduops-db-bookworm:xml-review-1218 HIGH: 84",
            "eduops-services:security-1218 HIGH: 1",
        ])

    def test_inconsistent_findings(self):
        image = {"image": "db", "severity": {"HIGH": 1}}
        for rows in ([], [{"image": "other", "severity": "HIGH"}],
                     [{"image": "db", "severity": "invalid"}]):
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                refresh["scan_blockers"](image, rows)

    def test_notice_blockers(self):
        check = refresh["notice_blockers"]
        self.assertEqual(check(b"text", [], b"text"), [])
        self.assertTrue(check(b"text", [], b"changed"))
        self.assertTrue(check(b"", [], b""))
        self.assertEqual(check(b"text", [("./sdk", "manual")], b"text"),
                         ["OpenBao ./sdk: manual"])

    def test_current_archives(self):
        refresh["verify"](current, refresh["identities"]())

    def test_duplicate_source_path(self):
        source = json.loads((current / refresh["SOURCES"]).read_bytes())
        license_file = next(f for f in source["files"] if f["path"] == "LICENSE")
        source["files"].insert(0, dict(license_file, sha256="0" * 64))
        with ZipFile(current / refresh["BAO"]) as archive:
            with self.assertRaisesRegex(ValueError, "Duplicate OpenBao source path"):
                refresh["verify_sources"](source, json.loads(archive.read("index.json")))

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


class December28AppTest(unittest.TestCase):
    archive = review["ROOT"] / "1228-metrics"

    def test_app_cli_and_legacy_separation(self):
        result = subprocess.run([sys.executable, "-B", review["__file__"], self.archive, "--app-1228"],
                                capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("170", result.stdout)
        files = review["checked_files"](self.archive / "application-notices.zip")
        with self.assertRaisesRegex(ValueError, "Maven inventory differs"):
            review["verify_app"](files)

    def test_rehashed_archive_and_wrong_binary(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            comparison = (self.archive / "comparison.json").read_bytes()
            (root / "comparison.json").write_bytes(comparison)
            files = review["checked_files"](self.archive / "application-notices.zip")
            for name in ("README.txt", "evidence/source-review.json", "web/THIRD-PARTY-NOTICES.txt",
                         "evidence/client_java-NOTICE.txt"):
                with self.subTest(name=name):
                    changed = dict(files)
                    if name == "evidence/client_java-NOTICE.txt":
                        del changed[name]
                    else:
                        changed[name] += b"changed"
                    with ZipFile(root / "application-notices.zip", "w") as z:
                        for path, data in changed.items():
                            z.writestr(path, data)
                        z.writestr("SHA256SUMS", review["manifest"](changed))
                    with self.assertRaises(ValueError):
                        review["verify_app_1228"](root)
            with self.assertRaisesRegex(ValueError, "JAR"):
                review["verify_app_1228"](self.archive, root / "comparison.json")
            (root / "application-notices.zip").write_bytes((self.archive / "application-notices.zip").read_bytes())
            (root / "comparison.json").write_bytes(comparison.replace(b"false", b"true"))
            with self.assertRaisesRegex(ValueError, "comparison"):
                review["verify_app_1228"](root)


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

    def test_unreviewed_jre_files(self):
        for path, data in [
            ("jre/NOTICE", b"replacement notice"),
            ("jre/origin.json", b"{}"),
            ("jre/legal/extra.md", b"new terms"),
            ("jre/origin.json", None),
        ]:
            files = self.os.copy()
            if data is None:
                del files[path]
            else:
                files[path] = data
            with self.subTest(path=path, data=data), self.assertRaisesRegex(ValueError, "JRE"):
                review["verify_images"](files)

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

    def test_duplicate_maven_notice(self):
        entries = json.loads(self.app["backend-notices.json"])
        entries.insert(0, dict(entries[0], jarSha256="0" * 64))
        self.app["backend-notices.json"] = json.dumps(entries)
        with self.assertRaisesRegex(ValueError, "duplicate application inventory"):
            review["verify_app"](self.app)

    def test_wrong_jar(self):
        entries = json.loads(self.app["backend-notices.json"])
        entries[0]["jarSha256"] = "0" * 64
        self.app["backend-notices.json"] = json.dumps(entries)
        with self.assertRaisesRegex(ValueError, "Backend notice"):
            review["verify_app"](self.app)
