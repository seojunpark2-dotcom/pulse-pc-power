"""Bundle the local CPython 3.14 runtime without site packages or user files."""
import sys
import zipfile
from pathlib import Path

root = Path(sys.base_prefix)
if sys.version_info[:2] != (3, 14) or sys.platform != "win32":
    raise RuntimeError("Build on Windows with CPython 3.14")
with zipfile.ZipFile(sys.argv[1], "w", compression=zipfile.ZIP_DEFLATED) as package:
    for name in ("Pulse.cmd", "Reset-Code.cmd", "setup_windows.py", "companion.py", "cloud.py"):
        package.write(name)
    for name in ("python.exe", "pythonw.exe", "python314.dll", "python3.dll", "LICENSE.txt",
                 "vcruntime140.dll", "vcruntime140_1.dll"):
        package.write(root/name, "runtime/"+name)
    for name in ("_socket.pyd", "_ssl.pyd", "_hashlib.pyd", "_ctypes.pyd", "select.pyd",
                 "libssl-3.dll", "libcrypto-3.dll", "libffi-8.dll", "unicodedata.pyd",
                 "_bz2.pyd", "_lzma.pyd", "_decimal.pyd", "zlib1.dll", "pyexpat.pyd"):
        package.write(root/"DLLs"/name, "runtime/DLLs/"+name)
    for path in (root/"Lib").rglob("*.py"):
        relative = path.relative_to(root)
        if relative.parts[1] not in ("site-packages", "test", "idlelib", "tkinter", "ensurepip"):
            package.write(path, "runtime/"+relative.as_posix())
    package.writestr("runtime/python314._pth", ".\nLib\nDLLs\n..\n")
