import csv
import contextlib
import hashlib
import io
import json
import os
import runpy
import shutil
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


SCRIPT = Path(__file__).resolve().parents[1] / "check-security.py"


class LocalScannerLimits(unittest.TestCase):
    def setUp(self):
        self.main = runpy.run_path(str(SCRIPT.parent.parent / "docker" / "scan-images.py"))["main"]

    def test_unavailable_daemon_does_not_create_a_report(self):
        for error in (subprocess.TimeoutExpired("docker", 15), subprocess.CalledProcessError(1, "docker")):
            with self.subTest(error=error), tempfile.TemporaryDirectory() as directory:
                out = Path(directory) / "raw"
                args = ["scan-images.py", "--low-memory", str(out), "fixture"]
                with patch.object(sys, "argv", args), patch.object(subprocess, "check_output", side_effect=error) as run:
                    with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as result:
                        self.main()
                self.assertEqual(result.exception.code, 2)
                run.assert_called_once()
                self.assertEqual(run.call_args.kwargs["timeout"], 15)
                self.assertFalse(out.exists())

    def test_limits_are_optional_and_high_severity_still_blocks(self):
        for limited in (True, False):
            with self.subTest(limited=limited), tempfile.TemporaryDirectory() as directory:
                out = Path(directory) / "raw"
                args = ["scan-images.py", "--refresh-db", "--require-bao", str(out), "fixture"]
                if limited:
                    args.insert(1, "--low-memory")
                with patch.object(sys, "argv", args), patch.object(subprocess, "check_output", return_value="version") as run:
                    with patch.dict(self.main.__globals__, inspect_image=lambda *a: self.high_result(a, limited)):
                        with contextlib.redirect_stdout(io.StringIO()), self.assertRaises(SystemExit) as result:
                            self.main()
                self.assertEqual(result.exception.code, 1)
                refresh, = [call.args[0] for call in run.call_args_list if "--download-db-only" in call.args[0]]
                for option in ("--cpus=1", "--memory=1g", "--memory-swap=1g", "GOMAXPROCS=1", "GOMEMLIMIT=768MiB"):
                    self.assertEqual(option in refresh, limited)

    def high_result(self, args, limited):
        self.assertEqual(args[3:], (True, True, limited))
        return {"severity": {"HIGH": 1}}


class ImageAnnotations(unittest.TestCase):
    def test_only_bounded_public_advisories_reach_commands(self):
        annotate = runpy.run_path(str(SCRIPT))["image_annotation"]
        rows = [dict(advisory=f"CVE-2026-{i}", severity="HIGH", fixed="") for i in range(1000, 1012)]
        rows.extend([dict(rows[0], severity="CRITICAL", fixed="private"),
                     dict(rows[0], advisory="private%0A\n::error::hidden"),
                     dict(rows[0], severity="MEDIUM", advisory="CVE-2026-0001")])
        text = annotate(rows)
        self.assertIn("1 critical, 13 high, 13 unique blocking advisories, 1 of 14", text)
        self.assertEqual(text.count("CVE-"), 10)
        self.assertIn("3 more in findings.csv", text)
        self.assertNotRegex(text, r"private|%|\n|::|0001")
        self.assertEqual(annotate(rows[-1:]), "")

    def test_cli_publishes_details_only_for_confirmed_blockers(self):
        folder = SCRIPT.parents[3] / "output/security-v51/1228-bao/report"
        tag = json.loads((folder / "summary.json").read_bytes())[0]["images"][0]["image"]
        for status, expected in [("1", 1), ("0", 2)]:
            result = subprocess.run([sys.executable, "-B", SCRIPT, "image", folder, tag, status],
                                    capture_output=True, text=True, env={**os.environ, "GITHUB_STEP_SUMMARY": ""})
            self.assertEqual(result.returncode, expected)
            errors = [line for line in result.stdout.splitlines() if line.startswith("::error::")]
            if expected == 1:
                self.assertEqual(len(errors), 1)
                self.assertIn("CVE-2026-116587", errors[0])
                self.assertIn("0 of 1 rows with a listed fix", errors[0])
            else:
                self.assertFalse(errors)


