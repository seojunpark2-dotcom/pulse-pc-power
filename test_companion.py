import unittest
from tempfile import TemporaryDirectory
from pathlib import Path
from unittest.mock import patch

import cloud


class Commands(unittest.TestCase):
    def setUp(self):
        self.key = b"device-key"
        self.body = "sleep:1797414374:abcdef0123456789"
        self.message = self.body + ":" + cloud.sign(self.key, self.body)

    def test_wrong_device(self):
        self.assertIsNone(cloud.verify(b"other", self.message, 1797414374, set()))

    def test_expired_or_altered(self):
        self.assertIsNone(cloud.verify(self.key, self.message, 1797414410, set()))
        changed = self.message.replace("sleep", "shutdown")
        self.assertIsNone(cloud.verify(self.key, changed, 1797414374, set()))

    @patch("cloud.time.time", return_value=1797414374)
    @patch("cloud.target", return_value="0123456789ab")
    @patch("cloud.rpc")
    def test_replay_after_restart(self, rpc, target, clock):
        rpc.return_value = {"result": self.message}
        with TemporaryDirectory() as tmp:
            self.assertEqual(cloud.Cloud(self.key, Path(tmp)).notify("online"), "sleep")
            self.assertIsNone(cloud.Cloud(self.key, Path(tmp)).notify("online"))
