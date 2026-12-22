"""Authenticated Pulse desktop over a local Tailscale Funnel origin."""
import ctypes as ct
from ctypes import wintypes as wt
import hmac
import io
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import struct
import subprocess
import time
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.request import urlopen

LOCAL = ("127.0.0.1", 47631)
PUBLIC_PORT = 8443
ORIGIN = f"http://{LOCAL[0]}:{LOCAL[1]}"
PROOF = re.compile(r"[0-9a-f]{64}")
DNS = re.compile(r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.ts\.net")


def authorize(root, *, rotate=True):
    enabled = root / "desktop-funnel-key"
    if not rotate:
        try:
            existing = enabled.read_text(encoding="ascii")
            if PROOF.fullmatch(existing):
                return existing
        except (OSError, UnicodeError):
            pass
    proof = secrets.token_hex(32)
    temporary = enabled.with_suffix(".new")
    temporary.write_text(proof, encoding="ascii")
    temporary.replace(enabled)
    return proof


def tailscale(*args, timeout=30):
    executable = shutil.which("tailscale") or str(
        Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Tailscale" / "tailscale.exe")
    try:
        result = subprocess.run([executable, *args], capture_output=True, encoding="utf-8",
                                errors="replace", timeout=timeout, creationflags=subprocess.CREATE_NO_WINDOW)
    except FileNotFoundError as error:
        raise RuntimeError("Windows에 Tailscale을 설치하고 로그인하세요.") from error
    except subprocess.TimeoutExpired as error:
        raise RuntimeError("Tailscale의 Funnel 활성화 화면을 확인한 뒤 다시 시도하세요.") from error
    if result.returncode:
        raise RuntimeError("Tailscale에 로그인하고 Funnel 사용을 허용한 뒤 다시 시도하세요.")
    return result.stdout


def check_origin():
    try:
        with urlopen(ORIGIN + "/pulse-desktop/health", timeout=2) as response:
            if response.read(64) != b"pulse-funnel-v1":
                raise OSError("Unexpected local service")
    except OSError as error:
        raise RuntimeError("Windows용 Pulse를 시작한 뒤 다시 시도하세요.") from error


def desktop_dns():
    status = json.loads(tailscale("status", "--json", timeout=4))
    host = (status.get("Self") or {}).get("DNSName", "").rstrip(".").lower()
    if status.get("BackendState") != "Running" or not DNS.fullmatch(host):
        raise RuntimeError("Windows에서 Tailscale에 로그인한 뒤 다시 시도하세요.")
    return host


def funnel_host():
    check_origin()
    host = desktop_dns()
    rules = json.loads(tailscale("serve", "status", "--json"))
    endpoint = f"{host}:{PUBLIC_PORT}"
    if str(PUBLIC_PORT) in (rules.get("TCP") or {}):
        web = (rules.get("Web") or {}).get(endpoint, {}).get("Handlers") or {}
        if (len(web) != 1 or web.get("/", {}).get("Proxy") != ORIGIN
                or not (rules.get("AllowFunnel") or {}).get(endpoint)):
            raise RuntimeError("Tailscale HTTPS 8443 포트가 이미 사용 중입니다.")
    else:
        tailscale("funnel", "--bg", f"--https={PUBLIC_PORT}", ORIGIN)
        rules = json.loads(tailscale("funnel", "status", "--json"))
        if not (rules.get("AllowFunnel") or {}).get(endpoint):
            raise RuntimeError("Tailscale의 Funnel 승인 화면을 완료한 뒤 다시 시도하세요.")
    return host


class Mouse(ct.Structure):
    _fields_ = [("x", wt.LONG), ("y", wt.LONG), ("data", wt.DWORD), ("flags", wt.DWORD),
                ("time", wt.DWORD), ("extra", ct.c_size_t)]


class Key(ct.Structure):
    _fields_ = [("vk", wt.WORD), ("scan", wt.WORD), ("flags", wt.DWORD),
                ("time", wt.DWORD), ("extra", ct.c_size_t)]


class Payload(ct.Union):
    _fields_ = [("mouse", Mouse), ("key", Key)]


class Input(ct.Structure):
    _fields_ = [("kind", wt.DWORD), ("payload", Payload)]


class DesktopInput:
    def __init__(self):
        self.user = ct.WinDLL("user32", use_last_error=True)
        self.user.OpenInputDesktop.argtypes = (wt.DWORD, wt.BOOL, wt.DWORD)
        self.user.OpenInputDesktop.restype = wt.HANDLE
        self.user.GetUserObjectInformationW.argtypes = (
            wt.HANDLE, ct.c_int, wt.LPVOID, wt.DWORD, ct.POINTER(wt.DWORD))
        self.user.CloseDesktop.argtypes = (wt.HANDLE,)
        self.user.SendInput.argtypes = (wt.UINT, ct.POINTER(Input), ct.c_int)
        self.pressed = False

    def unlocked(self):
        desktop = self.user.OpenInputDesktop(0, False, 1)
        if not desktop:
            return False
        try:
            name = ct.create_unicode_buffer(64)
            return bool(self.user.GetUserObjectInformationW(
                desktop, 2, name, ct.sizeof(name), None) and name.value.casefold() == "default")
        finally:
            self.user.CloseDesktop(desktop)

    def send(self, event):
        self.user.SendInput(1, ct.byref(event), ct.sizeof(Input))

    def mouse(self, flags, x=0, y=0, data=0):
        self.send(Input(0, Payload(mouse=Mouse(x, y, data, flags))))

    def release(self):
        if self.pressed:
            self.mouse(4)
            self.pressed = False

    def input(self, event):
        if not isinstance(event, dict) or not self.unlocked():
            return
        try:
            kind = event["type"]
            if kind in ("down", "move", "up"):
                x, y = event["x"], event["y"]
                if type(x) not in (int, float) or type(y) not in (int, float):
                    return
                if not (0 <= x <= 1 and 0 <= y <= 1):
                    return
                if kind == "up":
                    self.mouse(0x8005, round(x * 65535), round(y * 65535))
                    self.pressed = False
                else:
                    self.mouse(0x8001 | (2 if kind == "down" else 0), round(x * 65535), round(y * 65535))
                    if kind == "down":
                        self.pressed = True
            elif kind == "release":
                self.release()
            elif kind == "scroll" and event["direction"] in (-1, 1):
                self.mouse(0x800, data=120 * event["direction"])
            elif kind == "text" and isinstance(event["text"], str) and len(event["text"]) <= 256:
                encoded = event["text"].encode("utf-16-le")
                for idx in range(0, len(encoded), 2):
                    self.key(0, int.from_bytes(encoded[idx:idx + 2], "little"), 4)
            elif kind == "key":
                key = {"Enter": 13, "Backspace": 8, "Escape": 27, "Tab": 9}.get(event["key"])
                if key:
                    self.key(key, 0, 0)
        except (KeyError, TypeError, ValueError):
            return

    def key(self, vk, scan, flags):
        self.send(Input(1, Payload(key=Key(vk, scan, flags))))
        self.send(Input(1, Payload(key=Key(vk, scan, flags | 2))))



class DesktopServer(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, root, paused, desktop, capture, address=LOCAL):
        self.root = root
        self.paused = paused
        self.desktop = desktop
        self.capture = capture
        self.last_input = 0
        self.last_frame = 0
        self.active_key = None
        self.input_lock = threading.Lock()
        self.capture_lock = threading.Lock()
        self.stream_slot = threading.Lock()
        self.slots = threading.BoundedSemaphore(12)
        super().__init__(address, DesktopRequest)

    def get_request(self):
        connection, address = super().get_request()
        connection.settimeout(2)
        return connection, address

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, address)
        except Exception:
            self.slots.release()
            raise

    def process_request_thread(self, request, address):
        try:
            super().process_request_thread(request, address)
        finally:
            self.slots.release()

    def service_actions(self):
        with self.input_lock:
            self.maintain()

    def key(self):
        try:
            value = (self.root / "desktop-funnel-key").read_text(encoding="ascii")
        except (OSError, UnicodeError):
            return None
        return value if PROOF.fullmatch(value) else None

    def available(self):
        return not self.paused.is_set() and self.desktop.unlocked()

    def maintain(self):
        key = self.key()
        if key != self.active_key or not self.available() or time.monotonic() - self.last_input > 2:
            self.desktop.release()
        self.active_key = key


class DesktopRequest(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def reply(self, status, body=b"", mime="application/octet-stream"):
        self.send_response(status)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body:
            self.wfile.write(body)

    def authorized(self):
        key = self.server.key()
        value = self.headers.get("Authorization", "")
        if not key or not value.isascii() or not hmac.compare_digest(value, "Bearer " + key):
            self.reply(401)
            return None
        if not self.server.available():
            self.reply(423)
            return None
        return key

    def do_GET(self):
        if self.path == "/pulse-desktop/health":
            self.reply(200, b"pulse-funnel-v1")
            return
        stream = self.path == "/pulse-desktop/stream"
        if not stream and self.path != "/pulse-desktop/frame":
            self.reply(404)
            return
        key = self.authorized()
        if not key:
            return
        try:
            if not stream:
                self.frame(key)
            elif self.server.stream_slot.acquire(blocking=False):
                try:
                    self.stream(key)
                finally:
                    self.server.stream_slot.release()
            else:
                self.reply(429)
        except (ConnectionError, TimeoutError):
            pass

    def allowed(self, key):
        return self.server.key() == key and self.server.available()

    def jpeg(self, size, quality):
        image = self.server.capture()
        image.thumbnail(size)
        output = io.BytesIO()
        image.save(output, format="JPEG", quality=quality)
        return output.getvalue()

    def frame(self, key):
        with self.server.capture_lock:
            now = time.monotonic()
            frame = None
            status = 429
            if now - self.server.last_frame >= 0.125:
                self.server.last_frame = now
                try:
                    frame = self.jpeg((1000, 700), 55)
                except (OSError, ValueError):
                    status = 503
        if frame is None:
            self.reply(status)
            return
        if not self.allowed(key):
            self.reply(423)
            return
        (self.server.root / "desktop-connected").touch()
        self.reply(200, frame, "image/jpeg")

    def stream(self, key):
        # Each record contains a big-endian byte count followed by one JPEG.
        # Zero-length records keep an unchanged screen alive without resending it.
        previous = b""
        notice = 0
        last_connected = 0
        while self.allowed(key):
            started = time.monotonic()
            try:
                with self.server.capture_lock:
                    frame = self.jpeg((960, 600), 48)
            except (OSError, ValueError):
                if not previous:
                    self.reply(503)
                return
            if not self.allowed(key):
                if not previous:
                    self.reply(423)
                return
            if not previous:
                self.send_response(200)
                self.send_header("Content-Type", "application/x-pulse-frames")
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
            changed = frame != previous
            if changed or started - notice >= 0.6:
                payload = frame if changed else b""
                self.wfile.write(struct.pack("!I", len(payload)) + payload)
                notice = started
                if changed:
                    previous = frame
            now = time.monotonic()
            if now - last_connected >= 1:
                (self.server.root / "desktop-connected").touch()
                last_connected = now
            # Pace large frames as well as capture frequency. Avoid a backlog of old frames.
            interval = max(1 / 15, len(frame) / 450_000 if changed else 0)
            time.sleep(max(0, started + interval - now))

    def do_POST(self):
        if self.path != "/pulse-desktop/input":
            self.reply(404)
            return
        length = self.headers.get("Content-Length", "")
        if not length.isascii() or not length.isdecimal() or len(length) > 4 or int(length) > 4096:
            self.reply(413)
            return
        key = self.authorized()
        if not key:
            return
        try:
            events = json.loads(self.rfile.read(int(length)))
        except (UnicodeError, ValueError, TimeoutError):
            self.reply(400)
            return
        if not isinstance(events, list) or len(events) > 24 or not all(isinstance(e, dict) for e in events):
            self.reply(400)
            return
        with self.server.input_lock:
            allowed = self.allowed(key)
            if allowed:
                self.server.maintain()
                self.server.last_input = time.monotonic()
                for event in events:
                    self.server.desktop.input(event)
        self.reply(204 if allowed else 423)


def run(root, paused):
    try:
        from PIL import ImageGrab
        with DesktopServer(root, paused, DesktopInput(), ImageGrab.grab) as server:
            server.serve_forever(poll_interval=0.25)
    except (ImportError, OSError):
        (root / "desktop-connected").unlink(missing_ok=True)
