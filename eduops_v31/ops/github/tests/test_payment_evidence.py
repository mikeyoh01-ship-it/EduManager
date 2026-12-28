import csv
from pathlib import Path
import runpy
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[2] / "check-payment-evidence.py"
tool = runpy.run_path(str(SCRIPT))


class PaymentEvidence(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.paths = [Path(folder.name) / name for name in ("expected", "review", "ledger")]
        self.rows = []
        for i, key in enumerate(tool["REQUIRED"]):
            mode = tool["CASES"].get(key, "PERSON_33")
            supply, vat = (90, 10) if mode.startswith("VAT") else ("", 0)
            self.rows.append([key, mode, "synthetic", 100 + i, 2, 1, 1, supply, vat, 101, 98])
        for path in self.paths:
            self.write(path, self.rows)

    def write(self, path, rows, header=tool["HEADER"]):
        with path.open("w", encoding="utf-8-sig", newline="") as stream:
            writer = csv.writer(stream)
            writer.writerow(header)
            writer.writerows(rows)

    def review(self, status, paths=None):
        result = subprocess.run([sys.executable, "-B", SCRIPT, *(paths or self.paths)],
                                capture_output=True, text=True)
        self.assertEqual(result.returncode, status, result.stdout + result.stderr)
        self.assertNotIn("synthetic", result.stdout + result.stderr)
        return result.stdout

    def test_published_template_matches_full_layout(self):
        template = SCRIPT.parents[1] / "docs/payment_evidence_template.csv"
        with template.open(encoding="utf-8-sig", newline="") as stream:
            header, *rows = csv.reader(stream)
        self.assertEqual(tuple(header), tool["FULL_HEADER"])
        self.assertEqual(tuple(row[0] for row in rows), tool["REQUIRED"])
        for row in rows:
            self.assertEqual(len(row), len(header))
            self.assertEqual(row[1], tool["CASES"].get(row[0], ""))
            self.assertFalse(any(row[2:]))

    def test_docker_fixture_covers_all_cases_without_approved_versions(self):
        header, rows = tool["read_table"](SCRIPT.parent / "docker/payment-evidence-synthetic.csv")
        self.assertEqual(header, tool["FULL_HEADER"])
        self.assertEqual(set(rows), set(tool["REQUIRED"]))
        self.assertEqual({row["taxRuleVersion"] for row in rows.values()}, {"synthetic"})
        self.assertEqual([rows[key]["withholdingBase"] for key in tool["BOUNDARY"]], [99, 100, 101])
        self.assertEqual(rows["T06-included"]["grossAmount"], rows["T06-excluded"]["grossAmount"])
        self.assertEqual(rows["T06-included"]["withholdingBase"] - rows["T06-excluded"]["withholdingBase"],
                         rows["T06-included"]["reimbursedAmount"])

    def test_contract_fees_distinguish_vat_modes_and_preserve_blank_values(self):
        header = (*tool["HEADER"], "baseFee", "materialFee", "otherAmount")
        rows = [row + [80 if row[1] == "VAT_EXTRA" else 90, 10, ""] for row in self.rows]
        self.write(self.paths[0], rows, header)
        self.review(2)
        for path in self.paths:
            self.write(path, rows, header)
        self.assertNotIn("skipped", self.review(0))
        rows[0][-1] = 0
        rows[1][-3] -= 1
        rows[1][-2] += 1
        self.write(self.paths[2], rows, header)
        output = self.review(1)
        for field in ("baseFee", "materialFee", "otherAmount"):
            self.assertIn("ledger differs in " + field, output)
        rows[2][-3], rows[3][-3] = rows[3][-3], rows[2][-3]
        rows[4][-3] += 1
        for path in self.paths:
            self.write(path, rows, header)
        output = self.review(1)
        for case in ("T03", "T04", "T05"):
            self.assertIn(case + ": inconsistent contract fees", output)

    def test_order_independent_exact_integer_matching(self):
        self.rows[0][-2:] = [999999999999999999, 999999999999999996]
        for path in self.paths:
            self.write(path, self.rows)
        self.write(self.paths[1], reversed(self.rows))
        self.assertIn("contract fee checks skipped", self.review(0))
        self.rows[0][-1] -= 1
        self.write(self.paths[2], self.rows)
        self.assertIn("ledger differs in netExpected", self.review(1))

    def test_history_is_opt_in_and_only_skips_fields_absent_from_v28(self):
        args = ["--review-history", *self.paths]
        self.review(2, args)
        history = [row[:6] + row[7:] for row in self.rows]
        self.write(self.paths[1], history, tool["HISTORY_HEADER"])
        self.review(2, args)
        full = [row + [90 if row[1] == "VAT_EXTRA" else 100, "", 0] for row in self.rows]
        for path in (self.paths[0], self.paths[2]):
            self.write(path, full, tool["FULL_HEADER"])
        self.review(2)
        self.assertIn("expected and ledger only", self.review(0, args))
        history[0][4] += 1
        full[1][6] += 1
        full[2][-3] += 1
        self.write(self.paths[1], history, tool["HISTORY_HEADER"])
        self.write(self.paths[2], full, tool["FULL_HEADER"])
        output = self.review(1, args)
        for issue in ("review differs in incomeTax", "ledger differs in reimbursedAmount",
                      "ledger differs in baseFee"):
            self.assertIn(issue, output)

    def test_absent_supply_differs_from_zero_and_missing_row(self):
        self.rows[0][7] = 0
        self.write(self.paths[1], self.rows[:-1])
        output = self.review(1)
        self.assertIn("review differs in supplyAmount", output)
        self.assertIn("T06-excluded: missing review", output)

    def test_matching_files_cannot_mask_bad_evidence(self):
        self.rows[2][8] += 1
        self.rows[4][-1] += 1
        self.rows[6][3] = self.rows[5][3]
        self.rows[-1][6] = 0
        for path in self.paths:
            self.write(path, self.rows)
        output = self.review(1)
        for issue in ("VAT total", "inconsistent netExpected", "duplicate boundary", "positive reimbursement"):
            self.assertIn(issue, output)

    def test_reject_reused_files_duplicate_cases_and_fractional_amounts(self):
        self.review(2, [self.paths[0]] * 3)
        self.write(self.paths[0], self.rows + self.rows)
        self.review(2)
        self.rows[0][4] = "1.5"
        self.write(self.paths[0], self.rows)
        self.review(2)
