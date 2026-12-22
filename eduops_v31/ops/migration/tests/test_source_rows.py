import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from xml.sax.saxutils import escape
from zipfile import ZipFile

from test_source_inventory import MAIN, SCRIPT, archive, workbook


HEADER = ["구분", "기관명", "강사명", "과정명", "과정코드", "과정버전", "강사 ID", "비고"]
NORMAL = ["교육", "PRIVATE학교", "PRIVATE강사", "기초", "C1", "1"]


def make_book(rows, merged=False):
    content = []
    for i, row in enumerate(rows, 1):
        cells = []
        for j, value in enumerate(row):
            if not value:
                continue
            ref = f"{chr(65+j)}{i}"
            if value == "#shared":
                cells.append(f'<c r="{ref}" t="s"><v>0</v></c>')
            elif value == "#formula":
                cells.append(f'<c r="{ref}" t="str"><f>PRIVATE()</f><v>PRIVATE강사</v></c>')
            else:
                cells.append(f'<c r="{ref}" t="inlineStr"><is><t>{escape(value)}</t></is></c>')
        content.append(f'<row r="{i}">{"".join(cells)}</row>')
    merges = '<mergeCells><mergeCell ref="B2:B3"/></mergeCells>' if merged else ""
    sheet = f'<worksheet xmlns="{MAIN}"><sheetData>{"".join(content)}</sheetData>{merges}</worksheet>'
    strings = f'<sst xmlns="{MAIN}"><si><r><t>PRIVATE</t></r><r><t>학교</t></r><rPh><t>참고</t></rPh></si></sst>'
    with ZipFile(io.BytesIO(workbook(["PRIVATE시트"]))) as source:
        return archive([(n, sheet if n.endswith("sheet1.xml") else source.read(n))
                        for n in source.namelist()] + [("xl/sharedStrings.xml", strings)])


