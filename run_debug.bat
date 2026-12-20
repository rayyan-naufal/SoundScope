@echo off
title SoundScope [DEBUG]
echo ============================================================
echo   SoundScope - Debug Mode (console output visible)
echo ============================================================
cd /d "%~dp0"
if exist "target\release\soundscope.exe" (
    "target\release\soundscope.exe" %*
) else if exist "target\debug\soundscope.exe" (
    "target\debug\soundscope.exe" %*
) else (
    echo [SoundScope] Binary not found. Run: cargo build --release
)
pause
