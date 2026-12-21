import json
import os
from pathlib import Path
import runpy
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest


script = Path(__file__).resolve().parents[1] / "v51-summary.py"
render = runpy.run_path(str(script))["render"]
write_report = runpy.run_path(str(script.parents[1] / "refresh-v51-notices.py"))["write_report"]


class SummaryTest(unittest.TestCase):
    def test_only_complete_pass_succeeds(self):
        for expected, jar, error in (("통과", [], None), ("생략", None, None),
                                     ("차단", ["private-path"], None), ("검사 오류", None, "private-path")):
            with self.subTest(expected=expected), TemporaryDirectory() as directory:
                path = Path(directory) / "report.json"
                checks = {} if error else dict(scan=[], modules=[], web=[], bundle=[], supplemental=[], jar=jar)
                write_report(path, {}, checks, error)
                report = json.loads(path.read_bytes())
                summary, passed = render(report)
                self.assertEqual(passed, expected == "통과")
                self.assertIn(expected, summary)
                self.assertNotIn("private-path", summary)
                if not passed:
                    with self.assertRaises(ValueError):
                        render(dict(report, status="passed"))
                elif checks:
                    del report["checks"]["jar"]
                    with self.assertRaises(ValueError):
                        render(report)

    def test_missing_or_invalid_report_writes_failure_summary(self):
        with TemporaryDirectory() as directory:
            report = Path(directory) / "report.json"
            summary = Path(directory) / "summary.md"
            for data in (None, "{", "{}"):
                if data is not None:
                    report.write_text(data, encoding="utf-8")
                result = subprocess.run([sys.executable, "-B", script, report],
                                        env=dict(os.environ, GITHUB_STEP_SUMMARY=str(summary)))
                self.assertEqual(result.returncode, 1)
            self.assertEqual(summary.read_text(encoding="utf-8").count("V51 검증 실패"), 3)