class BaoInventory(unittest.TestCase):
    def test_binary_only_report_rejected_even_when_counts_match(self):
        check = runpy.run_path(str(SCRIPT))["check_image"]
        source = SCRIPT.parents[3] / "output/security-v51/1222-openbao"
        report = json.loads((source / "summary.json").read_bytes())
        image = report[0]["images"][0]
        image["targets"] = [t for t in image["targets"] if t["type"] == "gobinary"]
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            shutil.copyfile(source / "findings.csv", folder / "findings.csv")
            with (source / "packages.csv").open(encoding="utf-8-sig", newline="") as stream:
                rows = [row for row in csv.DictReader(stream) if row["type"] == "gobinary"]
            with (folder / "packages.csv").open("w", encoding="utf8", newline="") as stream:
                writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
                writer.writeheader()
                writer.writerows(rows)
            image["packages"] = len(rows)
            (folder / "summary.json").write_text(json.dumps(report), encoding="utf8")
            with self.assertRaisesRegex(ValueError, "OpenBao OS inventory"):
                check(folder, image["id"])

    def test_bao_rejects_misattributed_findings_even_when_counts_match(self):
        check = runpy.run_path(str(SCRIPT))["check_image"]
        source = SCRIPT.parents[3] / "output/security-v51/1222-openbao"
        tag = json.loads((source / "summary.json").read_bytes())[0]["images"][0]["image"]
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            for name in ("summary.json", "packages.csv"):
                shutil.copyfile(source / name, folder / name)
            with (source / "findings.csv").open(encoding="utf-8-sig", newline="") as stream:
                rows = list(csv.DictReader(stream))
            for severity, change in [
                ("HIGH", {"target": "usr/bin/helper"}),
                ("MEDIUM", {"installed": "v0.0.0"}),
            ]:
                with self.subTest(change=change):
                    with (folder / "findings.csv").open("w", encoding="utf8", newline="") as stream:
                        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
                        writer.writeheader()
                        writer.writerows(dict(row, **change) if row["severity"] == severity else row
                                         for row in rows)
                    with self.assertRaisesRegex(ValueError, "OpenBao finding"):
                        check(folder, tag)

    def test_pinned_image_checks_binary_inventory_without_ci_tag(self):
        check = runpy.run_path(str(SCRIPT))["check_image"]
        source = SCRIPT.parents[3] / "output/security-v51/1222-openbao"
        report = json.loads((source / "summary.json").read_bytes())
        image = report[0]["images"][0]
        output = io.StringIO()
        with patch.dict(os.environ, GITHUB_STEP_SUMMARY=""), contextlib.redirect_stdout(output):
            self.assertTrue(check(source, image["id"]))
        self.assertIn("go-jose/v3 (v3.0.5): blocking rows 1", output.getvalue())
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            for name in ("packages.csv", "findings.csv"):
                shutil.copyfile(source / name, folder / name)
            target = next(t for t in image["targets"] if t["type"] == "gobinary")
            target["packages"] -= 1
            (folder / "summary.json").write_text(json.dumps(report), encoding="utf8")
            with self.assertRaisesRegex(ValueError, "OpenBao target counts"):
                check(folder, image["id"])

    def test_bao_summary(self):
        summarize = runpy.run_path(str(SCRIPT))["summarize_bao"]
        runtime = dict(type="gobinary", target="/usr/bin/bao", package="stdlib", version="v1.27.4")
        module = dict(runtime, package="golang.org/x/net", version="v0.62.0")
        finding = dict(module, installed="v0.62.0", severity="HIGH", fixed="0.64.0")
        output = io.StringIO()
        with patch.dict(os.environ, GITHUB_STEP_SUMMARY=""), contextlib.redirect_stdout(output):
            summarize([runtime, module], [finding, dict(finding, target="usr/bin/helper")])
        self.assertIn("x/net (v0.62.0): blocking rows 1, with a listed fix 1", output.getvalue())
        with self.assertRaises(ValueError):
            summarize([runtime, module], [dict(finding, target="")])
        self.assertIn("go-jose/v3 (not listed)", output.getvalue())
        for inventory in ([module], [runtime], [runtime, dict(module, version="v0.64.0")]):
            with self.assertRaises(ValueError):
                summarize(inventory, [finding])

    def test_binary_inventory(self):
        check = runpy.run_path(str(SCRIPT.parent.parent / "docker" / "scan-images.py"))["require_bao_inventory"]
        valid = dict(Type="gobinary", Target="usr/bin/bao", Packages=[{"Name": "stdlib"}])
        system = dict(Class="os-pkgs", Type="alpine", Packages=[{"Name": "musl"}])
        check([system, valid], "alpine")
        check([system, dict(valid, Target="/usr/bin/bao")], "alpine")
        for missing in ([], [dict(system, Packages=[])], [dict(system, Type="debian")]):
            with self.assertRaisesRegex(ValueError, "OpenBao OS inventory"):
                check([valid, *missing], "alpine")
        for invalid in (dict(valid, Target="usr/bin/helper"), dict(valid, Packages=[]),
                        dict(valid, Type="alpine")):
            with self.assertRaises(ValueError):
                check([system, invalid], "alpine")


