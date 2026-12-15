import unittest
from unittest.mock import patch

from pulse import PowerObservation, magic_packet, wake


class ObservationTests(unittest.TestCase):
    def test_requested_transitions_do_not_claim_physical_state(self):
        state = PowerObservation()
        self.assertEqual(state.observe(False, 0), {"state": "unknown"})
        for action in ("sleep", "shutdown"):
            state.accepted(action, 1)
            self.assertEqual(state.observe(True, 2), {"state": "online", "pending": action})
            self.assertEqual(state.observe(False, 3), {"state": "unknown", "last_request": action})
            self.assertEqual(state.observe(True, 4), {"state": "online"})
            self.assertEqual(state.observe(False, 5), {"state": "unknown"})


class WakeTests(unittest.TestCase):
    def test_packet(self):
        mac = bytes.fromhex("001122334455")
        self.assertEqual(magic_packet("00:11:22:33:44:55"), b"\xff" * 6 + mac * 16)

    def test_invalid_address(self):
        with self.assertRaises(ValueError):
            magic_packet("00:11:22:33:44")

    @patch("pulse.socket.socket")
    def test_send(self, factory):
        wake("00:11:22:33:44:55", "192.168.1.255")
        factory.return_value.__enter__.return_value.sendto.assert_called_once_with(
            magic_packet("00:11:22:33:44:55"), ("192.168.1.255", 9))
