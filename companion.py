"""Windows companion for the Pulse Android relay."""
import ctypes as ct
from collections import deque
from concurrent.futures import ThreadPoolExecutor
from ctypes import wintypes as wt
import json
import os
from pathlib import Path
import subprocess
import threading
import time
import uuid

ROOT = Path(os.environ.get("LOCALAPPDATA", ".")) / "PulsePower"
REMOTE_SLEEP_QUIET_SECONDS = 30
COMMAND_POLL_SECONDS = 2


class ShutdownPrivilege(ct.Structure):
    _fields_ = [
        ("count", wt.DWORD),
        ("luid_low", wt.DWORD),
        ("luid_high", wt.LONG),
        ("attributes", wt.DWORD),
    ]


def request_shutdown(allow_locked_force=False):
    """Request a local shutdown, using force on a locked PC only when enabled."""
    advapi = ct.WinDLL("advapi32", use_last_error=True)
    kernel = ct.WinDLL("kernel32", use_last_error=True)
    kernel.GetCurrentProcess.restype = wt.HANDLE
    kernel.CloseHandle.argtypes = (wt.HANDLE,)
    advapi.OpenProcessToken.argtypes = (wt.HANDLE, wt.DWORD, ct.POINTER(wt.HANDLE))
    advapi.LookupPrivilegeValueW.argtypes = (wt.LPCWSTR, wt.LPCWSTR, ct.c_void_p)
    advapi.AdjustTokenPrivileges.argtypes = (
        wt.HANDLE, wt.BOOL, ct.POINTER(ShutdownPrivilege), wt.DWORD,
        ct.POINTER(ShutdownPrivilege), ct.POINTER(wt.DWORD),
    )
    advapi.InitiateSystemShutdownExW.argtypes = (
        wt.LPWSTR, wt.LPWSTR, wt.DWORD, wt.BOOL, wt.BOOL, wt.DWORD,
    )

    token = wt.HANDLE()
    token_adjust_privileges_and_query = 0x0020 | 0x0008
    if not advapi.OpenProcessToken(kernel.GetCurrentProcess(), token_adjust_privileges_and_query, ct.byref(token)):
        raise ct.WinError(ct.get_last_error())
    try:
        privilege = ShutdownPrivilege(count=1, attributes=2)  # SE_PRIVILEGE_ENABLED
        luid = ct.byref(privilege, ShutdownPrivilege.luid_low.offset)
        if not advapi.LookupPrivilegeValueW(None, "SeShutdownPrivilege", luid):
            raise ct.WinError(ct.get_last_error())
        previous = ShutdownPrivilege()
        size = wt.DWORD()
        ct.set_last_error(0)
        adjusted = advapi.AdjustTokenPrivileges(token, False, ct.byref(privilege),
                                                ct.sizeof(previous), ct.byref(previous), ct.byref(size))
        error = ct.get_last_error()
        if not adjusted or error:
            raise ct.WinError(error)
        try:
            planned_application_shutdown = 0x80040000
            shutdown = advapi.InitiateSystemShutdownExW
            if not shutdown(None, "Pulse", 0, False, False, planned_application_shutdown):
                error = ct.get_last_error()
                if not allow_locked_force or error != 1271:  # ERROR_MACHINE_LOCKED
                    raise ct.WinError(error)
                if not shutdown(None, "Pulse", 0, True, False, planned_application_shutdown):
                    raise ct.WinError(ct.get_last_error())
        finally:
            advapi.AdjustTokenPrivileges(token, False, ct.byref(previous), 0, None, None)
    finally:
        kernel.CloseHandle(token)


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


