import base64
import hmac
import io
import unittest
from unittest.mock import patch

from companion import exchange


class ExchangeTest(unittest.TestCase):
    def perform(self, signature):
        with patch("companion.socket.create_connection") as connect, patch(
            "companion.secrets.token_hex", return_value="unique"
        ):
            sock = connect.return_value.__enter__.return_value
            sock.makefile.return_value = io.BytesIO(b"x" * 36 + b"\nshutdown " + signature + b"\n")
            try:
                return exchange("relay", b"test", "pc.online")
            finally:
                message = b"x" * 36 + b":unique pc.online"
                tag = base64.b64encode(hmac.digest(b"test", message, "sha256"))
                sock.sendall.assert_called_once_with(message + b" " + tag + b"\n")

    def test_authenticated_response(self):
        message = b"reply " + b"x" * 36 + b":unique shutdown"
        signature = base64.b64encode(hmac.digest(b"test", message, "sha256"))
        self.assertEqual(self.perform(signature), "shutdown")

    def test_unsigned_command_is_rejected(self):
        with self.assertRaises(ValueError):
            self.perform(b"invalid")

    def test_previous_nonce_is_rejected(self):
        message = b"reply " + b"x" * 36 + b":previous shutdown"
        with self.assertRaises(ValueError):
            self.perform(base64.b64encode(hmac.digest(b"test", message, "sha256")))
