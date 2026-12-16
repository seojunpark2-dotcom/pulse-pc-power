"""User-level setup for the Windows zip."""
import ctypes
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys

from companion import ROOT, credentials


def powershell(script, data=""):
    return subprocess.check_output(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                                   input=data.encode(), creationflags=subprocess.CREATE_NO_WINDOW,
                                   env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"}).decode().strip()


def provision(reset=False):
    if (ROOT / "secret").exists() and not reset:
        return
    code = "".join(secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(16))
    key = hashlib.sha256(code.encode()).hexdigest()
    for name, value in [("code", code), ("secret", key)]:
        encrypted = powershell("[Console]::In.ReadToEnd() | ConvertTo-SecureString -AsPlainText -Force | ConvertFrom-SecureString", value)
        if not encrypted:
            raise RuntimeError("Windows credential storage unavailable")
        (ROOT / (name + ".new")).write_text(encrypted, encoding="ascii")
    for name in ("code", "secret"):
        (ROOT / (name + ".new")).replace(ROOT / name)


def install(reset=False):
    ROOT.mkdir(parents=True, exist_ok=True)
    src = Path(__file__).resolve().parent
    package = ROOT / "windows-2.0.0"
    package.mkdir(exist_ok=True)
    exe = package / "runtime/pythonw.exe"
    if not exe.exists():
        shutil.copytree(src / "runtime", package / "runtime", dirs_exist_ok=True)
    for item in ["companion.py", "cloud.py"]:
        shutil.copy2(src / item, package / item)
    provision(reset)
    credentials()
    powershell("""$ErrorActionPreference='Stop'
$root = Join-Path $env:LOCALAPPDATA 'PulsePower/windows-2.0.0'
$shortcut = (New-Object -ComObject WScript.Shell).CreateShortcut((Join-Path ([Environment]::GetFolderPath('Startup')) 'Pulse Power.lnk'))
$shortcut.TargetPath = Join-Path $root 'runtime/pythonw.exe'
$shortcut.Arguments = '"' + (Join-Path $root 'companion.py') + '"'
$shortcut.WorkingDirectory = $root
$shortcut.Save()""")
    proc = subprocess.Popen([str(exe), str(package / "companion.py")], cwd=package,
                            creationflags=subprocess.CREATE_NO_WINDOW)
    notice = ""
    try:
        proc.wait(timeout=3)
        notice = "기존 프로그램이 실행 중이거나 시작에 실패했습니다. Windows에서 로그아웃한 뒤 다시 로그인하세요.\n\n"
    except subprocess.TimeoutExpired:
        notice = "PC가 연결될 때까지 잠시 기다려 주세요.\n\n"
    if (ROOT / "code").exists():
        code = powershell("""[Net.NetworkCredential]::new('',(Get-Content "$env:LOCALAPPDATA/PulsePower/code" | ConvertTo-SecureString)).Password""")
        display = "-".join(code[i:i+4] for i in range(0, 16, 4))
        return notice + f"휴대폰에서 Pulse를 열고 이 코드를 입력하세요.\n\n{display}\n\nPC를 제어할 수 있는 코드입니다. 본인 기기에서만 사용하세요."
    return notice + "기존 연결 정보를 유지했습니다. 휴대폰에서 앱을 업데이트하세요. 새 코드는 Reset-Code.cmd로 발급할 수 있습니다."


if __name__ == "__main__":
    try:
        reset = "--reset" in sys.argv
        if reset and ctypes.windll.user32.MessageBoxW(None,
                "새 코드를 발급할까요? 기존 휴대폰 연결은 Windows에 다시 로그인하면 해제됩니다.", "Pulse", 36) != 6:
            sys.exit(0)
        message = install(reset)
    except Exception:
        ctypes.windll.user32.MessageBoxW(None, "설치에 실패했습니다. 압축을 모두 풀고 다시 실행하세요.", "Pulse", 16)
        sys.exit(1)
    ctypes.windll.user32.MessageBoxW(None, message, "Pulse", 64)
