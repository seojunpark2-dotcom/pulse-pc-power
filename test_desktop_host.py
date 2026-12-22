import json
import struct
from pathlib import Path
import tempfile
import threading
import unittest
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from desktop_host import DesktopServer, authorize


class TestDesktopTransport(unittest.TestCase):
    def test_opening_another_pairing_qr_preserves_desktop_access(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            first = authorize(root, rotate=False)
            self.assertEqual(authorize(root, rotate=False), first)
            (root / "desktop-funnel-key").unlink()
            self.assertNotEqual(authorize(root, rotate=False), first)

    def test_funnel_routes_require_current_qr_and_unlocked_desktop(self):
        class Desktop:
            locked = False

            def __init__(self):
                self.events = []

            def unlocked(self):
                return not self.locked

            def release(self):
                pass

            def input(self, event):
                self.events.append(event)

        capture_started, allow_capture = threading.Event(), threading.Event()
        capture_count = 0

        def capture():
            nonlocal capture_count
            capture_count += 1
            if capture_count == 3:
                capture_started.set()
                if not allow_capture.wait(3):
                    raise OSError("test capture timed out")
            return Frame()

        class Frame:
            def thumbnail(self, size):
                pass

            def save(self, output, **options):
                output.write(b"test-jpeg")

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            original = authorize(root)
            desktop = Desktop()
            with DesktopServer(root, threading.Event(), desktop, capture, ("127.0.0.1", 0)) as server:
                worker = threading.Thread(target=server.serve_forever)
                worker.start()
                try:
                    url = f"http://127.0.0.1:{server.server_port}/pulse-desktop/"

                    def request(route, token=None, events=None):
                        headers = {"Authorization": f"Bearer {token}"} if token else {}
                        data = json.dumps(events).encode("utf-8") if events is not None else None
                        try:
                            with urlopen(Request(url + route, data, headers), timeout=3) as response:
                                return response.status, response.read()
                        except HTTPError as error:
                            error.close()
                            return error.code, b""

                    self.assertEqual(request("frame"), (401, b""))
                    self.assertEqual(request("frame", original), (200, b"test-jpeg"))
                    tap = [{"type": "down", "x": .5, "y": .5}, {"type": "up", "x": .5, "y": .5}]
                    self.assertEqual(request("input", original, tap), (204, b""))
                    self.assertEqual(desktop.events, tap)
                    self.assertEqual(request("stream"), (401, b""))
                    headers = {"Authorization": f"Bearer {original}"}
                    with urlopen(Request(url + "stream", headers=headers), timeout=3) as stream:
                        self.assertTrue(capture_started.wait(1))
                        self.assertEqual(request("stream", original), (429, b""))
                        self.assertEqual(request("input", original, tap), (204, b""))
                        self.assertEqual(desktop.events, tap * 2)
                        allow_capture.set()
                        size, = struct.unpack("!I", stream.read(4))
                        self.assertEqual(stream.read(size), b"test-jpeg")
                        self.assertEqual(struct.unpack("!I", stream.read(4)), (0,))
                        self.assertEqual(request("frame", original), (200, b"test-jpeg"))
                        replacement = authorize(root)
                        self.assertEqual(stream.read(1), b"")
                    self.assertEqual(request("input", original, tap), (401, b""))
                    desktop.locked = True
                    self.assertEqual(request("input", replacement, tap), (423, b""))
                    self.assertEqual(desktop.events, tap * 2)
                finally:
                    allow_capture.set()
                    server.shutdown()
                    worker.join()
