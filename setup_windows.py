"""User-level setup for the Windows zip."""
import base64
import ctypes
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import time

from companion import ROOT, credentials
from cloud import PUBLISHABLE, RPC_ROOT, sign
from pairing import confirmed, publish

PACKAGE = ROOT / "windows-3.2.3"

WOL_PROMPT = """이 Windows PC에서 Pulse의 Wake-on-LAN을 설정해 줘.
먼저 실제 유선 이더넷 랜카드와 매직 패킷 설정, Windows의 깨우기 허용 상태를 읽어서 결과를 알려줘. 여러 랜카드가 있으면 어떤 장치를 설정할지 확인해 줘.
Windows에서 지원하고 변경이 필요한 경우에만 해당 유선 랜카드의 Wake on Magic Packet 및 깨우기 허용을 설정해 줘. 관리자 권한, 랜카드 재시작 또는 Windows 재시작으로 연결이 끊길 수 있으면 실행 전에 알려줘. 적용 후 설정을 다시 읽어 결과를 확인해 줘.
공유기 포트, 방화벽, BIOS는 자동으로 변경하지 말아 줘. Windows 설정과 같은 집 네트워크를 확인했는데도 깨우기에 실패하면 이 PC 모델에 맞는 BIOS/UEFI의 Wake on LAN 또는 Power On By PCI-E 확인 방법을 안내해 줘.
집 Wi-Fi에서 절전 해제와 완전 종료 후 켜기를 별도로 시험할 순서를 알려줘. 실제 작업을 저장하고 물리 전원 버튼으로 복구할 수 있다고 내가 확인하기 전에는 PC를 잠재우거나 끄지 말아 줘. Windows 설정이 켜져 있는 것과 실제로 PC가 깨어난 결과를 구분해 줘.
외부에서 깨울 때는 Windows Pulse 상태 창에서 앱 연결 QR을 열고 집 공기계에 같은 PC를 등록한 뒤, 공기계에서 이 기기를 집 중계기로 사용을 켜도록 안내해 줘."""