class SecurityChecks(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)

    def write(self, name, content):
        (self.folder / name).write_text(json.dumps(content), encoding="utf8")

    def verify(self, kind, status, expected):
        args = ["example:ci"] if kind == "image" else []
        result = subprocess.run([sys.executable, str(SCRIPT), kind, str(self.folder), *args, str(status)],
                                env={**os.environ, "GITHUB_STEP_SUMMARY": str(self.folder / "steps")},
                                capture_output=True, text=True)
        self.assertEqual(result.returncode, expected, result.stdout + result.stderr)

    def npm(self, level):
        counts = dict.fromkeys(("info", "low", "moderate", "high", "critical"), 0)
        counts.update({level: 1, "total": 1})
        self.write("npm-audit.json", {"auditReportVersion": 2,
                   "metadata": {"dependencies": {"total": 4}, "vulnerabilities": counts},
                   "vulnerabilities": {"example": {"severity": level}}})

    def test_npm_threshold(self):
        self.npm("moderate")
        self.verify("npm", 0, 0)
        self.npm("high")
        self.verify("npm", 1, 1)

    def test_npm_errors_are_not_findings(self):
        self.write("npm-audit.json", {"error": {"code": "unavailable"}})
        self.verify("npm", 1, 2)
        self.npm("critical")
        self.verify("npm", 0, 2)

    def test_inventory_and_osv_coverage(self):
        library = {"purl": "pkg:maven/example/lib@1", "group": "example", "name": "lib", "version": "1",
                   "hashes": [{"content": "abc"}], "licenses": ["MIT"]}
        self.write("application.cdx.json", {"components": [library, {"purl": "pkg:npm/web@1", "licenses": ["MIT"]}]})
        notice = {"purl": library["purl"], "jarSha256": "abc", "embeddedSha256": {"LICENSE": "a"*64}}
        self.write("backend-notices.json", [notice])
        self.write("osv.json", {"checked": 1, "findings": {}})
        self.verify("maven", 0, 0)
        self.write("backend-notices.json", [dict(notice, embeddedSha256={}, declared=["MIT"])])
        self.verify("maven", 0, 2)
        self.write("backend-notices.json", [notice])
        self.write("osv.json", {"checked": 1, "findings": {"example:lib@1": [{"id": "example"}]}})
        self.verify("maven", 1, 1)
        self.write("osv.json", {"checked": 0, "findings": {}})
        self.verify("maven", 0, 2)
        self.write("osv.json", {"checked": 1, "findings": {"unexpected": [{"id": "example"}]}})
        self.verify("maven", 1, 2)
        self.write("osv.json", {"checked": 1, "findings": {}})
        self.write("backend-notices.json", [{"purl": library["purl"], "jarSha256": "different"}])
        self.verify("maven", 0, 2)

    def test_source_review_matches_packaged_evidence(self):
        checks = runpy.run_path(str(SCRIPT))
        review = checks["REVIEW"]
        notices = json.loads((review / "backend-notices.json").read_bytes())
        for file in review.glob("*.txt"):
            shutil.copyfile(file, self.folder / file.name)
        record = json.loads((review / "source-review.json").read_bytes())
        self.write("source-review.json", record)
        verify = checks["check_sources"]
        verify(notices, self.folder)
        missing = next(n for n in notices if not n["embeddedSha256"])
        for change in ({"declared": ["unexpected"]}, {"jarSha256": "0"*64},
                       {"embeddedSha256": {"LICENSE": ""}}):
            with self.assertRaises(ValueError):
                verify([dict(missing, **change)], self.folder)
        for key in ("sources", "sourceSha256"):
            entry = record["components"][0]
            original = entry[key]
            entry[key] = "invalid"
            self.write("source-review.json", record)
            with self.assertRaises(ValueError):
                verify(notices, self.folder)
            entry[key] = original
        self.write("source-review.json", record)
        (self.folder / "protobuf-LICENSE.txt").write_bytes(b"changed")
        with self.assertRaises(ValueError):
            verify(notices, self.folder)

    def image(self, severity, complete=True):
        item = {"image": "example:ci", "packages": 1, "severity": {severity: 1} if severity else {}, "withFix": {}}
        self.write("summary.json", [{"complete": complete, "images": [item]}])
        for name in ("packages.csv", "findings.csv"):
            with (self.folder / name).open("w", newline="", encoding="utf-8-sig") as stream:
                writer = csv.writer(stream)
                if name == "packages.csv":
                    writer.writerow(["image", "package", "version", "arch", "licenses"])
                    writer.writerow(["example:ci", "lib", "1", "", "MIT"])
                else:
                    writer.writerow(["image", "severity", "advisory", "package", "installed", "fixed"])
                    if severity:
                        writer.writerow(["example:ci", severity, "example-id", "lib", "1", ""])

    def test_clamav_os_inventory(self):
        self.check_clamav_inventory()

    def test_clamav_candidate_inventory(self):
        self.check_clamav_inventory("eduops-clamav:ci-test")

    def check_clamav_inventory(self, candidate=None):
        check = runpy.run_path(str(SCRIPT))["check_image"]
        source = SCRIPT.parents[3] / "output/security-v51/1216-local/clamav"
        report = json.loads((source / "summary.json").read_bytes())
        image = report[0]["images"][0]
        tag = candidate or image["image"] + "@" + image["id"]
        original = image["image"]
        image["image"] = tag
        self.write("summary.json", report)
        for name in ("packages.csv", "findings.csv"):
            data = (source / name).read_text(encoding="utf-8-sig")
            (self.folder / name).write_text(data.replace(original, tag), encoding="utf8")
        self.assertFalse(check(self.folder, tag))
        for name, field, value in [
            ("findings.csv", "installed", "0-r0"),
            ("findings.csv", "package", "missing-package"),
            ("findings.csv", "target", "other"),
            ("findings.csv", "type", "debian"),
            ("packages.csv", "target", ""),
            ("packages.csv", "version", ""),
        ]:
            path = self.folder / name
            before = path.read_bytes()
            with self.subTest(name=name, field=field):
                with path.open(encoding="utf8", newline="") as stream:
                    rows = list(csv.DictReader(stream))
                rows[0][field] = value
                with path.open("w", encoding="utf8", newline="") as stream:
                    writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
                    writer.writeheader()
                    writer.writerows(rows)
                with self.assertRaisesRegex(ValueError, "ClamAV"):
                    check(self.folder, tag)
            path.write_bytes(before)

    def test_dependency_reports_have_stable_bytes(self):
        write = runpy.run_path(str(SCRIPT.parents[1] / "review-dependencies.py"))["write_report"]
        path = self.folder / "report.json"
        data = {"z": 1, "a": 2}
        write(path, data)
        self.assertEqual(path.read_bytes(), b'{\n  "z": 1,\n  "a": 2\n}')
        write(path, data, sort_keys=True)
        self.assertEqual(path.read_bytes(), b'{\n  "a": 2,\n  "z": 1\n}')

    def test_debian_package_version(self):
        export = SCRIPT.parents[1] / "docker" / "export-image-review.py"
        version = runpy.run_path(str(export))["package_version"]
        package = dict(Epoch=1, Version="4.17.4", Release="2ubuntu3.2")
        self.assertEqual(version(package, "ubuntu"), "1:4.17.4-2ubuntu3.2")
        self.assertEqual(version(dict(package, Epoch=0), "debian"), "4.17.4-2ubuntu3.2")
        self.assertEqual(version({"Version": "17.12"}, "debian"), "17.12")

    def test_postgres_release_and_server_version(self):
        check = runpy.run_path(str(SCRIPT))["check_image"]
        for tag, family, release, other in [
            ("eduops-db-bookworm:ci-test", "debian", "12.15", "13.0"),
            ("eduops-db-noble:ci-test", "ubuntu", "24.04", "26.04"),
            ("eduops-db-resolute-review:ci-test", "ubuntu", "26.04", "24.04"),
            ("eduops-db:resolute-review-1221", "ubuntu", "26.04", "24.04"),
        ]:
            (self.folder / "findings.csv").write_text(
                "image,severity,advisory,package,installed,fixed,type,target\n", encoding="utf8")
            valid = (release, "17.12-1")
            for os_name, version in [valid, (other, "17.12"), (release, "16.12"), (release, "170.1")]:
                self.write("summary.json", [{"complete": True, "images": [
                    dict(image=tag, packages=1, severity={}, withFix={},
                         os={"Family": family, "Name": os_name})]}])
                (self.folder / "packages.csv").write_text(
                    "image,package,version,arch,licenses,type,target\n"
                    f"{tag},postgresql-17,{version},amd64,,{family},root\n", encoding="utf8")
                with self.subTest(tag=tag, os=os_name, version=version):
                    if (os_name, version) == valid:
                        self.assertFalse(check(self.folder, tag))
                    else:
                        with self.assertRaisesRegex(ValueError, "PostgreSQL"):
                            check(self.folder, tag)

    def test_backend_export_preserves_ubuntu_patch_release(self):
        export = SCRIPT.parents[1] / "docker" / "export-image-review.py"
        report = self.folder / "report"
        package = dict(Name="libexpat1", Version="2.7.4", Release="1ubuntu0.6")
        self.write("raw.json", {"Results": [dict(Type="ubuntu", Target="root", Packages=[package])]})
        image = dict(image="eduops-backend:review", report="raw.json",
                     sha256=hashlib.sha256((self.folder / "raw.json").read_bytes()).hexdigest())
        self.write("summary.json", {"complete": True, "images": [image]})
        subprocess.run([sys.executable, str(export), str(report), str(self.folder)],
                       check=True, capture_output=True)
        self.assertIn(",libexpat1,2.7.4-1ubuntu0.6,", (report / "packages.csv").read_text(encoding="utf-8-sig"))

    def test_pinned_postgres_export_and_check_cli(self):
        export = SCRIPT.parents[1] / "docker" / "export-image-review.py"
        report = self.folder / "report"
        tag = "sha256:" + "a" * 64
        server = dict(Name="postgresql-17", Version="17.12", Release="1")
        library = dict(Name="example-lib", Epoch=1, Version="2.3", Release="4ubuntu1")
        for severity, packages, status, expected in [
            ("MEDIUM", [server, library], 0, 0),
            ("HIGH", [server, library], 1, 1),
            (None, [library], 0, 2),
        ]:
            with self.subTest(severity=severity, expected=expected):
                findings = [dict(Severity=severity, VulnerabilityID="TEST-001",
                                 PkgName=library["Name"], InstalledVersion="1:2.3-4ubuntu1")] if severity else []
                target = dict(Type="ubuntu", Target="root", Packages=packages, Vulnerabilities=findings)
                self.write("raw.json", {"Results": [target]})
                image = dict(image=tag, id=tag, packages=len(packages), report="raw.json",
                             sha256=hashlib.sha256((self.folder / "raw.json").read_bytes()).hexdigest(),
                             os={"Family": "ubuntu", "Name": "26.04"},
                             severity={severity: 1} if severity else {}, withFix={})
                self.write("summary.json", {"complete": True, "images": [image]})
                subprocess.run([sys.executable, str(export), "--targets", str(report), str(self.folder)],
                               check=True, capture_output=True)
                result = subprocess.run(
                    [sys.executable, str(SCRIPT), "image", str(report), tag, "db-resolute-review", str(status)],
                    env={**os.environ, "GITHUB_STEP_SUMMARY": ""}, capture_output=True, text=True)
                self.assertEqual(result.returncode, expected, result.stdout + result.stderr)

    def test_pinned_postgres_requires_matching_candidate_and_image_id(self):
        main = runpy.run_path(str(SCRIPT))["main"]
        tag = "sha256:" + "a" * 64
        image = dict(image=tag, id=tag, packages=1, severity={}, withFix={},
                     os={"Family": "ubuntu", "Name": "26.04"})
        (self.folder / "packages.csv").write_text(
            "image,package,version,arch,licenses,type,target\n"
            f"{tag},postgresql-17,17.12-1,amd64,,ubuntu,root\n", encoding="utf8")
        (self.folder / "findings.csv").write_text(
            "image,severity,advisory,package,installed,fixed,type,target\n", encoding="utf8")
        self.write("summary.json", [{"complete": True, "images": [image]}])
        args = ["image", str(self.folder), tag]
        for candidate in ([], ["db-noble"], ["unknown"]):
            with self.subTest(candidate=candidate), self.assertRaises(ValueError):
                main([*args, *candidate, "0"])
        valid = [*args, "db-resolute-review", "0"]
        self.assertEqual(main(valid), 0)
        image["id"] = "sha256:" + "b" * 64
        self.write("summary.json", [{"complete": True, "images": [image]}])
        with self.assertRaises(ValueError):
            main(valid)

    def test_postgres_inventory(self):
        check = runpy.run_path(str(SCRIPT))["check_image"]
        tag = "eduops-db-bookworm:ci-test"
        self.write("summary.json", [{"complete": True, "images": [
            dict(image=tag, packages=1, severity={"MEDIUM": 1}, withFix={},
                 os={"Family": "debian", "Name": "12.15"})]}])
        (self.folder / "packages.csv").write_text(
            "image,package,version,arch,licenses,type,target\n"
            f"{tag},postgresql-17,17.12-1,amd64,,debian,root\n", encoding="utf8")
        for package, version, target in [
            ("postgresql-17", "17.12-1", "root"),
            ("postgresql-17", "17.12-2", "root"),
            ("postgresql-17", "17.12-1", "other"),
            ("postgresql-16", "17.12-1", "root"),
        ]:
            (self.folder / "findings.csv").write_text(
                "image,severity,advisory,package,installed,fixed,type,target\n"
                f"{tag},MEDIUM,id,{package},{version},,debian,{target}\n", encoding="utf8")
            if (package, version, target) == ("postgresql-17", "17.12-1", "root"):
                self.assertFalse(check(self.folder, tag))
            else:
                with self.subTest(package=package, version=version, target=target):
                    with self.assertRaisesRegex(ValueError, "PostgreSQL"):
                        check(self.folder, tag)

    def test_fix_coverage_is_consistent_and_does_not_unblock(self):
        self.image("HIGH")
        path = self.folder / "summary.json"
        data = json.loads(path.read_bytes())
        data[0]["images"][0]["withFix"] = {"HIGH": 1}
        self.write("summary.json", data)
        self.verify("image", 1, 2)
        with (self.folder / "findings.csv").open("a", newline="", encoding="utf8") as stream:
            csv.writer(stream).writerow(["example:ci", "HIGH", "example-id", "lib", "1", "2"])
        data[0]["images"][0]["severity"] = {"HIGH": 2}
        self.write("summary.json", data)
        self.verify("image", 1, 1)
        self.assertIn("1 unique blocking advisories, 1 of 2 rows with a listed fix",
                      (self.folder / "steps").read_text(encoding="utf8"))

    def test_clean_image_requires_intact_csv(self):
        self.image(None)
        self.verify("image", 0, 0)
        for content in ("", "image,package\n", "image,severity,severity\n"):
            with self.subTest(content=content):
                (self.folder / "findings.csv").write_text(content, encoding="utf8")
                self.verify("image", 0, 2)

    def test_truncated_inventory(self):
        self.image(None)
        (self.folder / "packages.csv").write_text("image,package,version\nexample:ci\n", encoding="utf8")
        self.verify("image", 0, 2)

    def test_image_severity(self):
        for level in ("MEDIUM", "LOW", "UNKNOWN"):
            self.image(level)
            self.verify("image", 0, 0)
        for level in ("HIGH", "CRITICAL"):
            self.image(level)
            self.verify("image", 1, 1)

    def test_incomplete_and_inconsistent_reports(self):
        self.verify("image", 1, 2)
        self.image("LOW", complete=False)
        self.verify("image", 0, 2)
        self.image("HIGH")
        (self.folder / "findings.csv").write_text("image,severity\n", encoding="utf8")
        self.verify("image", 1, 2)
