@echo off
title SoundScope (Rust Native)
cd /d "%~dp0"

if exist "target\release\soundscope.exe" (
    "target\release\soundscope.exe" %*
) else if exist "target\debug\soundscope.exe" (
    "target\debug\soundscope.exe" %*
) else (
    echo [SoundScope] Binary not found. Building release binary...
    cargo build --release
    if %ERRORLEVEL% equ 0 (
        "target\release\soundscope.exe" %*
    ) else (
        set "BUILD_ERR=%ERRORLEVEL%"
        echo [SoundScope] Build failed.
        pause
        exit /b %BUILD_ERR%
    )
)
