use soundscope::api::{create_router, AppState, CoverCache};
use soundscope::config::load_settings;
use soundscope::database::{
    backup_db_once, create_pool, enrich_library_metadata, get_db_path, init_db,
    resolve_library_scope,
};
use std::env;
use std::net::{SocketAddr, TcpListener};
use std::path::PathBuf;
use std::process::Command;
use std::sync::{Arc, Mutex};
use tracing::{info, warn};
use tracing_subscriber::{layer::SubscriberExt, util::SubscriberInitExt};

fn find_available_port(preferred: u16, max_tries: u16) -> Option<u16> {
    for offset in 0..max_tries {
        let p = preferred + offset;
        if let Ok(listener) = TcpListener::bind(("127.0.0.1", p)) {
            drop(listener);
            return Some(p);
        }
    }
    None
}

fn find_edge_binary() -> Option<PathBuf> {
    let mut candidates = Vec::new();

    if let Ok(prog_files_x86) = env::var("ProgramFiles(x86)") {
        candidates.push(PathBuf::from(prog_files_x86).join(r"Microsoft\Edge\Application\msedge.exe"));
    }
    if let Ok(prog_files) = env::var("ProgramFiles") {
        candidates.push(PathBuf::from(prog_files).join(r"Microsoft\Edge\Application\msedge.exe"));
    }
    if let Ok(local_app_data) = env::var("LOCALAPPDATA") {
        candidates.push(PathBuf::from(local_app_data).join(r"Microsoft\Edge\Application\msedge.exe"));
    }
    if let Ok(prog_files) = env::var("ProgramFiles") {
        candidates.push(PathBuf::from(prog_files).join(r"Google\Chrome\Application\chrome.exe"));
    }
    if let Ok(prog_files_x86) = env::var("ProgramFiles(x86)") {
        candidates.push(PathBuf::from(prog_files_x86).join(r"Google\Chrome\Application\chrome.exe"));
    }

    for c in candidates {
        if c.exists() {
            return Some(c);
        }
    }
    None
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    tracing_subscriber::registry()
        .with(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "soundscope=info,tower_http=info".into()),
        )
        .with(tracing_subscriber::fmt::layer())
        .init();

    let args: Vec<String> = env::args().collect();
    let is_app_mode = args.iter().any(|a| a == "--app");
    let is_server_mode = args.iter().any(|a| a == "--server" || a == "--headless");

    let settings = load_settings();
    let mut preferred_port = settings.port;

    for i in 0..args.len() {
        if args[i] == "--port" && i + 1 < args.len() {
            if let Ok(p) = args[i + 1].parse::<u16>() {
                preferred_port = p;
            }
        }
    }

    let port = find_available_port(preferred_port, 10).ok_or_else(|| {
        format!(
            "Could not find an available port near {}.",
            preferred_port
        )
    })?;

    if port != preferred_port {
        println!(
            "[SoundScope] Port {} is busy, using port {} instead.",
            preferred_port, port
        );
    }

    let db_path = get_db_path();
    // Safe one-time backup BEFORE any v3 migration runs
    match backup_db_once(&db_path) {
        Ok(Some(bp)) => info!("Database pre-v3 backup verified at {}", bp.display()),
        Ok(None) => {}
        Err(e) => warn!("Could not create pre-v3 DB backup: {}", e),
    }

    let pool = create_pool(&db_path);
    init_db(&pool)?;

    // Fast offline enrichment (mood/tempo + tech tags) for the active available library
    if let Ok(Some(active_root)) = resolve_library_scope(&pool, None, None) {
        let enrich_pool = pool.clone();
        let enrich_root = active_root.clone();
        match tokio::task::spawn_blocking(move || {
            enrich_library_metadata(&enrich_pool, Some(&enrich_root))
        })
        .await
        {
            Ok(Ok((mood_cnt, tech_cnt))) if mood_cnt > 0 || tech_cnt > 0 => {
                info!(
                    "Enriched active library '{}': {} mood/tempo, {} audio tech metadata",
                    active_root, mood_cnt, tech_cnt
                );
            }
            Ok(Err(e)) => warn!("Active library enrichment warning: {}", e),
            _ => {}
        }
    }

    let cover_cache = Arc::new(Mutex::new(CoverCache::new(600)));

    let state = AppState {
        pool,
        cover_cache,
        auto_sync_metadata: true,
    };

    let app = create_router(state);

    let addr = SocketAddr::from(([127, 0, 0, 1], port));
    let listener = tokio::net::TcpListener::bind(addr).await?;

    println!("============================================================");
    println!("  SoundScope v3 — High-Performance Rust Audio Engine");
    println!("  Server running at: http://127.0.0.1:{}", port);
    println!("============================================================");

    let should_launch_window = !is_server_mode || is_app_mode;

    if should_launch_window {
        if let Some(browser_exe) = find_edge_binary() {
            let user_data_dir = env::temp_dir().join("soundscope-rust-profile");
            let url = format!("http://127.0.0.1:{}", port);

            let mut cmd = Command::new(&browser_exe);
            cmd.arg(format!("--app={}", url))
                .arg("--window-size=1440,900")
                .arg(format!("--user-data-dir={}", user_data_dir.display()))
                .arg("--no-first-run")
                .arg("--no-default-browser-check")
                .arg("--disable-background-mode");

            let browser_name = browser_exe
                .file_name()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_else(|| "browser".to_string());

            println!(
                "[SoundScope] Launching native window via {}...",
                browser_name
            );

            std::thread::spawn(move || {
                let _ = cmd.status();
            });
        } else {
            let url = format!("http://127.0.0.1:{}", port);
            println!("[SoundScope] Opening default browser at {}...", url);
            #[cfg(target_os = "windows")]
            let _ = Command::new("cmd").args(["/C", "start", "", &url]).spawn();
            #[cfg(target_os = "macos")]
            let _ = Command::new("open").arg(&url).spawn();
            #[cfg(target_os = "linux")]
            let _ = Command::new("xdg-open").arg(&url).spawn();
        }
    }

    info!("SoundScope listening on {}", addr);
    axum::serve(listener, app).await?;

    Ok(())
}
