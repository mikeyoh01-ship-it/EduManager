from hashlib import sha256
import json
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch


notices = runpy.run_path(str(Path(__file__).resolve().parents[2] / "resolute-notices.py"))
verify = notices["verify"]


class ResoluteNoticesTest(unittest.TestCase):
    @patch.dict("os.environ", {"GITHUB_STEP_SUMMARY": ""})
    def test_december_28_recovery_evidence(self):
        root = notices["review"]["ROOT"] / "1228-resolute"
        archive = root / "resolute-notices.zip"
        self.assertEqual(sha256(archive.read_bytes()).hexdigest(),
                         "97b8be729fe68e881edeaac9a09703a241ffbc5b441825cc907ae7b0df1cdc42")
        identity, packages = notices["report_inventory"](root / "report")
        files = notices["review"]["checked_files"](archive)
        self.assertEqual(verify(files, identity, packages), 130)

    @patch.dict("os.environ", {"GITHUB_STEP_SUMMARY": ""})
    def test_exported_inventory_checks_image_and_findings(self):
        identity = "sha256:" + "a" * 64
        tag = "eduops-db-resolute-review:test"
        image = dict(image=tag, id=identity, packages=2, severity={}, withFix={},
                     os={"Family": "ubuntu", "Name": "26.04"})
        with TemporaryDirectory() as directory:
            folder = Path(directory)

            def save():
                (folder / "summary.json").write_text(json.dumps([dict(complete=True, images=[image])]))

            save()
            (folder / "packages.csv").write_text(
                "image,package,version,arch,licenses,type,target\n"
                f"{tag},postgresql-17,17.12-1,amd64,,ubuntu,root\n"
                f"{tag},pgbackrest,2.60.2-1,amd64,,ubuntu,root\n")
            header = "image,severity,advisory,package,installed,fixed,type,target\n"
            (folder / "findings.csv").write_text(header)
            read = notices["report_inventory"]
            self.assertEqual(read(folder), (identity, [
                {"ID": "postgresql-17@17.12-1", "Arch": "amd64"},
                {"ID": "pgbackrest@2.60.2-1", "Arch": "amd64"}]))
            for key, value in (("image", "eduops-db-noble:test"), ("id", "unverified"),
                               ("packages", 1), ("os", {"Family": "ubuntu", "Name": "24.04"})):
                with self.subTest(key=key), patch.dict(image, {key: value}):
                    save()
                    with self.assertRaises(ValueError):
                        read(folder)
            image["severity"] = {"HIGH": 1}
            save()
            (folder / "findings.csv").write_text(header + f"{tag},HIGH,TEST,pgbackrest,2.60.2-1,,ubuntu,root\n")
            with self.assertRaisesRegex(ValueError, "Blocking DB"):
                read(folder)

    def test_archived_service_review_contents(self):
        root = notices["review"]["ROOT"]
        files = notices["service_reviews"](root)
        self.assertEqual(len(files), 24)
        for folder, name, copies in (("1221-grafana", "grafana-review", 19),
                                     ("1221-prom-restic", "prom-restic-review", 3)):
            prefix = f"pending-review/{name}/"
            archive = root / folder / f"{name}.zip"
            self.assertEqual(files[prefix + archive.name], archive.read_bytes())
            originals = notices["review"]["checked_files"](archive)
            texts = {key[len(prefix):]: data for key, data in files.items()
                     if key.startswith(prefix) and not key.endswith(".zip")}
            self.assertEqual(len(texts), copies)
            for key, data in texts.items():
                self.assertEqual(data, originals[key])

    def test_service_review_inputs_and_rehashed_bundle(self):
        with TemporaryDirectory() as folder, patch.dict(notices["SERVICE_REVIEWS"], {}, clear=True):
            root = Path(folder)
            originals = {"plugins/a/LICENSE.txt": b"extra", "source/LICENSING.md": b"scope",
                         "source/LICENSE": b"license", "source/NOTICE": b"notice"}
            for archive in ("grafana-review.zip", "prom-restic-review.zip"):
                path = root / archive
                data = {**originals, "index.json": b"{}"}
                notices["refresh"]["write_zip"](path, {
                    **data, "SHA256SUMS": notices["review"]["manifest"](data)})
                notices["SERVICE_REVIEWS"][archive] = sha256(path.read_bytes()).hexdigest()
            expected = notices["service_reviews"](root)
            self.assertEqual(len(expected), 10)
            for key, value in originals.items():
                self.assertEqual(expected["pending-review/grafana-review/" + key], value)
            runtime = {"images.json": b"{}"}
            for index, key in enumerate(expected):
                altered = expected.copy()
                if key.endswith(".zip"):
                    del altered[key]
                else:
                    altered[key] += b"changed"
                output = root / f"{index}.zip"
                notices["write_bundle"](output, altered, runtime)
                with self.assertRaisesRegex(ValueError, "Unexpected recovery bundle"):
                    notices["verify_bundle"](output, expected, runtime)
            path.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "Changed service review"):
                notices["service_reviews"](root)
            path.unlink()
            with self.assertRaises(FileNotFoundError):
                notices["service_reviews"](root)

    def test_openbao_review_sources(self):
        files = notices["openbao_review"]()
        with TemporaryDirectory() as folder:
            for key, data in files.items():
                (Path(folder) / Path(key).name).write_bytes(data)
            for name in ("Snowflake-OCSP-attribution.txt", "reedsolomon-MIT.txt"):
                path = Path(folder) / name
                original = path.read_bytes()
                path.write_bytes(original + b"changed")
                with self.assertRaisesRegex(ValueError, "Changed OpenBao"):
                    notices["openbao_review"](Path(folder))
                path.unlink()
                with self.assertRaises(FileNotFoundError):
                    notices["openbao_review"](Path(folder))
                path.write_bytes(original)

    def test_review_rejects_rehashed_missing_or_changed_documents(self):
        expected = notices["openbao_review"]()
        self.assertEqual(len(expected), 3)
        with TemporaryDirectory() as folder:
            for index, key in enumerate(expected):
                for missing in (True, False):
                    actual = expected.copy()
                    if missing:
                        del actual[key]
                    else:
                        actual[key] += b"changed"
                    path = Path(folder) / f"{index}-{missing}.zip"
                    notices["write_bundle"](path, actual, {"images.json": b"{}"})
                    with self.assertRaisesRegex(ValueError, "Unexpected recovery bundle"):
                        notices["verify_bundle"](path, expected, {"images.json": b"{}"})

    def test_bundle_comparison_checks_nested_os_and_recovery_files(self):
        files = {notices["RECOVERY"]: b"approved", "app.zip": b"app"}
        runtime = {"db/doc/example/copyright": b"original"}
        with TemporaryDirectory() as folder:
            for index, (outer, inner) in enumerate([
                    (files, runtime),
                    ({"app.zip": b"app"}, runtime),
                    (files, {**runtime, "rollback/doc/p/copyright": b"old"}),
                    (files, {"db/doc/example/copyright": b"changed"})]):
                path = Path(folder) / f"{index}.zip"
                notices["write_bundle"](path, outer, inner)
                if index == 0:
                    notices["verify_bundle"](path, files, runtime)
                    with self.assertRaises(FileExistsError):
                        notices["write_bundle"](path, files, runtime)
                else:
                    with self.assertRaisesRegex(ValueError, "Unexpected recovery bundle"):
                        notices["verify_bundle"](path, files, runtime)

    def test_unreviewed_base_rejected(self):
        with self.assertRaisesRegex(ValueError, "Unreviewed candidate"):
            notices["bundle_inputs"](Path(__file__), b"unreviewed")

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
