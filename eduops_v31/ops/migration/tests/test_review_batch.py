import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

from test_source_inventory import SCRIPT, archive, workbook
from test_source_rows import HEADER, NORMAL, make_book


class BatchTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.history = self.root / "history"
        self.history.mkdir()
        self.names = [f"PRIVATE{i}" for i in range(13)]
        self.education("9007199254740993")
        self.put("masters", {
            "organizations": [{"id": "A", "name": "PRIVATE학교"}, {"id": "B", "name": "PRIVATE기관"}],
            "instructors": [{"id": "T1", "name": "PRIVATE강사"}, {"id": "T2", "name": "교수"}],
            "courses": [{"code": "C1", "version": "1", "name": "기초"}],
        })
        plan, payments = [], []
        self.mapping = dict(organization="A", instructors=["T1"], course=["C1", "1"])
        self.after = [dict(locator=f"0:{i}:2", amount="9007199254740993", mapping=self.mapping)
                      for i in range(1, 14)]
        for i in range(1, 27):
            path = f"PRIVATE제{i}차.xlsx"
            plan.append(dict(path=path, group="A", round=i))
            payments.append((path, make_book([["기관", "강사", "원본실지급액", "실지급액"],
                                              ["PRIVATE미확정" if i == 1 else "PRIVATE학교", "교수", str(i), "999"]])))
            self.after.append(dict(locator=f"{i}:1:2", amount=str(i),
                                   mapping=dict(organization="A", instructors=["T2"], course=None)))
        self.put("manifest", dict(sheets=self.names, payments=plan))
        (self.root / "payments").write_bytes(archive(payments))
        self.event = dict(locator="1:1:2", decision="APPROVE", revision=1, mapping=self.after[13]["mapping"],
                          reviewerId="00000000-0000-4000-8000-000000000001",
                          evidenceId="00000000-0000-4000-8000-000000000002")

    def education(self, amount):
        with ZipFile(io.BytesIO(make_book([HEADER + ["매출액"], NORMAL + ["", "", amount],
                                           ["합계", "", "", "", "", "", "", "", "100"]]))) as source:
            xml = source.read("xl/worksheets/sheet1.xml")
        with ZipFile(io.BytesIO(workbook(self.names))) as base:
            data = archive([(n, xml if n.startswith("xl/worksheets/") else base.read(n)) for n in base.namelist()])
        (self.root / "education").write_bytes(data)

    def put(self, name, data):
        (self.root / name).write_text(json.dumps(data), encoding="utf8")

    def check(self, code, **action):
        args = [sys.executable, "-B", SCRIPT.with_name("review_batch.py")]
        args.extend(self.root / n for n in ("education", "payments", "manifest", "masters", "history"))
        for name, data in action.items():
            self.put(name, data)
            args.extend(["--" + name, self.root / name])
        proc = subprocess.run(args, capture_output=True)
        self.assertEqual(proc.stderr, b"")
        self.assertNotIn(b"PRIVATE", proc.stdout)
        self.assertNotIn(self.event["reviewerId"].encode(), proc.stdout)
        self.assertEqual(proc.returncode, code, proc.stdout[:500])
        return json.loads(proc.stdout)

    def approve(self):
        self.event["batch"] = self.check(1)["batch"]
        return self.check(0, record=self.event)["reviewSha256"]

    def test_reject_correct_and_reconcile(self):
        first = self.check(1)
        self.assertEqual(first["queue"], [dict(locator="1:1:2", decision="PENDING", revision=0,
                                              reasons=["ORG_UNMATCHED"])])
        self.assertEqual(first["before"]["education"], dict(count=13, amount=str(13 * 9007199254740993)))
        self.assertEqual(first["before"]["payments"], dict(count=26, amount="351"))
        self.event["batch"] = first["batch"]
        rejected = self.check(1, record=dict(self.event, decision="REJECT", mapping=None))
        self.assertEqual(rejected["queue"][0]["decision"], "REJECT")
        self.check(2, record=self.event)
        self.event["revision"] = 2
        ready = self.check(0, record=self.event)
        self.assertEqual(len(list(self.history.iterdir())), 2)
        report = self.check(0, after=dict(reviewSha256=ready["reviewSha256"], rows=self.after[::-1]))
        self.assertEqual(report["status"], "MATCHED")
        self.assertEqual(report["before"], report["after"])

    def test_offsetting_errors_and_changed_mapping(self):
        token = self.approve()
        self.after[13]["amount"], self.after[14]["amount"] = "2", "1"
        self.after[15]["mapping"]["organization"] = "B"
        result = self.check(1, after=dict(reviewSha256=token, rows=self.after))
        self.assertEqual(result["before"], result["after"])
        self.assertEqual(result["delta"]["payments"], dict(count=0, amount="0"))
        self.assertCountEqual([e["code"] for e in result["differences"]],
                              ["AMOUNT_MISMATCH", "AMOUNT_MISMATCH", "MAPPING_MISMATCH"])

    def test_missing_extra_and_duplicate(self):
        token = self.approve()
        self.after[-1]["locator"] = "27:1:2"
        result = self.check(1, after=dict(reviewSha256=token, rows=self.after))
        self.assertCountEqual([e["code"] for e in result["differences"]], ["EXTRA_ROW", "MISSING_ROW"])
        self.check(2, after=dict(reviewSha256=token, rows=self.after * 2))

    def test_stale_source_or_decision(self):
        self.approve()
        self.check(2, after=dict(reviewSha256="0" * 64, rows=self.after))
        self.education("1")
        self.assertEqual(self.check(2)["error"], "INVALID_REVIEW")

    def test_changed_revision_invalidates_snapshot_and_detects_shortfall(self):
        old = self.approve()
        approved = self.check(0, record=dict(self.event, revision=2))
        self.assertNotEqual(old, approved["reviewSha256"])
        self.check(2, after=dict(reviewSha256=old, rows=self.after))
        result = self.check(1, after=dict(reviewSha256=approved["reviewSha256"], rows=self.after[:-1]))
        self.assertEqual(result["delta"]["payments"], dict(count=-1, amount="-26"))
        self.assertEqual(result["delta"]["education"], dict(count=0, amount="0"))

    def test_invalid_evidence_and_history_gap(self):
        self.event["batch"] = self.check(1)["batch"]
        self.check(2, record=dict(self.event, evidenceId=""))
        self.check(2, record=dict(self.event, revision=2))
        self.assertFalse(list(self.history.iterdir()))

    def test_mapping_approval_does_not_clear_duplicate_payment_workbook(self):
        source = self.root / "payments"
        with ZipFile(source) as book:
            entries = [(name, book.read(name)) for name in book.namelist()]
        entries[2] = (entries[2][0], entries[1][1])
        source.write_bytes(archive(entries))
        report = self.check(1)
        self.assertEqual(report["blockers"], [dict(code="DUPLICATE_CONTENT", file=3, firstFile=2)])
        self.assertEqual(report["queue"][0]["reasons"], ["ORG_UNMATCHED"])
        approved = self.check(1, record=dict(self.event, batch=report["batch"]))
        self.assertEqual(approved["queue"][0]["decision"], "APPROVE")
        self.assertEqual(approved["blockers"], report["blockers"])
        self.assertEqual(approved["status"], "HOLD")
        self.assertNotIn("reviewSha256", approved)

    def test_invalid_master_selection_or_unrelated_change(self):
        self.event["batch"] = self.check(1)["batch"]
        for change in ({"organization": "X"}, {"instructors": ["T1"]}, {"course": ["C1", "2"]}):
            self.check(2, record=dict(self.event, mapping=dict(self.event["mapping"], **change)))
        self.assertFalse(list(self.history.iterdir()))

    def test_fraction_and_blank_cannot_be_approved(self):
        for amount, reason in [("0.000000000000000001", "FRACTIONAL_AMOUNT"),
                               ("", "AMOUNT_MISSING_OR_INVALID"), ("#formula", "UNVERIFIED_CELL")]:
            self.education(amount)
            report = self.check(1)
            self.assertIn(reason, report["queue"][0]["reasons"])
            self.assertEqual(report["queue"][0]["decision"], "BLOCKED")
            self.check(2, record=dict(self.event, batch=report["batch"], locator="0:1:2", mapping=self.mapping))
