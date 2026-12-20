Set fso = CreateObject("Scripting.FileSystemObject")
Set WshShell = CreateObject("WScript.Shell")
strDir = fso.GetParentFolderName(WScript.ScriptFullName)
WshShell.CurrentDirectory = strDir

argStr = ""
For i = 0 To WScript.Arguments.Count - 1
    arg = Replace(WScript.Arguments(i), """", "\""")
    If arg = "" Or InStr(arg, " ") > 0 Or InStr(arg, vbTab) > 0 Then
        argStr = argStr & " """ & arg & """"
    Else
        argStr = argStr & " " & arg
    End If
Next

releaseExe = strDir & "\target\release\soundscope.exe"
fallbackBat = strDir & "\run_rust.bat"

If fso.FileExists(releaseExe) Then
    WshShell.Run """" & releaseExe & """" & argStr, 0, False
ElseIf fso.FileExists(fallbackBat) Then
    WshShell.Run """" & fallbackBat & """" & argStr, 1, False
Else
    WScript.Echo "SoundScope launcher error: neither " & releaseExe & " nor " & fallbackBat & " was found."
    WScript.Quit 1
End If

Set WshShell = Nothing
Set fso = Nothing
