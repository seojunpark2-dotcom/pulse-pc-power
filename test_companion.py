import unittest
import ctypes as ct
import json
from tempfile import TemporaryDirectory
from pathlib import Path
from unittest.mock import Mock, call, patch

import cloud
from companion import PCStatus, request_shutdown
from pairing import invitation
from setup_windows import open_pulse, pairing_step


class WindowsStatus(unittest.TestCase):
    def test_request_and_windows_event_are_separate(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            status = PCStatus(root)
            status.update(connection="online", reported_at=10)
            status.update(request="sleep", request_at=11)
            snapshot = json.loads(status.path.read_text())
            self.assertEqual(snapshot["connection"], "online")
            self.assertEqual(snapshot["event"], "start")
            status.update(connection="sleep", event="sleep", event_at=12)
            status.update(connection="online", event="resume", event_at=13)
            snapshot = json.loads(status.path.read_text())
            self.assertEqual(snapshot["request"], "sleep")
            self.assertEqual(snapshot["event"], "resume")

    def test_restart_preserves_request_without_old_online_state(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            status = PCStatus(root)
            status.update(connection="online", reported_at=10, request="shutdown", request_at=11)
            restarted = PCStatus(root)
            snapshot = json.loads(restarted.path.read_text())
            self.assertEqual(snapshot["connection"], "connecting")
            self.assertEqual(snapshot["request"], "shutdown")
            self.assertNotIn("reported_at", snapshot)


@unittest.skipUnless(hasattr(ct, "WinDLL"), "Requires Windows token APIs")
class Shutdown(unittest.TestCase):
    def test_only_machine_locked_retries_with_force(self):
        win_dll = ct.WinDLL
        for error, allowed, retries in ((0, True, False), (1271, True, True), (1271, False, False), (5, True, False)):
            with self.subTest(error=error, allowed=allowed):
                advapi = win_dll("advapi32", use_last_error=True)

                def submit(machine, message, timeout, force, reboot, reason):
                    ct.set_last_error(0 if force else error)
                    return int(force or error == 0)

                shutdown = Mock(side_effect=submit)
                advapi.InitiateSystemShutdownExW = shutdown
                with patch.object(ct, "WinDLL", side_effect=lambda name, **kwargs:
                                  advapi if name == "advapi32" else win_dll(name, **kwargs)):
                    if error == 0 or retries:
                        request_shutdown(allow_locked_force=allowed)
                    else:
                        with self.assertRaises(OSError) as raised:
                            request_shutdown(allow_locked_force=allowed)
                        self.assertEqual(raised.exception.winerror, error)
                expected = [call(None, "Pulse", 0, False, False, 0x80040000)]
                if retries:
                    expected.append(call(None, "Pulse", 0, True, False, 0x80040000))
                self.assertEqual(shutdown.call_args_list, expected)


class Pairing(unittest.TestCase):
    @patch("setup_windows.show_qr", side_effect=["refresh", "next"])
    @patch("setup_windows.confirmed", return_value=False)
    def test_expired_qr_is_reissued_before_next(self, confirmed, show_qr):
        self.assertEqual(pairing_step(b"key"), "next")
        self.assertEqual(show_qr.call_count, 2)

    @patch("setup_windows.show_qr", return_value="")
    @patch("setup_windows.confirmed", return_value=False)
    def test_closing_qr_does_not_continue_setup(self, confirmed, show_qr):
        self.assertEqual(pairing_step(b"key"), "")
        show_qr.assert_called_once_with(b"key")

    @patch("setup_windows.show_qr", side_effect=["refresh", ""])
    @patch("setup_windows.confirmed", return_value=True)
    def test_reconnect_shows_qr_even_for_previously_confirmed_pc(self, confirmed, show_qr):
        self.assertEqual(pairing_step(b"key", reconnect=True), "")
        confirmed.assert_not_called()
        self.assertEqual(show_qr.call_count, 2)
        show_qr.assert_called_with(b"key", reconnect=True)

    @patch("setup_windows.show_status")
    @patch("setup_windows.show_wol_prompt")
    @patch("setup_windows.show_qr", return_value="")
    @patch("setup_windows.confirmed", return_value=False)
    def test_opening_unpaired_pc_does_not_show_dashboard(self, confirmed, show_qr, prompt, dashboard):
        open_pulse(b"key")
        show_qr.assert_called_once()
        prompt.assert_not_called()
        dashboard.assert_not_called()

    @patch("setup_windows.show_status")
    @patch("setup_windows.show_qr")
    @patch("setup_windows.confirmed", return_value=True)
    def test_opening_confirmed_pc_shows_dashboard(self, confirmed, show_qr, dashboard):
        open_pulse(b"key")
        show_qr.assert_not_called()
        dashboard.assert_called_once()

    def test_android_pairing_vector(self):
        key = bytes(range(32)).hex().encode()
        qr, payload = invitation(key, bytes(range(32, 64)))
        self.assertEqual(qr, "pulse-pair:1:ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8")
        self.assertEqual(payload["ticket"], "72dbb7336c76780023f83da4c355f2eeea85733b13d3477697917790c1229084")
        self.assertEqual(payload["sealed_key"],
                         "ef150de34e0981d6b9f2e8c27f9b8380317358dfaae15a9f17d779594d9aa6d4a"
                         "1d88f33ed76df5068896fde67076928b74c4db513d091ea5130bc02c636f8a3")
        self.assertEqual(payload["mailbox"], cloud.sign(key, "pulse-v2"))

    def test_invites_are_fresh(self):
        key = bytes(32).hex().encode()
        first, _ = invitation(key)
        second, _ = invitation(key)
        self.assertNotEqual(first, second)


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
