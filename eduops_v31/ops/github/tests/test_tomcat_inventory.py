import runpy
import tempfile
import unittest
from pathlib import Path


verify = runpy.run_path(str(Path(__file__).resolve().parents[2] / "review-dependencies.py"))["verify_tomcat"]


class TomcatInventoryTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.pom = Path(folder.name) / "pom.xml"
        self.pom.write_text('<project xmlns="http://maven.apache.org/POM/4.0.0"><properties>'
                            '<tomcat.version>11.0.29</tomcat.version></properties></project>', encoding="utf8")
        self.core = dict(group="org.apache.tomcat.embed", name="tomcat-embed-core", version="11.0.29")
        self.el = dict(self.core, name="tomcat-embed-el")

    def test_runtime_matches(self):
        verify([self.core, self.el, {"name": "npm", "version": "1"}], self.pom)

    def test_duplicate_non_core_modules(self):
        websocket = dict(self.core, name="tomcat-embed-websocket")
        for duplicate in (self.el, websocket):
            with self.subTest(module=duplicate["name"]), self.assertRaises(ValueError):
                verify([self.core, self.el, websocket, duplicate], self.pom)

    def test_missing_duplicate_or_mixed_runtime(self):
        for items in ([], [self.el], [self.core, self.core], [dict(self.core, version="11.0.27")],
                      [self.core, dict(self.el, version="11.0.27")]):
            with self.subTest(items=items), self.assertRaises(ValueError):
                verify(items, self.pom)

    def test_no_override_uses_parent_management(self):
        self.pom.write_text("<project/>", encoding="utf8")
        verify([], self.pom)
