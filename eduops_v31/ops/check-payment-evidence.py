"""Compare offline 06-A evidence. Never infer tax rules or print input values."""
import argparse
import csv
import re
from pathlib import Path


MODES = ("PERSON_33", "PERSON_88", "VAT_EXTRA", "VAT_INCLUDED", "EXEMPT")
CASES = dict(zip(("T01", "T02", "T03", "T04", "T05"), MODES))
BOUNDARY = ("T06-before", "T06-at", "T06-after")
REQUIRED = (*CASES, *BOUNDARY, "T06-included", "T06-excluded")
AMOUNTS = ("withholdingBase", "incomeTax", "localTax", "reimbursedAmount",
           "supplyAmount", "vatAmount", "grossAmount", "netExpected")
HEADER = ("case", "taxMode", "taxRuleVersion", *AMOUNTS)
FEES = ("baseFee", "materialFee", "otherAmount")
FULL_HEADER = HEADER + FEES
HISTORY_HEADER = tuple(field for field in HEADER if field != "reimbursedAmount")


def read_table(path, *, history=False):
    table = {}
    with path.open(encoding="utf-8-sig", newline="") as stream:
        rows = csv.reader(stream, strict=True)
        header = tuple(next(rows, []))
        if header not in ((HISTORY_HEADER,) if history else (HEADER, FULL_HEADER)):
            raise ValueError("invalid header")
        for line, values in enumerate(rows, 2):
            if len(values) != len(header):
                raise ValueError(f"row {line}: column count")
            row = dict(zip(header, values))
            key = row["case"]
            if not re.fullmatch(r"[A-Za-z0-9_-]+", key) or key in table:
                raise ValueError(f"row {line}: invalid or duplicate case")
            if row["taxMode"] not in MODES or not row["taxRuleVersion"].strip():
                raise ValueError(f"row {line}: invalid mode or missing version")
            for field in header[3:]:
                value = row[field]
                if value == "" and field in ("supplyAmount", "vatAmount", "reimbursedAmount", *FEES):
                    row[field] = None
                elif re.fullmatch("[0-9]{1,18}", value):
                    row[field] = int(value)
                else:
                    raise ValueError(f"row {line}: invalid {field}")
            table[key] = row
    return header, table


def compare(expected, review, ledger, *, history=False):
    issues = []
    for key in REQUIRED:
        if key not in expected:
            issues.append(f"{key}: missing expected case")
    if len({row["taxRuleVersion"] for row in expected.values()}) > 1:
        issues.append("expected: mixed rule versions")
    if len({expected[key]["taxMode"] for key in BOUNDARY if key in expected}) > 1:
        issues.append("T06: mixed boundary modes")
    samples = [tuple(expected[key][field] for field in AMOUNTS) for key in BOUNDARY if key in expected]
    if len(samples) != len(set(samples)):
        issues.append("T06: duplicate boundary amounts")
    for key in ("T06-included", "T06-excluded"):
        if key in expected and not expected[key]["reimbursedAmount"]:
            issues.append(f"{key}: missing positive reimbursement")
    for index, (key, row) in enumerate(expected.items(), 2):
        label = key if key in REQUIRED else f"expected row {index}"
        if key in CASES and row["taxMode"] != CASES[key]:
            issues.append(f"{label}: unexpected taxMode")
        gross, net = row["grossAmount"], row["netExpected"]
        if min(gross, net) <= 0 or gross - row["incomeTax"] - row["localTax"] != net:
            issues.append(f"{label}: inconsistent netExpected")
        supply, vat = row["supplyAmount"], row["vatAmount"]
        if row["taxMode"] in ("VAT_EXTRA", "VAT_INCLUDED"):
            if supply is None or vat is None or supply + vat + (row["reimbursedAmount"] or 0) != gross:
                issues.append(f"{label}: inconsistent VAT total")
        elif vat not in (None, 0):
            issues.append(f"{label}: unexpected VAT")
        if "baseFee" in row:
            fees = sum(row[field] or 0 for field in FEES)
            # Mirror InstructorPaymentWorkflow.State.matchesGross without deriving a tax rate.
            if row["taxMode"] == "VAT_EXTRA":
                required_fees = supply
            elif row["taxMode"] == "VAT_INCLUDED":
                required_fees = (supply or 0) + (vat or 0)
            else:
                required_fees = gross - (row["reimbursedAmount"] or 0)
            if fees != required_fees:
                issues.append(f"{label}: inconsistent contract fees")
        for name, table in (("review", review), ("ledger", ledger)):
            if key not in table:
                issues.append(f"{label}: missing {name}")
                continue
            fields = HISTORY_HEADER if history and name == "review" else row
            for field in fields:
                if field != "case" and row[field] != table[key][field]:
                    issues.append(f"{label}: {name} differs in {field}")
    for name, table in (("review", review), ("ledger", ledger)):
        extra = len(table.keys() - expected.keys())
        if extra:
            issues.append(f"{name}: {extra} unexpected cases")
    return issues


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("expected", type=Path)
    parser.add_argument("review", type=Path)
    parser.add_argument("ledger", type=Path)
    parser.add_argument("--review-history", action="store_true",
                        help="Compare only persisted tax review columns in the middle file")
    args = parser.parse_args()
    tables = {}
    headers = set()
    for name in ("expected", "review", "ledger"):
        path = getattr(args, name)
        try:
            if any(path.samefile(other) for other in tables):
                parser.error("Use three separate evidence files.")
            history = args.review_history and name == "review"
            header, tables[path] = read_table(path, history=history)
            if not history:
                headers.add(header)
        except (OSError, UnicodeError, csv.Error):
            parser.error(f"{name}: cannot read UTF-8 CSV")
        except ValueError as error:
            parser.error(f"{name}: {error}")
    if args.review_history and headers != {FULL_HEADER}:
        parser.error("Review history requires full expected and ledger layouts.")
    if len(headers) != 1:
        parser.error("Use the same CSV layout for all three files.")
    if HEADER in headers:
        print("Legacy layout: contract fee checks skipped.")
    if args.review_history:
        print("Review history: fees and reimbursement compared between expected and ledger only.")
    issues = compare(*tables.values(), history=args.review_history)
    for issue in issues:
        print(issue)
    print(f"Expected cases: {len(tables[args.expected])}, issues: {len(issues)}. Policy approval not verified.")
    return int(bool(issues))


if __name__ == "__main__":
    raise SystemExit(main())
