use std::path::Path;
use std::process::Command;

pub fn browse_folder(initial_dir: Option<&str>) -> Option<String> {
    let init = initial_dir
        .filter(|d| Path::new(d).exists())
        .map(|s| s.to_string())
        .or_else(|| {
            dirs::audio_dir()
                .filter(|p| p.exists())
                .map(|p| p.to_string_lossy().to_string())
        })
        .unwrap_or_default();

    #[cfg(target_os = "windows")]
    {
        use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
        use base64::Engine as _;

        let escaped_init = init.replace('\'', "''");
        let ps_script = format!(
            "Add-Type -AssemblyName System.Windows.Forms; \
             $owner = New-Object System.Windows.Forms.Form; \
             $owner.TopMost = $true; \
             $owner.StartPosition = [System.Windows.Forms.FormStartPosition]::Manual; \
             $owner.Location = New-Object System.Drawing.Point(-32000, -32000); \
             $owner.Size = New-Object System.Drawing.Size(1, 1); \
             $owner.ShowInTaskbar = $false; \
             $dlg = New-Object System.Windows.Forms.FolderBrowserDialog; \
             $dlg.Description = 'Pilih Folder Musik (SoundScope)'; \
             if (Test-Path -LiteralPath '{0}') {{ $dlg.SelectedPath = '{0}' }}; \
             try {{ \
                 $owner.Show(); \
                 $owner.Activate(); \
                 if ($dlg.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) {{ \
                     [Console]::OutputEncoding = [System.Text.Encoding]::UTF8; \
                     Write-Output $dlg.SelectedPath \
                 }} \
             }} finally {{ \
                 $dlg.Dispose(); \
                 $owner.Close(); \
                 $owner.Dispose() \
             }}",
            escaped_init
        );

        let utf16: Vec<u8> = ps_script.encode_utf16().flat_map(|u| u.to_le_bytes()).collect();
        let encoded_cmd = BASE64_STANDARD.encode(&utf16);

        let mut cmd = Command::new("powershell");
        cmd.args(["-NoProfile", "-NonInteractive", "-EncodedCommand", &encoded_cmd]);
        #[cfg(target_os = "windows")]
        {
            use std::os::windows::process::CommandExt;
            cmd.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
        }
        let output = cmd.output().ok()?;

        if output.status.success() {
            let out_str = String::from_utf8_lossy(&output.stdout).trim().to_string();
            if !out_str.is_empty() && Path::new(&out_str).exists() {
                return Some(out_str);
            }
        }
    }

    None
}
