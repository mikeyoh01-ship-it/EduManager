from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile


verify = runpy.run_path(str(Path(__file__).resolve().parents[2] / "verify-openbao-modules.py"))
MODULE = "example.org/mod"
VERSION = "v1.0.0"
SUM = "h1:6wSIyibmPSaYTUIQ6QlBIQ8cMByXpJguBqWMTtmRDPc="


def fixture(code=b"package mod"):
    buf = BytesIO()
    with ZipFile(buf, "w") as archive:
        archive.writestr(f"{MODULE}@{VERSION}/mod.go", code)
        archive.writestr(f"{MODULE}@{VERSION}/LICENSE", b"Test")
    return buf.getvalue()


class OpenBaoModules(unittest.TestCase):
    def test_sorted_file_hash_and_module_identity(self):
        calculate = verify["module_hash"]
        self.assertEqual(calculate(fixture(), MODULE, VERSION), SUM)
        self.assertNotEqual(calculate(fixture(b"changed"), MODULE, VERSION), SUM)
        with self.assertRaisesRegex(ValueError, "module path"):
            calculate(fixture(), MODULE, "v1.0.1")

    def test_offline_rechecks_cache_and_notices(self):
        item = dict(module=MODULE, version=VERSION, files={"LICENSE": sha256(b"Test").hexdigest()})
        sums = {(MODULE, VERSION): SUM}
        network = Mock(side_effect=AssertionError("Unexpected network request"))
        with TemporaryDirectory() as directory, patch.dict(verify["verify_one"].__globals__, retrieve=network):
            cache = Path(directory)
            path = cache / (sha256(SUM.encode()).hexdigest() + ".zip")
            check = verify["verify_one"]
            with self.assertRaisesRegex(ValueError, "Not cached"):
                check(item, sums, cache, False)
            path.write_bytes(fixture())
            self.assertEqual(check(item, sums, cache, False)["notices"], 1)
            with self.assertRaisesRegex(ValueError, "notices differ"):
                check(dict(item, files={}), sums, cache, False)
            path.write_bytes(fixture(b"changed"))
            with self.assertRaisesRegex(ValueError, "checksum mismatch"):
                check(item, sums, cache, False)
            network.assert_not_called()

    def test_archived_external_modules_match_notice_index(self):
        root = verify["ROOT"]
        result = json.loads((root / "1228-bao/module-checks.json").read_bytes())
        source = json.loads((root / "1228-bao/source-review.json").read_bytes())
        for key in ("sourceSha256", "noticeSha256", "image", "securityBlocked", "pendingNotices"):
            self.assertEqual(result[key], source[key])
        self.assertFalse(result["distributionApproved"])
        self.assertEqual(result["failures"], [])
        with ZipFile(root / "1218-notices/openbao-notices-v51.zip") as z:
            index = json.loads(z.read("index.json"))
        expected = [(i["module"], i["version"], len(i["files"])) for i in index
                    if i["version"] and i["module"] not in ("stdlib", verify["check"]["MAIN"])]
        self.assertEqual(len(expected), source["externalRequirementsWithSum"])
        self.assertCountEqual(expected, [(i["module"], i["version"], i["notices"]) for i in result["verified"]])
        lines = sorted("{module} {version} {checksum}\n".format(**row) for row in result["verified"])
        self.assertEqual(sha256("".join(lines).encode()).hexdigest(),
                         "48b77aaf6b29daa9696ae043a072a9c4c50a3c6be9116ceee236680e44d2e084")
