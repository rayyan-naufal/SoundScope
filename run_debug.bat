@echo off
title SoundScope [DEBUG]
echo ============================================================
echo   SoundScope - Debug Mode (console output visible)
echo ============================================================
cd /d "%~dp0"
if exist "target\release\soundscope.exe" (
    "target\release\soundscope.exe" %*
    set "EXIT_CODE=%ERRORLEVEL%"
) else if exist "target\debug\soundscope.exe" (
    "target\debug\soundscope.exe" %*
    set "EXIT_CODE=%ERRORLEVEL%"
) else (
    echo [SoundScope] Binary not found. Run: cargo build --release
    set "EXIT_CODE=1"
)
pause
exit /b %EXIT_CODE%
