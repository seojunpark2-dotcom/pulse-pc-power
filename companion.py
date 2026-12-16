"""Windows companion for the Pulse Android relay."""
import ctypes as ct
from ctypes import wintypes as wt
import json
import os
from pathlib import Path
import subprocess
import threading
import time

ROOT = Path(os.environ.get("LOCALAPPDATA", ".")) / "PulsePower"


class PCStatus:
    """Local status for the Windows window. Contains no pairing credentials."""

    def __init__(self, root):
        self.path = root / "pc-status.json"
        self.lock = threading.Lock()
        self.fields = {}
        try:
            previous = json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            previous = None
        if isinstance(previous, dict):
            self.fields.update(request=previous.get("request"), request_at=previous.get("request_at"))
        self.update(connection="connecting", event="start", event_at=int(time.time()))

    def update(self, **fields):
        with self.lock:
            self.fields.update(fields)
            temporary = self.path.with_suffix(".new")
            try:
                temporary.write_text(json.dumps(self.fields), encoding="utf-8")
                temporary.replace(self.path)
            except OSError:
                return  # The next update retries the snapshot. Power handling stays available.


def credentials():
    script = """[Net.NetworkCredential]::new('',(Get-Content "$env:LOCALAPPDATA/PulsePower/secret" | ConvertTo-SecureString)).Password"""
    key = subprocess.check_output(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                                  env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"},
                                  creationflags=subprocess.CREATE_NO_WINDOW).strip()
    if len(key) != 64:
        raise ValueError("Pair Pulse first")
    return key


def run():
    user = ct.WinDLL("user32", use_last_error=True)
    kernel = ct.WinDLL("kernel32", use_last_error=True)
    kernel.CreateMutexW.restype = wt.HANDLE
    mutex = kernel.CreateMutexW(None, False, "Local\\PulseCompanion")
    if not mutex or ct.get_last_error() == 183:
        return
    from cloud import Cloud
    key = credentials()
    cloud = Cloud(key, ROOT)
    status = PCStatus(ROOT)
    paused = threading.Event()
    refresh = threading.Event()
    power = ct.WinDLL("powrprof")
    power.SetSuspendState.argtypes = (ct.c_ubyte, ct.c_ubyte, ct.c_ubyte)
    power.SetSuspendState.restype = ct.c_ubyte

    def notify(event):
        if event == "online" and paused.is_set():
            return
        try:
            command = cloud.notify(event)
        except (OSError, ValueError, KeyError, subprocess.SubprocessError):
            status.update(connection="unreachable")
            return None
        if event == "online" and paused.is_set():
            return None
        status.update(connection=event, reported_at=int(time.time()))
        return command

    def poll():
        while True:
            refresh.clear()
            command = notify("online")
            if not paused.is_set():
                if command in ("sleep", "shutdown"):
                    status.update(request=command, request_at=int(time.time()))
                try:
                    if command == "sleep" and not power.SetSuspendState(0, 0, 0):
                        status.update(event="sleep_failed", event_at=int(time.time()))
                    elif command == "shutdown":
                        subprocess.run([str(Path(os.environ["SystemRoot"]) / "System32/shutdown.exe"),
                                        "/s", "/t", "0"], check=True)
                except (OSError, subprocess.SubprocessError):
                    status.update(event=command + "_failed", event_at=int(time.time()))
            refresh.wait(7)

    callback = ct.WINFUNCTYPE(ct.c_ssize_t, wt.HWND, wt.UINT, wt.WPARAM, wt.LPARAM)
    user.DefWindowProcW.argtypes = callback._argtypes_
    user.DefWindowProcW.restype = ct.c_ssize_t

    @callback
    def proc(hwnd, message, wparam, lparam):
        if message == 0x218:  # WM_POWERBROADCAST
            if wparam == 4:
                paused.set()
                status.update(event="sleep", event_at=int(time.time()))
                notify("sleep")
            elif wparam in (7, 18):
                paused.clear()
                status.update(event="resume", event_at=int(time.time()))
                refresh.set()
            return 1
        if message == 0x16 and wparam and not (lparam & 0x80000000):  # WM_ENDSESSION, excluding logoff
            paused.set()
            status.update(event="shutdown", event_at=int(time.time()))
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
