"""Export and compare one acceptance snapshot without reusing or retaining CSV files."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from uuid import UUID


OPS = Path(__file__).resolve().parent


def unique_fields(pairs):
    record = dict(pairs)
    if len(record) != len(pairs):
        raise ValueError
    return record


def export_input(mapping):
    cases = json.loads(mapping.read_text(encoding="utf-8-sig"), object_pairs_hook=unique_fields)
    if not isinstance(cases, list) or not cases:
        raise ValueError
    for item in cases:
        if (not isinstance(item, dict) or set(item) != {"code", "payment"}
                or not isinstance(item["payment"], str)
                or not isinstance(item["code"], str)
                or not re.fullmatch(r"[A-Za-z0-9_-]+", item["code"])):
            raise ValueError
        item["payment"] = str(UUID(item["payment"]))
    for field in ("code", "payment"):
        if len({item[field] for item in cases}) != len(cases):
            raise ValueError
    # Only canonical UUIDs and restricted case codes enter the psql variable.
    directive = "\\set cases '" + json.dumps(cases, separators=(",", ":")) + "'\n"
    return directive.encode() + (OPS / "export-payment-evidence.sql").read_bytes()


def export(folder, statement):
    subprocess.run(["psql", "-Xq", "-w", "-v", "ON_ERROR_STOP=1", "-f", "-"],
                   cwd=folder, input=statement, check=True, timeout=120,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def verify(expected, mapping):
    statement = export_input(mapping)
    with tempfile.TemporaryDirectory(prefix="eduops-payment-") as tmp:
        folder = Path(tmp)
        export(folder, statement)
        files = [folder / name for name in ("review.csv", "ledger.csv")]
        if not all(path.is_file() and path.stat().st_size for path in files):
            raise OSError("Incomplete payment export")
        return subprocess.run([sys.executable, "-B", OPS / "check-payment-evidence.py",
                               "--review-history", expected, *files], timeout=60).returncode


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("expected", type=Path)
    parser.add_argument("mapping", type=Path)
    args = parser.parse_args()
    try:
        return verify(args.expected, args.mapping)
    except (ValueError, RecursionError):
        parser.error("Invalid case mapping. Check unique case codes and payment UUIDs.")
    except FileNotFoundError:
        parser.error("Check the mapping file, installed SQL script and psql on PATH.")
    except (OSError, subprocess.SubprocessError):
        parser.error("Snapshot failed. Check database access, case mapping and temporary storage.")


if __name__ == "__main__":
    raise SystemExit(main())
