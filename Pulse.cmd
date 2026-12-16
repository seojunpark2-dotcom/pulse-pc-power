@echo off
cd /d "%~dp0"
"%~dp0runtime\python.exe" "%~dp0setup_windows.py"
if errorlevel 1 pause
