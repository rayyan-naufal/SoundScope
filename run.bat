@echo off
cd /d "%~dp0"
if not "%~1"=="" (
    if exist "%~dp0target\release\soundscope.exe" (
        "%~dp0target\release\soundscope.exe" %*
        exit /b %ERRORLEVEL%
    ) else (
        call "%~dp0run_rust.bat" %*
        exit /b %ERRORLEVEL%
    )
)
if exist "%~dp0target\release\soundscope.exe" if exist "%~dp0SoundScope.vbs" (
    start "" wscript.exe //nologo "%~dp0SoundScope.vbs"
    exit /b 0
)
call "%~dp0run_rust.bat"
exit /b %ERRORLEVEL%
