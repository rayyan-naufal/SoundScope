@echo off
cd /d "%~dp0"
if exist "%~dp0target\release\soundscope.exe" (
    start "" wscript.exe //nologo "%~dp0SoundScope.vbs"
) else (
    call "%~dp0run_rust.bat" %*
)
exit
