Set oWS = CreateObject("WScript.Shell")
Set fso = CreateObject("Scripting.FileSystemObject")
rootDir = fso.GetParentFolderName(fso.GetParentFolderName(WScript.ScriptFullName))
vbsPath = rootDir & "\SoundScope.vbs"
releaseExe = rootDir & "\target\release\soundscope.exe"
iconPath = rootDir & "\icon.ico"

If Not fso.FileExists(vbsPath) Then
    WScript.Echo "Error: Rust launcher not found at " & vbsPath
    WScript.Quit 1
End If

If Not fso.FileExists(releaseExe) Then
    WScript.Echo "Warning: " & releaseExe & " not built yet; SoundScope.vbs will fall back to run_rust.bat."
End If

' 1. Shortcut in the root directory
folderLnk = rootDir & "\SoundScope.lnk"
Set oLink = oWS.CreateShortcut(folderLnk)
oLink.TargetPath = "wscript.exe"
oLink.Arguments = "//nologo """ & vbsPath & """"
oLink.WorkingDirectory = rootDir
oLink.IconLocation = iconPath & ", 0"
oLink.Description = "SoundScope - Audiophile Music Player & AI Studio (Rust)"
oLink.Save

' 2. Shortcut on the user's Desktop
desktopDir = oWS.SpecialFolders("Desktop")
If fso.FolderExists(desktopDir) Then
    desktopLnk = desktopDir & "\SoundScope.lnk"
    Set oLink2 = oWS.CreateShortcut(desktopLnk)
    oLink2.TargetPath = "wscript.exe"
    oLink2.Arguments = "//nologo """ & vbsPath & """"
    oLink2.WorkingDirectory = rootDir
    oLink2.IconLocation = iconPath & ", 0"
    oLink2.Description = "SoundScope - Audiophile Music Player & AI Studio (Rust)"
    oLink2.Save
End If

WScript.Echo "Shortcuts successfully created!"
