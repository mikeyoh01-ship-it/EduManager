import csv
from io import StringIO
import json
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch


compare = runpy.run_path(str(Path(__file__).resolve().parents[2] / "docker/compare-v51-review.py"))


def finding(image, severity, advisory="CVE-test", package="lib"):
    return dict(image=image, severity=severity, advisory=advisory, package=package, fixed="")


class V51Comparison(unittest.TestCase):
    def test_component_groups_preserve_target_specific_fixes(self):
        row = dict(finding("a", "HIGH"), type="gobinary", installed="v1", target="bin/a")
        other = dict(row, target="bin/b", fixed="2, 3")
        data = compare["component_review"]([row, other, dict(other, target="bin/c")])
        rows = list(csv.DictReader(StringIO(data.decode())))
        self.assertEqual(len(rows), 2)
        self.assertEqual(rows[0]["advisoryAndScannerFix"], "CVE-test: not listed")
        self.assertEqual(rows[1]["advisoryAndScannerFix"], "CVE-test: 2, 3")
        self.assertEqual(rows[1]["targets"], "bin/b | bin/c")
        with self.assertRaisesRegex(ValueError, "Duplicate advisory"):
            compare["component_review"]([row, row])

    def test_shared_advisory_and_multiple_packages(self):
        old = [finding("db", "HIGH"), finding("web", "HIGH")]
        new = [finding("db2", "HIGH"), finding("db2", "HIGH", package="lib2")]
        rows = compare["compare"](old, new, {"db": "db2", "web": "web2"})
        self.assertEqual([r["status"] for r in rows], ["retained", "not-detected"])
        self.assertEqual(rows[0]["currentPriorityRows"], 2)
        self.assertEqual(rows[0]["currentPackages"], "lib | lib2")

    def test_severity_changes_are_distinct_from_missing_findings(self):
        for before, after, state in [
            ("HIGH", "MEDIUM", "lower"), ("HIGH", "UNKNOWN", "unclassified"),
            ("LOW", "HIGH", "raised"), ("UNKNOWN", "HIGH", "raised"),
            (None, "CRITICAL", "new"), ("CRITICAL", None, "not-detected"),
        ]:
            with self.subTest(before=before, after=after):
                rows = compare["compare"]([finding("a", before)] if before else [],
                                          [finding("b", after)] if after else [], {"a": "b"})
                self.assertEqual(rows[0]["status"], state)

    def test_reproduce_archived_comparison(self):
        root = compare["ROOT"]
        files = compare["generate"](root)
        for name, data in files.items():
            self.assertEqual(data, (root / "1228-comparison/candidate" / name).read_bytes())
        summary = json.loads(files["comparison.json"])
        components = list(csv.DictReader(StringIO(files["component-review.csv"].decode())))
        for severity, count in [("HIGH", 135), ("UNKNOWN", 6)]:
            self.assertEqual(sum(int(r["findingCount"]) for r in components
                                 if r["severity"] == severity), count)
        self.assertFalse(summary["distributionApproved"])
        self.assertEqual(len(summary["images"]), 11)
        self.assertEqual(len(summary["retainedIds"]) + len(summary["noLongerPriorityIds"]), 44)
        self.assertEqual(len(summary["retainedIds"]) + len(summary["newlyPrioritizedIds"]),
                         summary["totals"]["priorityIds"])
        self.assertEqual(len(summary["unclassified"]), summary["totals"]["severity"]["UNKNOWN"])

    def test_reject_finding_moved_to_unrelated_binary(self):
        read = compare["review"]["read_rows"]

        def changed(path):
            rows = read(path)
            if path.name == "findings.csv" and path.parent.name == "monitor":
                rows[0]["target"] = "other"
            return rows

        with patch.dict(compare["review"], read_rows=changed):
            with self.assertRaisesRegex(ValueError, "installed package"):
                compare["validate_targets"](compare["ROOT"])

    def test_reject_missing_go_package_after_refresh(self):
        root = compare["ROOT"]
        read = compare["review"]["read_rows"]
        report = json.loads((root / "1228-comparison/candidate/comparison.json").read_bytes())

        def changed(path):
            rows = read(path)
            if path.name == "packages.csv" and path.parent.name == "restic":
                rows.remove(next(row for row in rows if row["type"] == "gobinary"))
            return rows

        with patch.dict(compare["review"], read_rows=changed):
            with self.assertRaisesRegex(ValueError, "Go module inventory"):
                compare["verify_refresh"](root, report)
