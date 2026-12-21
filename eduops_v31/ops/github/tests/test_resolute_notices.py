from hashlib import sha256
import json
from pathlib import Path
import runpy
import unittest


notices = runpy.run_path(str(Path(__file__).resolve().parents[2] / "resolute-notices.py"))
verify = notices["verify"]


class ResoluteNoticesTest(unittest.TestCase):
    def setUp(self):
        self.files = {"db/common-licenses/" + name: b"license" for name in notices["COMMON"]}
        self.packages = []
        installed = []
        for name in ("postgresql-17", "pgbackrest"):
            self.packages.append({"ID": name + "@1:2.0-3", "Arch": "amd64"})
            self.files[f"db/doc/{name}/copyright"] = name.encode()
            installed.append(dict(name=name, version="1:2.0-3", arch="amd64",
                                  sha256=sha256(name.encode()).hexdigest()))
        self.files["inventory.json"] = json.dumps(dict(image="candidate", packages=installed))

    def test_inventory(self):
        self.assertEqual(verify(self.files, "candidate", self.packages), 2)
        with self.assertRaisesRegex(ValueError, "image mismatch"):
            verify(self.files, "other", self.packages)

    def test_missing_or_changed_notice(self):
        for key in ("db/doc/pgbackrest/copyright", "db/common-licenses/Apache-2.0"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                verify({k: v for k, v in self.files.items() if k != key}, "candidate", self.packages)
        self.files["db/doc/postgresql-17/copyright"] = b"changed"
        with self.assertRaisesRegex(ValueError, "changed notice"):
            verify(self.files, "candidate", self.packages)

    def test_package_mismatch(self):
        first, second = self.packages
        for packages in ([first], [first, first], [first, dict(second, Arch="arm64")],
                         [first, dict(second, ID="pgbackrest@2.0")]):
            with self.subTest(packages=packages), self.assertRaisesRegex(ValueError, "inventory"):
                verify(self.files, "candidate", packages)