def boot_event():
    script = """
        $ErrorActionPreference = 'Stop'
        $boot = Get-WinEvent -FilterHashtable @{
            LogName='System'; ProviderName='Microsoft-Windows-Kernel-Boot'; Id=27
        } -MaxEvents 1
        $type = [int] $boot.Properties[0].Value
        if ($type -in 0,1) {
            $ms = ([DateTimeOffset] $boot.TimeCreated).ToUnixTimeMilliseconds()
            Write-Output "$($boot.RecordId) $ms"
        }
    """
    try:
        result = subprocess.check_output(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
            creationflags=subprocess.CREATE_NO_WINDOW, timeout=8, stderr=subprocess.DEVNULL,
            env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"}).split()
        if len(result) == 2:
            record, occurred_ms = (int(value) for value in result)
            event_id = uuid.uuid5(uuid.NAMESPACE_OID, f"pulse-boot:{record}:{occurred_ms}")
            return "boot", event_id, occurred_ms
    except (OSError, ValueError, subprocess.SubprocessError):
        pass
    return None


def run():
    user = ct.WinDLL("user32", use_last_error=True)
    kernel = ct.WinDLL("kernel32", use_last_error=True)
    kernel.CreateMutexW.restype = wt.HANDLE
    mutex = kernel.CreateMutexW(None, False, "Local\\PulseCompanion")
    if not mutex or ct.get_last_error() == 183:
        return
    from cloud import Cloud, adapter_mac
    with ThreadPoolExecutor(max_workers=1) as startup:
        discovered = startup.submit(adapter_mac)
        key = credentials()
        try:
            mac = discovered.result()
        except (OSError, ValueError, subprocess.SubprocessError):
            mac = None  # Networking may still be starting. The poll loop retries.
    cloud = Cloud(key, ROOT, mac)
    status = PCStatus(ROOT)
    paused = threading.Event()
    refresh = threading.Event()
    power_events = deque(maxlen=256)
    event_lock = threading.Lock()
    report_lock = threading.Lock()
    remote_sleep_until = 0
    power = ct.WinDLL("powrprof")
    power.SetSuspendState.argtypes = (ct.c_ubyte, ct.c_ubyte, ct.c_ubyte)
    power.SetSuspendState.restype = ct.c_ubyte

    def notify(event):
        if event == "online" and not paused.is_set():
            try:
                cloud.prepare_online()
            except (OSError, ValueError, subprocess.SubprocessError):
                with report_lock:
                    if not paused.is_set():
                        status.update(connection="unreachable")
                return False, None
        # An in-flight online heartbeat must finish before the final shutdown report.
        with report_lock:
            if event == "online" and paused.is_set():
                return False, None
            try:
                command = cloud.notify(event)
            except (OSError, ValueError, KeyError, subprocess.SubprocessError):
                status.update(connection="unreachable")
                return False, None
            if event == "online" and paused.is_set():
                return False, None
            status.update(connection=event, reported_at=int(time.time()))
            return True, command

    def queue_boot():
        boot = boot_event()
        if boot is not None:
            with event_lock:
                power_events.append(boot)
            refresh.set()

    def poll():
        nonlocal remote_sleep_until
        retry = 1
        event_retry = 1
        while True:
            refresh.clear()
            online, command = notify("online")
            delay = COMMAND_POLL_SECONDS
            if online and not paused.is_set():
                retry = 1
                with event_lock:
                    event = power_events[0] if power_events else None
                if event is not None and command is None:
                    try:
                        acknowledged = cloud.report_power_event(event)
                    except (OSError, ValueError, KeyError):
                        acknowledged = False
                    if acknowledged:
                        event_retry = 1
                        with event_lock:
                            if power_events and power_events[0] == event:
                                power_events.popleft()
                            if power_events:
                                refresh.set()
                    else:
                        delay = event_retry
                        event_retry = min(event_retry * 2, COMMAND_POLL_SECONDS)
                if command in ("sleep", "shutdown"):
                    status.update(request=command, request_at=int(time.time()))
                try:
                    if command == "sleep":
                        with event_lock:
                            remote_sleep_until = time.monotonic() + REMOTE_SLEEP_QUIET_SECONDS
                        if not power.SetSuspendState(0, 0, 0):
                            with event_lock:
                                remote_sleep_until = 0
                            status.update(event="sleep_failed", event_at=int(time.time()))
                    elif command == "shutdown":
                        request_shutdown(allow_locked_force=(ROOT / "allow-locked-shutdown").is_file())
                except (OSError, subprocess.SubprocessError) as error:
                    if command == "sleep":
                        with event_lock:
                            remote_sleep_until = 0
                    status.update(event=command + "_failed", event_at=int(time.time()),
                                  power_error=getattr(error, "winerror", None))
            elif not paused.is_set():
                delay = retry
                retry = min(retry * 2, COMMAND_POLL_SECONDS)
            refresh.wait(delay)

    callback = ct.WINFUNCTYPE(ct.c_ssize_t, wt.HWND, wt.UINT, wt.WPARAM, wt.LPARAM)
    user.DefWindowProcW.argtypes = callback._argtypes_
    user.DefWindowProcW.restype = ct.c_ssize_t

    @callback
    def proc(hwnd, message, wparam, lparam):
        nonlocal remote_sleep_until
        if message == 0x218:  # WM_POWERBROADCAST
            if wparam == 4:
                paused.set()
                status.update(event="sleep", event_at=int(time.time()))
                notify("sleep")
            elif wparam in (7, 18):
                if wparam == 18:
                    # Windows can report a resume moments after a remote sleep request.
                    with event_lock:
                        if time.monotonic() >= remote_sleep_until:
                            power_events.append(("resume", uuid.uuid4(), time.time_ns() // 1_000_000))
                        remote_sleep_until = 0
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
    from desktop_host import run as run_desktop
    threading.Thread(target=run_desktop, args=(ROOT, paused), daemon=True).start()
    threading.Thread(target=poll, daemon=True).start()
    threading.Thread(target=queue_boot, daemon=True).start()
    msg = wt.MSG()
    while user.GetMessageW(ct.byref(msg), None, 0, 0) > 0:
        user.DispatchMessageW(ct.byref(msg))


if __name__ == "__main__":
    run()
