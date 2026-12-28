import json
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch
from zipfile import ZipFile


check = runpy.run_path(str(Path(__file__).resolve().parents[2] / "check-openbao-source.py"))
root = check["ROOT"]


class OpenBaoSourceTests(unittest.TestCase):
    @patch.dict("os.environ", {"GITHUB_STEP_SUMMARY": ""})
    def test_archived_inventory_and_blocker(self):
        with ZipFile(root / "1218-notices/openbao-notices-v51.zip") as archive:
            index = json.loads(archive.read("index.json"))
        modules, blocked = check["inventory"](root / "1228-bao/report", index)
        self.assertTrue(blocked)
        self.assertEqual(len(modules), 293)
        self.assertEqual(modules["github.com/go-jose/go-jose/v3"], "v3.0.5")
        with self.assertRaisesRegex(ValueError, "Binary modules"):
            check["inventory"](root / "1228-bao/report", index[:-1])

    def test_requirements_and_local_replacements(self):
        modules = {check["MAIN"]: "v2.7.4", "stdlib": "v1.27.5", "./api": "", "example.org/pkg": "v1.2.3"}
        mod = ("module github.com/openbao/openbao/v2\nreplace example.org/api => ./api\n"
               "require (\n\texample.org/pkg v1.2.3 // indirect\n)\n")
        sums = "example.org/pkg v1.2.3 h1:" + "A" * 43 + "="
        local = {"./api": "example.org/api"}
        match = check["match_modules"]
        self.assertEqual(match(modules, mod, sums, local), 1)
        for changed in ("", sums.replace("v1.2.3", "v1.2.3/go.mod"), sums[:-1]):
            with self.subTest(changed=changed), self.assertRaisesRegex(ValueError, "go.sum"):
                match(modules, mod, changed, local)
        with self.assertRaisesRegex(ValueError, "go.mod"):
            match(modules, mod.replace("v1.2.3", "v1.2.4"), sums, local)
        with self.assertRaisesRegex(ValueError, "Local module"):
            match(modules, mod, sums, {"./api": "example.org/other"})
