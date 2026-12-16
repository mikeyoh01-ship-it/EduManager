import contextlib
import io
import os
from pathlib import Path
import runpy
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch


SWITCH = runpy.run_path(str(Path(__file__).resolve().parents[2] / "docker/release.py"))["switch"]


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        self.activate = Mock()
        self.commit = Mock()
        self.verify = Mock()
        self.images = Mock(side_effect=lambda base, tag: {"tag": tag})
        scope = patch.dict(SWITCH.__globals__, images=self.images, verify=self.verify, activate=self.activate)
        scope.start()
        self.addCleanup(scope.stop)

    def switch(self, apply=True, tag="new"):
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return SWITCH([], "old", tag, apply, self.commit)

    def test_dry_run_checks_current_without_changes(self):
        self.assertEqual(self.switch(False), 0)
        self.verify.assert_called_once_with([], "old", {"tag": "old"})
        self.activate.assert_not_called()
        self.commit.assert_not_called()

    def test_refuse_bad_tag_and_missing_or_unhealthy_image(self):
        for tag in ("old", "../bad", "new\nother"):
            with self.assertRaises(ValueError):
                self.switch(tag=tag)
        self.verify.side_effect = ValueError
        with self.assertRaises(ValueError):
            self.switch()
        self.images.side_effect = OSError
        with self.assertRaises(OSError):
            self.switch()
        self.activate.assert_not_called()

    def test_success_only_commits_new_version(self):
        self.assertEqual(self.switch(), 0)
        self.activate.assert_called_once_with([], "new", {"tag": "new"})
        self.commit.assert_called_once_with()

    def test_failed_activation_never_commits(self):
        self.activate.side_effect = [TimeoutError(), None]
        self.assertEqual(self.switch(), 2)
        self.commit.assert_not_called()
        self.assertEqual([call.args[1] for call in self.activate.call_args_list], ["new", "old"])

    def test_failed_record_update_restores_previous(self):
        self.commit.side_effect = OSError
        self.assertEqual(self.switch(), 2)
        self.activate.assert_called_with([], "old", {"tag": "old"})

    def test_failed_rollback_is_distinct(self):
        self.activate.side_effect = ValueError
        self.assertEqual(self.switch(), 3)
        self.commit.assert_not_called()

    @unittest.skipUnless(sys.platform == "linux", "Linux deployment host")
    def test_linux_env_only_changes_after_success(self):
        main = SWITCH.__globals__["main"]
        previous = Path.cwd()
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ), \
                patch("subprocess.run"), patch.object(sys, "argv", ["release.py", "new", "--apply"]), \
                contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            os.environ.pop("EDUOPS_TAG", None)
            script = Path(directory) / "release.py"
            script.touch()
            env = script.with_name(".env")
            raw = b"# fixture\r\nEDUOPS_TAG=old\r\nOTHER=value\r\n"
            env.write_bytes(raw)
            env.chmod(0o640)
            try:
                with patch.dict(main.__globals__, __file__=str(script)):
                    self.activate.side_effect = [TimeoutError(), None, None]
                    self.assertEqual(main(), 2)
                    self.assertEqual(env.read_bytes(), raw)
                    self.assertEqual(main(), 0)
                    self.assertEqual(env.read_bytes(), raw.replace(b"=old", b"=new"))
                    self.assertEqual(env.stat().st_mode & 0o777, 0o640)
            finally:
                os.chdir(previous)
