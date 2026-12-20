Set fso = CreateObject("Scripting.FileSystemObject")
Set WshShell = CreateObject("WScript.Shell")
strDir = fso.GetParentFolderName(WScript.ScriptFullName)
WshShell.CurrentDirectory = strDir

releaseExe = strDir & "\target\release\soundscope.exe"
If fso.FileExists(releaseExe) Then
    WshShell.Run """" & releaseExe & """", 0, False
Else
    WshShell.Run """" & strDir & "\run_rust.bat""", 1, False
End If

Set WshShell = Nothing
Set fso = Nothing
