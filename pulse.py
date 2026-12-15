import argparse
import base64
import hmac
import json
import os
import re
import socket
import subprocess
import sys
import time
import urllib.request
from urllib.parse import urlsplit
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

ASSETS = Path(__file__).with_name("app")


class PowerObservation:
    def __init__(self):
        self.transition = None

    def accepted(self, action, now):
        self.transition = (action, now, False)

    def observe(self, online, now):
        if self.transition:
            action, started, disconnected = self.transition
            if online and (disconnected or now - started >= 20):
                self.transition = None
            elif not online:
                self.transition = (action, started, True)
                return {"state": "unknown", "last_request": action}
            else:
                return {"state": "online", "pending": action}
        return {"state": "online" if online else "unknown"}


def magic_packet(mac):
    if not re.fullmatch(r"(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}", mac):
        raise ValueError("Expected a colon-separated MAC address")
    return b"\xff" * 6 + bytes.fromhex(mac.replace(":", "")) * 16


def wake(mac, broadcast):
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        sock.sendto(magic_packet(mac), (broadcast, 9))


def serve(config, role):
    secret = os.environ["PULSE_TOKEN"]
    if len(secret) < 32 or not secret.isascii():
        raise ValueError("PULSE_TOKEN must contain at least 32 ASCII characters")
    auth = "Basic " + base64.b64encode(f"pulse:{secret}".encode()).decode()
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    observation = PowerObservation()
    if role == "bridge":
        endpoint = urlsplit(config["agent"])
        if (endpoint.scheme != "https" or not endpoint.hostname
                or endpoint.username or endpoint.path not in ("", "/")
                or endpoint.query or endpoint.fragment):
            raise ValueError("The Windows agent requires an HTTPS origin")

    def agent(action):
        url = config["agent"].rstrip("/") + "/api/" + action
        method = "GET" if action == "status" else "POST"
        request = urllib.request.Request(url, method=method, headers={
            "Authorization": auth, "X-Pulse-Action": "1"})
        with opener.open(request, timeout=3) as response:
            return json.load(response)

    class Handler(BaseHTTPRequestHandler):
        def reply(self, code, value):
            self.send_data(code, json.dumps(value).encode(), "application/json")

        def send_data(self, code, data, media):
            self.send_response(code)
            self.send_header("Content-Type", media)
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def authorized(self):
            value = self.headers.get("Authorization", "")
            if hmac.compare_digest(value.encode(), auth.encode()):
                return True
            self.send_response(401)
            self.send_header("WWW-Authenticate", 'Basic realm="Pulse"')
            self.send_header("Content-Length", "0")
            self.end_headers()
            return False

        def setup(self):
            self.request.settimeout(5)
            super().setup()

        def do_GET(self):
            assets = {
                "/": ("index.html", "text/html; charset=utf-8"),
                "/manifest.json": ("manifest.json", "application/manifest+json"),
                "/icon.svg": ("icon.svg", "image/svg+xml"),
            }
            if role == "bridge" and self.path in assets:
                if self.path == "/" and not self.authorized():
                    return
                filename, media = assets[self.path]
                return self.send_data(200, (ASSETS / filename).read_bytes(), media)
            if not self.authorized():
                return
            if self.path != "/api/status":
                return self.reply(404, {})
            if role == "windows":
                return self.reply(200, {"state": "online"})
            try:
                online = agent("status").get("state") == "online"
            except (OSError, ValueError):
                online = False
            self.reply(200, observation.observe(online, time.monotonic()))

        def do_POST(self):
            if not self.authorized():
                return
            if self.headers.get("X-Pulse-Action") != "1":
                return self.reply(403, {})
            action = self.path.removeprefix("/api/")
            if self.path != "/api/" + action:
                return self.reply(404, {})
            try:
                if role == "bridge" and action == "wake":
                    wake(config["mac"], config["broadcast"])
                elif role == "bridge" and action in ("sleep", "shutdown"):
                    agent(action)
                    observation.accepted(action, time.monotonic())
                elif role == "windows" and action == "sleep":
                    subprocess.Popen([sys.executable, "-c",
                        "import ctypes,time; time.sleep(2); "
                        "ctypes.WinDLL('powrprof').SetSuspendState(0,0,0)"])
                elif role == "windows" and action == "shutdown":
                    system_root = Path(os.environ["SystemRoot"])
                    subprocess.run(
                        [str(system_root / "System32" / "shutdown.exe"),
                         "/s", "/t", "0"], check=True, timeout=5)
                else:
                    return self.reply(404, {})
            except (OSError, ValueError, subprocess.SubprocessError):
                return self.reply(502, {"accepted": False})
            self.reply(202, {"accepted": True})

    with HTTPServer(("127.0.0.1", config["port"]), Handler) as server:
        server.serve_forever()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("role", choices=["windows", "bridge"])
    parser.add_argument("config", type=Path)
    args = parser.parse_args()
    if args.role == "windows" and os.name != "nt":
        parser.error("Run the Windows agent on the target PC")
    serve(json.loads(args.config.read_text(encoding="utf-8")), args.role)
