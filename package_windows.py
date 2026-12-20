"""Bundle CPython and Pulse's Windows dependencies without user files."""
import sys
import zipfile
from pathlib import Path
from hashlib import sha256
from subprocess import run
from tempfile import TemporaryDirectory

root = Path(sys.base_prefix)
if sys.version_info[:2] != (3, 14) or sys.platform != "win32":
    raise RuntimeError("Build on Windows with CPython 3.14")
with TemporaryDirectory() as deps, zipfile.ZipFile(sys.argv[1], "w", compression=zipfile.ZIP_DEFLATED) as package:
    run([sys.executable, "-m", "pip", "download", "--no-deps", "--only-binary=:all:",
         "--dest", deps, "qrcode==8.2"], check=True)
    wheel = Path(deps) / "qrcode-8.2-py3-none-any.whl"
    if sha256(wheel.read_bytes()).hexdigest() != "16e64e0716c14960108e85d853062c9e8bba5ca8252c0b4d0231b9df4060ff4f":
        raise RuntimeError("QR dependency checksum mismatch")
    with zipfile.ZipFile(wheel) as dependency:
        for name in dependency.namelist():
            package.writestr("runtime/Lib/" + name, dependency.read(name))
    site = Path(deps) / "site"
    run([sys.executable, "-m", "pip", "install", "--only-binary=:all:", "--target", str(site),
         "Pillow==12.2.0"], check=True)
    for path in site.rglob("*"):
        if path.is_file() and "__pycache__" not in path.parts and path.relative_to(site).parts[0] != "bin":
            package.write(path, "runtime/Lib/site-packages/" + path.relative_to(site).as_posix())
    for name in ("Pulse.cmd", "Reset-Code.cmd", "setup_windows.py", "companion.py", "cloud.py", "pairing.py", "dashboard.ps1", "wol.ps1", "desktop_host.py"):
        package.write(name)
    for name in ("python.exe", "pythonw.exe", "python314.dll", "python3.dll", "LICENSE.txt",
                 "vcruntime140.dll", "vcruntime140_1.dll"):
        package.write(root/name, "runtime/"+name)
    for name in ("_socket.pyd", "_ssl.pyd", "_hashlib.pyd", "_ctypes.pyd", "select.pyd",
                 "libssl-3.dll", "libcrypto-3.dll", "libffi-8.dll", "unicodedata.pyd",
                 "_bz2.pyd", "_lzma.pyd", "_decimal.pyd", "zlib1.dll", "pyexpat.pyd",
                 "_asyncio.pyd", "_overlapped.pyd", "_queue.pyd", "_uuid.pyd", "_multiprocessing.pyd"):
        package.write(root/"DLLs"/name, "runtime/DLLs/"+name)
    for path in (root/"Lib").rglob("*.py"):
        relative = path.relative_to(root)
        if relative.parts[1] not in ("site-packages", "test", "idlelib", "tkinter", "ensurepip"):
            package.write(path, "runtime/"+relative.as_posix())
    package.writestr("runtime/python314._pth", ".\nLib\nLib/site-packages\nDLLs\n..\n")
