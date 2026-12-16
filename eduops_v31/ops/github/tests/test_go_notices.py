import runpy
from io import BytesIO
from pathlib import Path
import unittest
from zipfile import ZipFile

GO = runpy.run_path(str(Path(__file__).resolve().parents[2] / "go-notices.py"))


class GoNoticeChecks(unittest.TestCase):
    def test_exact_version_and_public_host(self):
        link = GO["link"]
        self.assertEqual(link("github.com/A/B", "v1.0.0"),
                         "https://proxy.golang.org/github.com/!a/!b/@v/v1.0.0.zip")
        for module, version in (("./sdk", ""), ("internal.invalid/api", "v1.0.0"),
                                ("github.com/../file", "v1.0.0"), ("github.com/a/b", "latest"),
                                ("github.com/a/b", "v1.0.0?other")):
            self.assertIsNone(link(module, version))

    def test_only_root_notice_files(self):
        raw = BytesIO()
        with ZipFile(raw, "w") as z:
            for name in ("LICENSE", "LICENSE-MIT", "NOTICE.txt", "vendor/LICENSE",
                         "main.go", "license.go", "notice_test.go", "../LICENSE", "license.go.txt/other"):
                z.writestr("github.com/a/b@v1.0.0/" + name, "sample")
        self.assertEqual(set(GO["notices"](raw.getvalue(), "github.com/a/b", "v1.0.0")),
                         {"LICENSE", "LICENSE-MIT", "NOTICE.txt"})
        with self.assertRaises(ValueError):
            GO["notices"](raw.getvalue(), "github.com/a/b", "v1.0.1")

    def test_empty_or_binary_files_do_not_count(self):
        raw = BytesIO()
        with ZipFile(raw, "w") as z:
            z.writestr("github.com/a/b@v1.0.0/LICENSE", " ")
            z.writestr("github.com/a/b@v1.0.0/COPYING", b"\0")
        self.assertFalse(GO["notices"](raw.getvalue(), "github.com/a/b", "v1.0.0"))
