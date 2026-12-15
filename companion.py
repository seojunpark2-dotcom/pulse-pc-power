"""Windows companion for the Pulse Android relay."""
import base64
import ctypes as ct
from ctypes import wintypes as wt
import hmac
import os
from pathlib import Path
import secrets
import socket
import subprocess
import threading
import time

ROOT = Path(os.environ.get("LOCALAPPDATA", ".")) / "PulsePower"


def credentials():
    host = (ROOT / "relay").read_text().strip()
    script = """[Net.NetworkCredential]::new('',(Get-Content "$env:LOCALAPPDATA/PulsePower/secret" | ConvertTo-SecureString)).Password"""
    key = subprocess.check_output(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                                  env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"},
                                  creationflags=subprocess.CREATE_NO_WINDOW).strip()
    if len(key) != 64:
        raise ValueError("Pair Pulse first")
    return host, key


def exchange(host, key, action):
    def sign(text):
        return base64.b64encode(hmac.digest(key, text.encode("ascii"), "sha256")).decode()

    with socket.create_connection((host, 38761), timeout=0.6) as sock, sock.makefile("rb") as reader:
        challenge = reader.readline(64).decode("ascii").strip()
        if len(challenge) != 36:
            raise ValueError("Invalid challenge")
        nonce = challenge + ":" + secrets.token_hex(16)
        message = nonce + " " + action
        sock.sendall(f"{message} {sign(message)}\n".encode("ascii"))
        value, signature = reader.readline(160).decode("ascii").strip().split()
        if not hmac.compare_digest(signature, sign(f"reply {nonce} {value}")):
            raise ValueError("Invalid signature")
        return value


def run():
    user = ct.WinDLL("user32", use_last_error=True)
    kernel = ct.WinDLL("kernel32", use_last_error=True)
    kernel.CreateMutexW.restype = wt.HANDLE
    mutex = kernel.CreateMutexW(None, False, "Local\\PulseCompanion")
    if not mutex or ct.get_last_error() == 183:
        return
    host, key = credentials()
    lock = threading.Lock()
    paused = threading.Event()
    power = ct.WinDLL("powrprof")

    def notify(event):
        with lock:
            if event == "online" and paused.is_set():
                return
            try:
                return exchange(host, key, "pc." + event)
            except (OSError, ValueError):
                return None

    def poll():
        while True:
            command = notify("online")
            if not paused.is_set():
                if command == "sleep":
                    power.SetSuspendState(0, 0, 0)
                elif command == "shutdown":
                    subprocess.run([str(Path(os.environ["SystemRoot"]) / "System32/shutdown.exe"),
                                    "/s", "/t", "0"], check=False)
            time.sleep(3)

    callback = ct.WINFUNCTYPE(ct.c_ssize_t, wt.HWND, wt.UINT, wt.WPARAM, wt.LPARAM)
    user.DefWindowProcW.argtypes = callback._argtypes_
    user.DefWindowProcW.restype = ct.c_ssize_t

    @callback
    def proc(hwnd, message, wparam, lparam):
        if message == 0x218:  # WM_POWERBROADCAST
            if wparam == 4:
                paused.set()
                notify("sleep")
            elif wparam in (7, 18):
                paused.clear()
            return 1
        if message == 0x16 and wparam and not (lparam & 0x80000000):  # WM_ENDSESSION, excluding logoff
            paused.set()
            notify("shutdown")
        return user.DefWindowProcW(hwnd, message, wparam, lparam)

    class WindowClass(ct.Structure):
        _fields_ = [("style", wt.UINT), ("proc", callback), ("clsExtra", ct.c_int),
                    ("wndExtra", ct.c_int), ("instance", wt.HANDLE), ("icon", wt.HANDLE),
                    ("cursor", wt.HANDLE), ("brush", wt.HANDLE), ("menu", wt.LPCWSTR),
                    ("name", wt.LPCWSTR)]

    kernel.GetModuleHandleW.restype = wt.HANDLE
    wc = WindowClass(proc=proc, instance=kernel.GetModuleHandleW(None), name="PulsePowerEvents")
    if not user.RegisterClassW(ct.byref(wc)):
        raise ct.WinError(ct.get_last_error())
    user.CreateWindowExW.restype = wt.HWND
    window = user.CreateWindowExW(0, wc.name, "Pulse Power", 0, 0, 0, 0, 0, None, None,
                                  ct.c_void_p(wc.instance), None)
    if not window:
        raise ct.WinError(ct.get_last_error())
    threading.Thread(target=poll, daemon=True).start()
    msg = wt.MSG()
    while user.GetMessageW(ct.byref(msg), None, 0, 0) > 0:
        user.DispatchMessageW(ct.byref(msg))


if __name__ == "__main__":
    run()
