"""User-level setup for the Windows zip."""
import base64
import ctypes
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import time

from companion import ROOT, credentials
from pairing import publish

PACKAGE = ROOT / "windows-2.4.0"

WOL_PROMPT = """이 Windows PC에서 Pulse의 Wake-on-LAN을 설정해 줘.
먼저 실제 유선 이더넷 랜카드와 매직 패킷 설정, Windows의 깨우기 허용 상태를 읽어서 결과를 알려줘. 여러 랜카드가 있으면 어떤 장치를 설정할지 확인해 줘.
Windows에서 지원하고 변경이 필요한 경우에만 해당 유선 랜카드의 Wake on Magic Packet 및 깨우기 허용을 설정해 줘. 관리자 권한, 랜카드 재시작 또는 Windows 재시작으로 연결이 끊길 수 있으면 실행 전에 알려줘. 적용 후 설정을 다시 읽어 결과를 확인해 줘.
공유기 포트, 방화벽, BIOS는 자동으로 변경하지 말아 줘. Windows 설정과 같은 집 네트워크를 확인했는데도 깨우기에 실패하면 이 PC 모델에 맞는 BIOS/UEFI의 Wake on LAN 또는 Power On By PCI-E 확인 방법을 안내해 줘.
집 Wi-Fi에서 절전 해제와 완전 종료 후 켜기를 별도로 시험할 순서를 알려줘. 실제 작업을 저장하고 물리 전원 버튼으로 복구할 수 있다고 내가 확인하기 전에는 PC를 잠재우거나 끄지 말아 줘. Windows 설정이 켜져 있는 것과 실제로 PC가 깨어난 결과를 구분해 줘."""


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


def show_qr(key):
    import qrcode

    qr = qrcode.QRCode(box_size=1, border=4)
    qr.add_data(publish(key))
    matrix = "\n".join("".join("1" if cell else "0" for cell in row) for row in qr.get_matrix())
    result = powershell("""$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
$rows = [Console]::In.ReadToEnd().Split("`n")
$scale = 8
$side = [int]($rows.Length * $scale)
$form = New-Object Windows.Forms.Form
$form.Text = 'Pulse · PC 연결'
$form.StartPosition = 'CenterScreen'
$form.ClientSize = [Drawing.Size]::new($side+32,$side+120)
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
$label.Text = '휴대폰 또는 공기계의 Pulse에서 스캔하세요. QR은 3분 안에 한 번만 사용할 수 있습니다.'
$label.SetBounds(16,$side+24,$side,48)
$form.Controls.Add($label)
$next = New-Object Windows.Forms.Button
$next.Text = '휴대폰 연결을 마쳤어요 · 다음'
$next.SetBounds(16,$side+74,$side,32)
$next.DialogResult = [Windows.Forms.DialogResult]::OK
$form.Controls.Add($next)
$timer = New-Object Windows.Forms.Timer
$timer.Interval = 175000
$timer.Add_Tick({ $picture.Visible = $false; $label.Text = 'QR이 만료되었어요. 새 QR을 발급하거나 닫으세요.'; $next.Text = '새 QR 발급'; $next.DialogResult = [Windows.Forms.DialogResult]::Retry; $timer.Stop() })
$timer.Start()
$answer = $form.ShowDialog()
if ($answer -eq 'OK') { Write-Output 'next' }
if ($answer -eq 'Retry') { Write-Output 'refresh' }
$timer.Dispose()
$picture.Image.Dispose()
$form.Dispose()
""", matrix)
    return result


def show_wol_prompt():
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
$prompt.Text = ([System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String([Console]::In.ReadToEnd())))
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
$done.Text = '다음 · PC 상태 보기'
$done.DialogResult = 'OK'
$form.Controls.Add($done)
try { [void]$form.ShowDialog() } finally { $form.Dispose() }
""", base64.b64encode(WOL_PROMPT.encode("utf-8")).decode("ascii"))


def show_status():
    directory = Path(__file__).parent
    dashboard = "\n".join((directory / name).read_text(encoding="utf-8") for name in ("wol.ps1", "dashboard.ps1"))
    subprocess.Popen(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", dashboard],
                     creationflags=subprocess.CREATE_NO_WINDOW,
                     env={k:v for k,v in os.environ.items() if k.upper() != "PSMODULEPATH"})


def pairing_step(key):
    for attempt in range(2):
        try:
            step = show_qr(key)
            while step == "refresh":
                step = show_qr(key)
            return step
        except (OSError, subprocess.SubprocessError, ValueError, KeyError):
            if attempt == 0:
                time.sleep(2)
            else:
                return None


def install(reset=False, status_only=False):
    ROOT.mkdir(parents=True, exist_ok=True)
    src = Path(__file__).resolve().parent
    package = PACKAGE
    package.mkdir(exist_ok=True)
    exe = package / "runtime/pythonw.exe"
    if not exe.exists():
        shutil.copytree(src / "runtime", package / "runtime", dirs_exist_ok=True)
    for item in ("companion.py", "cloud.py", "pairing.py", "setup_windows.py", "dashboard.ps1", "wol.ps1"):
        shutil.copy2(src / item, package / item)
    provision(reset)
    key = credentials()
    powershell("""$ErrorActionPreference='Stop'
$root = Join-Path $env:LOCALAPPDATA 'PulsePower/windows-2.4.0'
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
$status.Save()""")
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
    if status_only:
        show_status()
        return notice.strip() if exited else None
    if reset and exited:
        return notice.strip()
    step = pairing_step(key)
    if step is None:
        return notice + "QR을 열지 못했습니다. 인터넷을 확인한 뒤 Pulse.cmd를 다시 실행하세요."
    if step == "next":
        try:
            show_wol_prompt()
        except (OSError, subprocess.SubprocessError):
            show_status()
            return notice + "WOL 프롬프트를 열 수 없었습니다. PC 전원 상태 창에서 WOL 설정을 확인할 수 있습니다."
        show_status()
    return notice.strip() if exited else None


if __name__ == "__main__":
    try:
        if "--status" in sys.argv:
            show_status()
            sys.exit(0)
        reset = "--reset" in sys.argv
        if reset and ctypes.windll.user32.MessageBoxW(None,
                "새 코드를 발급할까요? 기존 휴대폰 연결은 Windows에 다시 로그인하면 해제됩니다.", "Pulse", 36) != 6:
            sys.exit(0)
        message = install(reset, status_only="--install-status" in sys.argv)
    except Exception:
        ctypes.windll.user32.MessageBoxW(None, "설치에 실패했습니다. 압축을 모두 풀고 다시 실행하세요.", "Pulse", 16)
        sys.exit(1)
    if message:
        ctypes.windll.user32.MessageBoxW(None, message, "Pulse", 64)