def powershell(script, data=""):
    return subprocess.check_output(["powershell.exe", "-NoProfile", "-STA", "-NonInteractive", "-Command", script],
                                   input=data.encode(), creationflags=subprocess.CREATE_NO_WINDOW,
                                   env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"}).decode().strip()


def provision(reset=False):
    if (ROOT / "secret").exists() and not reset:
        return
    encrypted = powershell("[Console]::In.ReadToEnd() | ConvertTo-SecureString -AsPlainText -Force | ConvertFrom-SecureString", secrets.token_hex(32))
    if not encrypted:
        raise RuntimeError("Windows credential storage unavailable")
    temporary = ROOT / "secret.new"
    temporary.write_text(encrypted, encoding="ascii")
    temporary.replace(ROOT / "secret")


def show_qr(key, reconnect=False):
    import qrcode

    code = publish(key)
    desktop_status = ROOT / "desktop-funnel-status"
    desktop_setup = False
    try:
        from desktop_host import authorize, desktop_dns
        host = desktop_dns()
        proof = authorize(ROOT, rotate=False)
        desktop = f"pulse-funnel:{host}:{proof}"
        code += f"|{desktop}|{sign(key, 'pulse-funnel-pair-v1:' + desktop)}"
        desktop_status.write_text("원격 조종 연결을 준비하는 중입니다.", encoding="utf-8")
        subprocess.Popen([sys.executable, __file__, "--prepare-funnel"],
                         creationflags=subprocess.CREATE_NO_WINDOW)
        desktop_setup = True
    except (OSError, RuntimeError, ValueError):
        pass
    qr = qrcode.QRCode(box_size=1, border=4)
    qr.add_data(code)
    matrix = "\n".join("".join("1" if cell else "0" for cell in row) for row in qr.get_matrix())
    payload = {"matrix": matrix, "reconnect": reconnect, "desktop": desktop_setup,
               "desktopStatus": str(desktop_status)}
    if not reconnect:
        payload.update(url=RPC_ROOT + "pulse_pair_status", api=PUBLISHABLE, mailbox=sign(key, "pulse-v2"))
    result = powershell("""$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
$inputData = [Console]::In.ReadToEnd() | ConvertFrom-Json
$rows = $inputData.matrix.Split("`n")
$scale = 8
$side = [int]($rows.Length * $scale)
$form = New-Object Windows.Forms.Form
$form.Text = 'Pulse · 앱 연결 QR'
$form.StartPosition = 'CenterScreen'
$form.ClientSize = [Drawing.Size]::new($side+32,$side+90)
$form.FormBorderStyle = 'FixedDialog'
$form.MaximizeBox = $false
$picture = New-Object Windows.Forms.PictureBox
$picture.SetBounds(16,16,$side,$side)
$picture.Image = [Drawing.Bitmap]::new($side,$side)
$graphics = [Drawing.Graphics]::FromImage($picture.Image)
$graphics.Clear([Drawing.Color]::White)
for ($y=0; $y -lt $rows.Length; $y++) {
  for ($x=0; $x -lt $rows.Length; $x++) {
    if ($rows[$y][$x] -eq '1') {
      $graphics.FillRectangle([Drawing.Brushes]::Black,[int]($x*$scale),[int]($y*$scale),$scale,$scale)
    }
  }
}
$graphics.Dispose()
$form.Controls.Add($picture)
$label = New-Object Windows.Forms.Label
$label.Text = if ($inputData.desktop) {
    '휴대폰 Pulse에서 앱 연결 QR을 스캔하세요. 원격 조종도 함께 등록됩니다.'
} else { '휴대폰 Pulse에서 QR을 스캔하세요. 원격 조종을 등록하려면 PC에서 Tailscale에 로그인하세요.' }
$label.SetBounds(16,$side+24,$side,48)
$form.Controls.Add($label)
$clock = [Diagnostics.Stopwatch]::StartNew()
$body = @{mailbox=$inputData.mailbox} | ConvertTo-Json -Compress
$timer = New-Object Windows.Forms.Timer
$timer.Interval = 2500
$timer.Add_Tick({
    if ($inputData.desktop -and (Test-Path -LiteralPath $inputData.desktopStatus)) {
        $status = Get-Content -LiteralPath $inputData.desktopStatus -Raw -Encoding UTF8
        if ($status) { $label.Text = $status }
    }
    if (!$inputData.reconnect) {
        try {
            $reply = Invoke-RestMethod -Uri $inputData.url -Method Post -Headers @{apikey=$inputData.api} -ContentType 'application/json' -Body $body -TimeoutSec 3
            if ($reply.confirmed -eq $true) { $form.DialogResult = 'OK'; return }
        } catch { $label.Text = '서버 연결을 확인하고 있습니다. QR을 이 화면에서 다시 확인할 수 있어요.' }
    }
    if ($clock.Elapsed.TotalSeconds -ge 170) { $form.DialogResult = 'Retry' }
})
$timer.Start()
$answer = $form.ShowDialog()
if ($answer -eq 'OK') { Write-Output 'next' }
if ($answer -eq 'Retry') { Write-Output 'refresh' }
$timer.Dispose()
$picture.Image.Dispose()
$form.Dispose()
""", json.dumps(payload))
    return result


def show_wol_prompt(reopened=False):
    powershell("""$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Windows.Forms
$form = New-Object Windows.Forms.Form
$form.Text = 'Pulse - WOL 설정 도움말'
$form.StartPosition = 'CenterScreen'
$form.ClientSize = [Drawing.Size]::new(680,480)
$form.Font = [Drawing.Font]::new('Malgun Gothic',10)
$summary = New-Object Windows.Forms.Label
$summary.Text = '프롬프트를 복사해 이 PC의 Codex 또는 Claude Code에 붙여넣으세요.'
$summary.SetBounds(16,14,648,40)
$form.Controls.Add($summary)
$prompt = New-Object Windows.Forms.TextBox
$prompt.SetBounds(16,56,648,355)
$prompt.Multiline = $true
$prompt.ReadOnly = $true
$prompt.ScrollBars = 'Vertical'
$payload = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String([Console]::In.ReadToEnd())) | ConvertFrom-Json
$prompt.Text = $payload.prompt
$form.Controls.Add($prompt)
$copy = New-Object Windows.Forms.Button
$copy.SetBounds(16,426,210,34)
$copy.Text = '프롬프트 복사'
$copy.Add_Click({
    try { [Windows.Forms.Clipboard]::SetText($prompt.Text); $copy.Text = '복사 완료' }
    catch { $prompt.Focus(); $prompt.SelectAll(); $copy.Text = 'Ctrl+C로 복사' }
})
$form.Controls.Add($copy)
$done = New-Object Windows.Forms.Button
$done.SetBounds(464,426,200,34)
$done.Text = if ($payload.reopened) { '닫기' } else { '다음 · PC 상태 보기' }
$done.DialogResult = 'OK'
$form.Controls.Add($done)
try { [void]$form.ShowDialog() } finally { $form.Dispose() }
""", base64.b64encode(json.dumps({"prompt": WOL_PROMPT, "reopened": reopened}).encode("utf-8")).decode("ascii"))


def show_status():
    directory = Path(__file__).parent
    dashboard = (directory / "dashboard.ps1").read_text(encoding="utf-8")
    env = {k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"}
    env["PULSE_SETUP_DIRECTORY"] = str(PACKAGE)
    subprocess.Popen(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", dashboard],
                     creationflags=subprocess.CREATE_NO_WINDOW, env=env)


def pairing_step(key, reconnect=False):
    for attempt in range(2):
        try:
            while reconnect or not confirmed(key):
                step = show_qr(key, reconnect=True) if reconnect else show_qr(key)
                if step != "refresh":
                    return step
            return "next"
        except (OSError, subprocess.SubprocessError, ValueError, KeyError):
            if attempt == 0:
                time.sleep(2)
            else:
                return None


def install(reset=False):
    ROOT.mkdir(parents=True, exist_ok=True)
    src = Path(__file__).resolve().parent
    package = PACKAGE
    package.mkdir(exist_ok=True)
    exe = package / "runtime/pythonw.exe"
    if not exe.exists() or not (package / "runtime/Lib/site-packages/PIL").is_dir():
        shutil.copytree(src / "runtime", package / "runtime", dirs_exist_ok=True)
    for item in ("companion.py", "cloud.py", "pairing.py", "setup_windows.py", "dashboard.ps1", "wol.ps1", "desktop_host.py"):
        shutil.copy2(src / item, package / item)
    if reset:
        (ROOT / "desktop-enabled").unlink(missing_ok=True)
        (ROOT / "desktop-funnel-key").unlink(missing_ok=True)
    provision(reset)
    key = credentials()
    powershell("""$ErrorActionPreference='Stop'
$root = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String([Console]::In.ReadToEnd()))
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Startup')) 'Pulse Power.lnk'))
$shortcut.TargetPath = Join-Path $root 'runtime/pythonw.exe'
$shortcut.Arguments = '"' + (Join-Path $root 'companion.py') + '"'
$shortcut.WorkingDirectory = $root
$shortcut.Save()
$status = $shell.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Programs')) 'Pulse PC 전원.lnk'))
$status.TargetPath = Join-Path $root 'runtime/pythonw.exe'
$status.Arguments = '"' + (Join-Path $root 'setup_windows.py') + '" --status'
$status.WorkingDirectory = $root
$status.Save()""", base64.b64encode(str(package).encode("utf-8")).decode("ascii"))
    proc = subprocess.Popen([str(exe), str(package / "companion.py")], cwd=package,
                            creationflags=subprocess.CREATE_NO_WINDOW)
    notice = ""
    exited = False
    try:
        proc.wait(timeout=3)
        exited = True
        notice = "기존 프로그램이 실행 중이거나 시작에 실패했습니다. Windows에서 로그아웃한 뒤 다시 로그인하세요.\n\n"
    except subprocess.TimeoutExpired:
        notice = "PC가 연결될 때까지 잠시 기다려 주세요.\n\n"
    if reset and exited:
        return notice.strip()
    return open_pulse(key, notice if exited else "")


def open_pulse(key, notice=""):
    try:
        already_connected = confirmed(key)
    except (OSError, ValueError):
        already_connected = False
    if already_connected:
        show_status()
        return notice.strip() or None
    step = pairing_step(key)
    if step is None:
        return notice + "QR을 열지 못했습니다. 인터넷을 확인한 뒤 Pulse.cmd를 다시 실행하세요."
    if step == "next":
        try:
            show_wol_prompt()
        except (OSError, subprocess.SubprocessError):
            show_status()
            return notice + "WOL 프롬프트를 열 수 없었습니다. PC 연결은 완료되었습니다."
        show_status()
    return notice.strip() or None


def reconnect_qr():
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.CreateMutexW.restype = ctypes.c_void_p
    kernel.CloseHandle.argtypes = [ctypes.c_void_p]
    mutex = kernel.CreateMutexW(None, False, "Local\\PulseReconnectQR")
    exists = ctypes.get_last_error() == 183
    if not mutex:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        if not exists and pairing_step(credentials(), reconnect=True) is None:
            ctypes.windll.user32.MessageBoxW(None, "새 QR을 발급하지 못했습니다. PC가 온라인인지 확인하세요.", "Pulse", 48)
    finally:
        kernel.CloseHandle(mutex)


if __name__ == "__main__":
    try:
        if "--desktop-worker" in sys.argv:
            from desktop_host import run
            import threading
            run(ROOT, threading.Event())
            sys.exit(0)
        if "--prepare-funnel" in sys.argv:
            from desktop_host import check_origin, funnel_host
            try:
                try:
                    check_origin()
                except RuntimeError:
                    subprocess.Popen([sys.executable, __file__, "--desktop-worker"],
                                     creationflags=subprocess.CREATE_NO_WINDOW)
                    for _ in range(5):
                        try:
                            check_origin()
                            break
                        except RuntimeError:
                            time.sleep(0.4)
                funnel_host()
                message = "앱 연결 QR을 한 번 스캔하면 전원 제어와 원격 조종이 함께 등록됩니다."
            except (OSError, ValueError, RuntimeError) as error:
                message = "앱 연결 QR은 스캔할 수 있습니다. 원격 조종: " + str(error)
            (ROOT / "desktop-funnel-status").write_text(message, encoding="utf-8")
            sys.exit(0)
        if "--wol-prompt" in sys.argv:
            show_wol_prompt(reopened=True)
            sys.exit(0)
        if "--reconnect-qr" in sys.argv:
            reconnect_qr()
            sys.exit(0)
        if "--status" in sys.argv:
            status_message = open_pulse(credentials())
            if status_message:
                ctypes.windll.user32.MessageBoxW(None, status_message, "Pulse", 48)
            sys.exit(0)
        reset = "--reset" in sys.argv
        if reset and ctypes.windll.user32.MessageBoxW(None,
                "새 코드를 발급할까요? 기존 휴대폰 연결은 Windows에 다시 로그인하면 해제됩니다.", "Pulse", 36) != 6:
            sys.exit(0)
        message = install(reset)
    except Exception:
        ctypes.windll.user32.MessageBoxW(None, "설치에 실패했습니다. 압축을 모두 풀고 다시 실행하세요.", "Pulse", 16)
        sys.exit(1)
    if message:
        ctypes.windll.user32.MessageBoxW(None, message, "Pulse", 64)
