import io
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile


SCRIPT = Path(__file__).resolve().parents[1] / "check_source_inventory.py"
MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"


def archive(entries):
    data = io.BytesIO()
    with ZipFile(data, "w") as z:
        for name, value in entries:
            z.writestr(name, value)
    return data.getvalue()


def workbook(names, value=1, broken=False):
    sheets, links, parts = [], [], []
    media = "application/vnd.openxmlformats-officedocument.spreadsheetml."
    types = [f'<Override PartName="/xl/workbook.xml" ContentType="{media}sheet.main+xml"/>']
    for i, name in enumerate(names, 1):
        types.append(f'<Override PartName="/xl/worksheets/sheet{i}.xml" ContentType="{media}worksheet+xml"/>')
        sheets.append(f'<sheet name="{name}" sheetId="{i}" r:id="r{i}"/>')
        links.append(f'<Relationship Id="r{i}" Type="{REL}/worksheet" Target="worksheets/sheet{i}.xml"/>')
        if not broken or i != 1:
            parts.append((f"xl/worksheets/sheet{i}.xml", f'<worksheet xmlns="{MAIN}"><sheetData>'
                          f'<row r="1"><c r="A1"><v>{value+i}</v></c></row></sheetData></worksheet>'))
    return archive([
        ("[Content_Types].xml", '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
         '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
         + "".join(types) + "</Types>"),
        ("_rels/.rels", '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
         f'<Relationship Id="r1" Type="{REL}/officeDocument" Target="xl/workbook.xml"/></Relationships>'),
        ("xl/workbook.xml", f'<workbook xmlns="{MAIN}" xmlns:r="{REL}"><sheets>{"".join(sheets)}</sheets></workbook>'),
        ("xl/_rels/workbook.xml.rels", '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
         + "".join(links) + "</Relationships>"), *parts])


class InventoryTest(unittest.TestCase):
    def setUp(self):
        self.names = [f"PRIVATE교육{i}" for i in range(13)]
        self.rows = [{"path": f"PRIVATE/{g}/제{i:02}차.xlsx", "group": g, "round": i}
                     for g in ("동계", "하계") for i in range(1, 14)]
        self.entries = [(r["path"], workbook(["PRIVATE지급"], i)) for i, r in enumerate(self.rows)]
        self.plan = {"sheets": self.names.copy(), "payments": self.rows}

    def check(self, status, *expected, plan=True):
        with tempfile.TemporaryDirectory() as tmp:
            paths = [Path(tmp, "PRIVATE" + x) for x in ("edu.xlsx", "pay.zip", "plan.json")]
            data = [workbook(self.names), archive(self.entries), json.dumps(self.plan).encode()]
            for path, content in zip(paths, data):
                path.write_bytes(content)
            args = [sys.executable, "-B", SCRIPT, *paths[:2]]
            result = subprocess.run(args + (["--manifest", paths[2]] if plan else []), capture_output=True)
            self.assertEqual(result.returncode, status, result.stdout)
            self.assertNotIn(b"PRIVATE", result.stdout + result.stderr)
            self.assertEqual(result.stderr, b"")
            self.assertEqual([p.read_bytes() for p in paths], data)
            report = json.loads(result.stdout)
            self.assertTrue(set(expected) <= {i["code"] for i in report["issues"]}, report)
            return report

    def test_matches_two_independent_groups_and_reordered_zip(self):
        self.entries.reverse()
        result = self.check(0)
        self.assertEqual((result["sheetCount"], result["paymentCount"]), (13, 26))
        self.assertEqual(len(result["sha256"]["payments"]), 64)
        self.assertEqual(result["paymentFiles"], [
            dict(file=i, expectedFile=27-i, sha256=sha256(blob).hexdigest(), sheetCount=1)
            for i, (_, blob) in enumerate(self.entries, 1)])

    def test_counts_alone_never_clear_review(self):
        self.check(1, "MANIFEST_REQUIRED", plan=False)

    def test_same_counts_hide_missing_sheet_file_and_round(self):
        self.names[1] = self.names[0]
        self.entries[1] = ("PRIVATE/동계/제01차 복사.xlsx", self.entries[0][1])
        self.check(1, "DUPLICATE_SHEET", "MISSING_SHEET", "DUPLICATE_CONTENT",
                   "UNEXPECTED_FILE", "MISSING_FILE", "MISSING_ROUND")

    def test_short_input_and_moved_sheet(self):
        self.names.pop()
        self.names.reverse()
        self.entries.pop()
        self.check(1, "SHEET_COUNT", "PAYMENT_COUNT", "SHEET_POSITION", "MISSING_ROUND")

    def test_duplicate_manifest_round(self):
        self.rows[2]["round"] = 1
        self.check(1, "DUPLICATE_MANIFEST_ROUND", "ROUND_MISMATCH")

    def test_wrong_round_and_duplicate_round(self):
        path = "PRIVATE/동계/추가 제1차.xlsx"
        self.rows[2]["path"] = path
        self.entries[2] = (path, self.entries[2][1])
        self.check(1, "DUPLICATE_ROUND", "ROUND_MISMATCH", "MISSING_ROUND")
        self.check(1, "POSSIBLE_ROUND_GAP", "DUPLICATE_ROUND", plan=False)

    def test_opaque_file_name_requires_manifest(self):
        path = "PRIVATE/지급.xlsx"
        self.rows[1]["path"] = path
        self.entries[1] = (path, self.entries[1][1])
        self.check(1, "ROUND_UNKNOWN", plan=False)
        self.check(0)

    def test_invalid_or_incomplete_manifest(self):
        self.rows.pop()
        self.check(2, "INVALID_MANIFEST")

    def test_unsafe_path_and_broken_workbook_fail_closed(self):
        self.entries[0] = ("../PRIVATE.xlsx", self.entries[0][1])
        self.check(2, "INVALID_PAYMENTS")
        self.entries[0] = (self.rows[0]["path"], workbook(["PRIVATE"], broken=True))
        self.check(2, "INVALID_PAYMENTS")

    def test_extra_file_and_duplicate_path(self):
        self.entries.append(("PRIVATE/extra.txt", b"PRIVATE"))
        self.entries[1] = (self.entries[0][0].upper(), self.entries[1][1])
        self.check(1, "UNEXPECTED_MEMBER", "DUPLICATE_FILE", "DUPLICATE_ROUND")

    def test_repacked_copy_at_different_path(self):
        with ZipFile(io.BytesIO(self.entries[0][1])) as book:
            copy = archive([(n, book.read(n)) for n in reversed(book.namelist())])
        self.entries[2] = (self.entries[2][0], copy)
        self.check(1, "DUPLICATE_CONTENT")

    def test_rejects_invalid_sheet_xml_without_disclosing_data(self):
        with ZipFile(io.BytesIO(self.entries[0][1])) as book:
            invalid = archive([(n, b'<worksheet>PRIVATE' if n.endswith('sheet1.xml') else book.read(n))
                               for n in book.namelist()])
        self.entries[0] = (self.entries[0][0], invalid)
        self.check(2, "INVALID_PAYMENTS")
