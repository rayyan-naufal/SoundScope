use std::env;
use std::fs;
use std::path::{Path, PathBuf};

fn copy_webview2_loader() {
    if env::var("CARGO_CFG_TARGET_OS").as_deref() != Ok("windows") {
        return;
    }
    if env::var("CARGO_FEATURE_DESKTOP").is_err() {
        return;
    }

    let arch_dir = match env::var("CARGO_CFG_TARGET_ARCH").as_deref() {
        Ok("x86_64") | Ok("arm64ec") => "x64",
        Ok("x86") => "x86",
        Ok("aarch64") => "arm64",
        _ => return,
    };

    let Ok(out_dir_str) = env::var("OUT_DIR") else {
        return;
    };
    let out_dir = PathBuf::from(out_dir_str);

    // OUT_DIR = <target>/<profile>/build/<pkg>-<hash>/out
    let Some(build_dir) = out_dir.ancestors().nth(2) else {
        return;
    };
    let Some(profile_dir) = out_dir.ancestors().nth(3) else {
        return;
    };

    let dst = profile_dir.join("WebView2Loader.dll");
    let mut best_src: Option<(std::time::SystemTime, PathBuf)> = None;

    if let Ok(entries) = fs::read_dir(build_dir) {
        for entry in entries.flatten() {
            let name = entry.file_name();
            let name_str = name.to_string_lossy();
            if !name_str.starts_with("webview2-com-sys-") {
                continue;
            }
            let candidate = entry.path().join("out").join(arch_dir).join("WebView2Loader.dll");
            if candidate.is_file() {
                let mtime = fs::metadata(&candidate)
                    .and_then(|m| m.modified())
                    .unwrap_or(std::time::SystemTime::UNIX_EPOCH);
                if best_src.as_ref().map(|(t, _)| mtime >= *t).unwrap_or(true) {
                    best_src = Some((mtime, candidate));
                }
            }
        }
    }

    if let Some((_, src)) = best_src {
        let needs_copy = !dst.is_file()
            || !files_match_size(&src, &dst);
        if needs_copy {
            if let Err(e) = fs::copy(&src, &dst) {
                println!(
                    "cargo:warning=Failed to copy WebView2Loader.dll from {} to {}: {}",
                    src.display(),
                    dst.display(),
                    e
                );
            }
        }
    } else {
        println!(
            "cargo:warning=Could not locate WebView2Loader.dll for {} under {}",
            arch_dir,
            build_dir.display()
        );
    }
}

fn files_match_size(a: &Path, b: &Path) -> bool {
    match (fs::metadata(a), fs::metadata(b)) {
        (Ok(ma), Ok(mb)) => ma.len() == mb.len(),
        _ => false,
    }
}

fn main() {
    println!("cargo:rerun-if-changed=build.rs");
    copy_webview2_loader();
}
