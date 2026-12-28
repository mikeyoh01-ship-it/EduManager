import json
from pathlib import Path
import runpy
import subprocess
import tempfile
import unittest
from unittest.mock import patch


OPS = Path(__file__).resolve().parents[2]
SNAPSHOT = runpy.run_path(str(OPS / "verify-payment-snapshot.py"))
PAYMENT = "00000000-0000-0000-0000-000000000001"


class PaymentSnapshot(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.mapping = Path(directory.name) / "cases.json"
        self.mapping.write_text(json.dumps([{"code": "T01", "payment": PAYMENT}]), encoding="utf8")
        self.expected = self.mapping.with_name("expected.csv")

    def test_invalid_mapping_never_starts_psql(self):
        with patch("subprocess.run") as run:
            for data in ([], [{"code": "bad'code", "payment": PAYMENT}],
                         [{"code": "T01", "payment": "invalid"}],
                         [{"code": "A", "payment": PAYMENT}, {"code": "B", "payment": PAYMENT.replace("-", "")}]):
                self.mapping.write_text(json.dumps(data), encoding="utf8")
                with self.assertRaises(ValueError):
                    SNAPSHOT["verify"](self.expected, self.mapping)
            self.mapping.write_text('[{"code":"A","code":"B","payment":"' + PAYMENT + '"}]', encoding="utf8")
            with self.assertRaises(ValueError):
                SNAPSHOT["export_input"](self.mapping)
            run.assert_not_called()

    def test_partial_output_is_removed_and_never_compared(self):
        attempts = []

        def partial(command, **options):
            folder = options["cwd"]
            attempts.append(folder)
            (folder / "review.csv").write_bytes(b"partial")
            if len(attempts) == 1:
                raise subprocess.CalledProcessError(1, command)

        with patch("subprocess.run", side_effect=partial) as run:
            for error in (subprocess.CalledProcessError, OSError):
                with self.assertRaises(error):
                    SNAPSHOT["verify"](self.expected, self.mapping)
                self.assertFalse(attempts[-1].exists())
            self.assertEqual(run.call_count, 2)
            self.assertNotEqual(*attempts)

    def test_comparison_status_and_cleanup(self):
        def execute(command, **options):
            if command[0] == "psql":
                self.assertNotIn(PAYMENT, " ".join(command))
                self.assertIn(PAYMENT.encode(), options["input"])
                for name in ("review.csv", "ledger.csv"):
                    (options["cwd"] / name).write_bytes(b"fixture")
                return subprocess.CompletedProcess(command, 0)
            self.assertEqual(command[-3], self.expected)
            self.assertTrue(all(path.exists() for path in command[-2:]))
            return subprocess.CompletedProcess(command, 1)

        with patch("subprocess.run", side_effect=execute) as run:
            self.assertEqual(SNAPSHOT["verify"](self.expected, self.mapping), 1)
            self.assertFalse(run.call_args_list[0].kwargs["cwd"].exists())
