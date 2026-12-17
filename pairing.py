"""Create short-lived QR invitations without sharing the command key with Pulse Cloud."""

import base64
import hashlib
import hmac
import secrets

from cloud import request, sign


def invitation(key, secret=None):
    secret = secrets.token_bytes(32) if secret is None else secret
    mask = hmac.digest(secret, b"pulse-pair-mask-v1", "sha256")
    encrypted = bytes(a ^ b for a, b in zip(bytes.fromhex(key.decode("ascii")), mask, strict=True))
    tag = hmac.digest(secret, b"pulse-pair-tag-v1:" + encrypted, "sha256")
    payload = {
        "ticket": hashlib.sha256(secret).hexdigest(),
        "mailbox": sign(key, "pulse-v2"),
        "sealed_key": (encrypted + tag).hex(),
    }
    qr = "pulse-pair:1:" + base64.urlsafe_b64encode(secret).decode("ascii").rstrip("=")
    return qr, payload


def publish(key):
    qr, payload = invitation(key)
    if request("pulse_pair_create", payload)["result"] != "created":
        raise OSError("PC is not registered with Pulse")
    return qr


def confirmed(key):
    return request("pulse_pair_status", {"mailbox": sign(key, "pulse-v2")}).get("confirmed") is True
