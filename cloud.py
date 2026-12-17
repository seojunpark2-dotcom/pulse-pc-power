"""Device-scoped Pulse transport. Only the derived mailbox token leaves the device."""
import base64
import hmac
import json
import os
import subprocess
import time
import urllib.request

RPC_ROOT = "https://jtqnaiegfrahylubqqix.supabase.co/rest/v1/rpc/"
PUBLISHABLE = "sb_publishable_3K9NJuCd4RFEvvMhpsNUkA_64JgA9VX"


def sign(key, value):
    return base64.b64encode(hmac.digest(key, value.encode("ascii"), "sha256")).decode()


def rpc(key, op, payload="", timeout=5):
    return request("pulse", dict(token=sign(key, "pulse-v2"), op=op, payload=payload), timeout)


def request(function, data, timeout=5):
    body = json.dumps(data).encode()
    req = urllib.request.Request(RPC_ROOT + function, data=body, headers={
        "apikey": PUBLISHABLE, "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as response:
        return json.loads(response.read(1024))


def adapter_mac():
    script = """$nic = Get-NetAdapter -Physical | Where-Object Status -eq Up |
        Sort-Object { $_.PhysicalMediaType -ne '802.3' } | Select-Object -First 1
        $nic.MacAddress.Replace('-','')"""
    raw = subprocess.check_output(["powershell.exe", "-NoProfile", "-Command", script],
        env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"},
        creationflags=subprocess.CREATE_NO_WINDOW, timeout=10).strip()
    mac = bytes.fromhex(raw.decode())
    if len(mac) != 6:
        raise ValueError("No network adapter")
    return mac


def target(key, mac=None):
    if mac is None:
        mac = adapter_mac()
    mask = hmac.digest(key, b"mac", "sha256")
    return bytes(a ^ b for a, b in zip(mac, mask)).hex()


def verify(key, message, now, used):
    parts = message.split(":")
    if len(parts) != 4 or parts[0] not in ("sleep", "shutdown"):
        return None
    action, timestamp, nonce, tag = parts
    if not timestamp.isdecimal() or abs(now - int(timestamp)) > 35 or nonce in used:
        return None
    if not hmac.compare_digest(sign(key, ":".join(parts[:3])), tag):
        return None
    used.add(nonce)
    return action


class Cloud:
    def __init__(self, key, root, mac=None):
        self.key = key
        self.root = root
        self.target = target(key, mac) if mac is not None else None
        self.used = set()

    def report_power_event(self, event):
        kind, event_id, occurred_ms = event
        result = request("pulse_power_event", dict(token=sign(self.key, "pulse-v2"),
            event_id=str(event_id), kind=kind, occurred_ms=occurred_ms), timeout=1.2)["result"]
        return result in ("ok", "expired", "clock")

    def prepare_online(self):
        if self.target is None:
            self.target = target(self.key)

    def notify(self, event):
        if event != "online":
            rpc(self.key, event, timeout=1.2)
            return None
        self.prepare_online()
        result = rpc(self.key, "online", self.target)["result"]
        if result == "none":
            return None
        journal = self.root / "recent-commands"
        history = journal.read_text().splitlines()[-63:] if journal.exists() else []
        self.used = set(history)
        action = verify(self.key, result, time.time(), self.used)
        if action:
            tmp = journal.with_suffix(".new")
            tmp.write_text("\n".join(history + [result.split(":")[2]]) + "\n")
            tmp.replace(journal)
        return action