class RowTest(unittest.TestCase):
    def setUp(self):
        self.masters = {
            "organizations": [{"id": "A", "name": "PRIVATE교육원", "aliases": ["PRIVATE학교"]}],
            "instructors": [{"id": "I1", "name": "PRIVATE강사"}, {"id": "I2", "name": "교수"}],
            "courses": [{"code": "C1", "version": v, "name": "기초"} for v in ["1", "2"]],
        }

    def review(self, rows, payment=None, merged=False, full=False, invalid=False):
        with tempfile.TemporaryDirectory() as tmp:
            files = [Path(tmp, name) for name in ("e.xlsx", "p.zip", "masters.json", "manifest.json")]
            edu = make_book(rows, merged)
            payments = [("제1차.xlsx", make_book(payment or [["기관", "강사"], ["PRIVATE학교", "교수"]]))]
            args = [sys.executable, "-B", SCRIPT, *files[:2], "--masters", files[2]]
            if full:
                names = [f"PRIVATE{i}" for i in range(13)]
                with ZipFile(io.BytesIO(edu)) as book, ZipFile(io.BytesIO(workbook(names))) as base:
                    sheet = book.read("xl/worksheets/sheet1.xml")
                    edu = archive([(n, sheet if n.startswith("xl/worksheets/") else base.read(n))
                                   for n in base.namelist()])
                payments = [(f"제{i}차.xlsx", make_book([["기관", "강사", "비고"], ["PRIVATE학교", "교수", str(i)]]))
                            for i in range(1, 27)]
                plan = [{"path": name, "group": "동계", "round": i} for i, (name, _) in enumerate(payments, 1)]
                files[3].write_text(json.dumps({"sheets": names, "payments": plan}), encoding="utf8")
                args.extend(["--manifest", files[3]])
            files[0].write_bytes(edu)
            files[1].write_bytes(archive(payments))
            files[2].write_text(json.dumps(self.masters), encoding="utf8")
            proc = subprocess.run(args, capture_output=True)
            self.assertNotIn(b"PRIVATE", proc.stdout + proc.stderr)
            self.assertEqual(proc.stderr, b"")
            result = json.loads(proc.stdout)
            self.assertEqual(proc.returncode, 2 if invalid else (0 if full else 1), result)
            self.codes = [(e["code"], e.get("row"), e.get("file")) for e in result["issues"]
                          if e["code"] not in ("MANIFEST_REQUIRED", "SHEET_COUNT", "PAYMENT_COUNT")]
            return result

    def test_complete_inventory(self):
        result = self.review([HEADER, NORMAL], full=True)
        self.assertEqual(result["rowCounts"]["education"]["DATA"], 13)
        self.assertEqual(result["rowCounts"]["payments"]["DATA"], 26)
        self.assertEqual(len(result["sheetRows"]), 39)
        for i, item in enumerate(result["sheetRows"], 1):
            self.assertEqual(item.get("file"), None if i <= 13 else i-13)
            self.assertEqual(item["sheet"], i if i <= 13 else 1)
            self.assertEqual(item["counts"], {"HEADER": 1, "DATA": 1})
            self.assertEqual((item["total"], item["candidates"], item["excluded"], item["held"]),
                             (2, 1, 1, 0))
        self.assertEqual(self.codes, [])

    def test_total_memo_and_special(self):
        result = self.review([["PRIVATE표제"], HEADER, NORMAL, ["소 계"], ["메모: PRIVATE"],
                              ["특강", *NORMAL[1:]], ["총계", *NORMAL[1:]]])
        self.assertEqual(result["rowCounts"]["education"],
                         dict(PREAMBLE=1, HEADER=1, DATA=1, TOTAL=2, MEMO=1, SPECIAL=1))
        self.assertEqual(self.codes, [("SPECIAL_REVIEW", 6, None), ("ROW_KIND_CONFLICT", 7, None)])
        sheet = result["sheetRows"][0]
        self.assertEqual((sheet["total"], sheet["candidates"], sheet["excluded"], sheet["held"]),
                         (7, 1, 4, 2))

    def test_alias_and_multiple_teachers(self):
        self.review([HEADER, ["교육", "#shared", "교수, PRIVATE강사", *NORMAL[3:]]])
        self.assertEqual(self.codes, [])

    def test_homonym_and_version(self):
        self.masters["instructors"].append({"id": "I3", "name": "PRIVATE강사"})
        self.review([HEADER, NORMAL[:4], [*NORMAL, "I1"], [*NORMAL[:5], "3", "I2"]])
        self.assertEqual(self.codes, [("INSTRUCTOR_AMBIGUOUS", 2, None), ("COURSE_AMBIGUOUS", 2, None),
                                     ("INSTRUCTOR_NAME_MISMATCH", 4, None), ("COURSE_VERSION_MISMATCH", 4, None)])

    def test_missing_candidates_and_payee(self):
        result = self.review([HEADER, ["교육", "PRIVATE학교2", "PRIVATE강사2", "기초2"]],
                             payment=[["기관", "지급대상"], ["PRIVATE학교", "PRIVATE강사"]])
        self.assertEqual(result["reviewRowCounts"], {"education": 1, "payments": 1})
        self.assertEqual([sheet["held"] for sheet in result["sheetRows"]], [1, 1])
        self.assertEqual(self.codes, [("ORG_UNMATCHED", 2, None), ("INSTRUCTOR_UNMATCHED", 2, None),
                                     ("COURSE_UNMATCHED", 2, None), ("INSTRUCTOR_MISSING", 2, 1)])

    def test_merged_and_formula(self):
        result = self.review([HEADER, ["교육", "PRIVATE학교", "#formula", *NORMAL[3:]],
                              ["교육", "", *NORMAL[2:]]], merged=True)
        sheet = result["sheetRows"][0]
        self.assertEqual((sheet["total"], sheet["candidates"], sheet["excluded"], sheet["held"]),
                         (3, 0, 1, 2))
        self.assertIn(("UNVERIFIED_CELL", 2, None), self.codes)
        self.assertIn(("MERGED_ROW", 3, None), self.codes)
        self.assertIn(("ORG_MISSING", 3, None), self.codes)

    def test_duplicate_key_rejected(self):
        self.masters["courses"].append(self.masters["courses"][0])
        self.review([HEADER, NORMAL], invalid=True)
        self.assertEqual(self.codes, [("INVALID_MASTERS", None, None)])

    def test_unknown_header(self):
        result = self.review([["PRIVATE"], NORMAL])
        self.assertEqual(result["sheetRows"][0]["held"], 2)
        self.assertIn(("HEADER_NOT_FOUND", None, None), self.codes)

    def test_memo_column_and_conflicting_identity(self):
        result = self.review([HEADER, NORMAL, ["", "", "", "", "", "", "", "PRIVATE"],
                              ["메모", "PRIVATE학교"]])
        self.assertEqual(result["rowCounts"]["education"]["MEMO"], 2)
        self.assertEqual(self.codes, [("ROW_KIND_CONFLICT", 4, None)])

    def test_duplicate_header_and_repeated_header(self):
        result = self.review([HEADER + ["기관"], HEADER, NORMAL, HEADER, NORMAL])
        self.assertEqual(self.codes, [("AMBIGUOUS_HEADER", 1, None)])
        self.assertEqual(result["sheetRows"][0]["counts"]["AMBIGUOUS_HEADER"], 1)
        self.assertEqual(result["sheetRows"][0]["total"], 5)
        self.assertEqual(result["rowCounts"]["education"]["DATA"], 2)
