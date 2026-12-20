#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

#[cfg(feature = "desktop")]
mod desktop;

use soundscope::api::{create_router, AppState, CoverCache};
use soundscope::config::load_settings;
use soundscope::database::{
    backup_db_once, create_pool, enrich_library_metadata, get_db_path, init_db,
    resolve_library_scope, DbPool,
};
use std::env;
use std::net::{SocketAddr, TcpListener};
use std::sync::{Arc, Mutex};
use tracing::{error, info, warn};
use tracing_subscriber::{layer::SubscriberExt, util::SubscriberInitExt};

#[cfg(not(debug_assertions))]
const MAX_LOG_BYTES: u64 = 1_048_576; // 1 MiB cap before truncating on startup

fn find_available_port(preferred: u16, max_tries: u16) -> Option<u16> {
    for offset in 0..max_tries {
        let p = preferred.checked_add(offset)?;
        if let Ok(listener) = TcpListener::bind(("127.0.0.1", p)) {
            drop(listener);
            return Some(p);
        }
    }
    None
}

fn init_logging() {
    let filter = tracing_subscriber::EnvFilter::try_from_default_env()
        .unwrap_or_else(|_| "soundscope=info,tower_http=info".into());

    #[cfg(not(debug_assertions))]
    {
        let log_path = soundscope::config::get_data_dir().join("soundscope.log");
        let should_truncate = std::fs::metadata(&log_path)
            .map(|m| m.len() > MAX_LOG_BYTES)
            .unwrap_or(false);
        let file_res = if should_truncate {
            std::fs::OpenOptions::new()
                .create(true)
                .write(true)
                .truncate(true)
                .open(&log_path)
        } else {
            std::fs::OpenOptions::new()
                .create(true)
                .append(true)
                .open(&log_path)
        };

        if let Ok(file) = file_res {
            let file_mutex = Mutex::new(file);
            tracing_subscriber::registry()
                .with(filter)
                .with(
                    tracing_subscriber::fmt::layer()
                        .with_ansi(false)
                        .with_writer(move || {
                            file_mutex
                                .lock()
                                .unwrap_or_else(|e| e.into_inner())
                                .try_clone()
                                .expect("Failed to clone log file handle")
                        }),
                )
                .init();
            return;
        }
    }

    tracing_subscriber::registry()
        .with(filter)
        .with(tracing_subscriber::fmt::layer())
        .init();
}

fn checkpoint_wal(pool: &DbPool) {
    match pool.get() {
        Ok(conn) => {
            if let Err(e) = conn.execute_batch("PRAGMA wal_checkpoint(TRUNCATE);") {
                warn!("WAL checkpoint warning: {}", e);
            } else {
                info!("SQLite WAL checkpoint (TRUNCATE) completed cleanly");
            }
        }
        Err(e) => warn!("Could not acquire DB connection for WAL checkpoint: {}", e),
    }
}

#[cfg(not(feature = "desktop"))]
fn open_browser_fallback(url: &str) {
    let trimmed = url.trim();
    if !(trimmed.starts_with("http://") || trimmed.starts_with("https://"))
        || trimmed.chars().any(|c| c.is_control())
    {
        warn!("Blocked opening invalid external URL: {}", trimmed);
        return;
    }

    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        // Use rundll32 url.dll,FileProtocolHandler to avoid cmd.exe parsing '&', '^', '%' in URLs.
        let _ = std::process::Command::new("rundll32.exe")
            .args(["url.dll,FileProtocolHandler", trimmed])
            .creation_flags(0x0800_0000)
            .spawn();
    }
    #[cfg(target_os = "macos")]
    {
        let _ = std::process::Command::new("open").arg(trimmed).spawn();
    }
    #[cfg(target_os = "linux")]
    {
        let _ = std::process::Command::new("xdg-open").arg(trimmed).spawn();
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    init_logging();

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
        info!(
            "Port {} is busy, using port {} instead.",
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
    let checkpoint_pool = pool.clone();

    let runtime = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()?;

    // Fast offline enrichment (mood/tempo + tech tags) for the active available library
    runtime.block_on(async {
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
    });

    let cover_cache = Arc::new(Mutex::new(CoverCache::new(600)));

    let state = AppState {
        pool,
        cover_cache,
        auto_sync_metadata: true,
    };

    let app = create_router(state);
    let addr = SocketAddr::from(([127, 0, 0, 1], port));
    let listener = runtime.block_on(tokio::net::TcpListener::bind(addr))?;
    let url = format!("http://127.0.0.1:{}", port);

    info!("============================================================");
    info!("  SoundScope v3 — High-Performance Rust Audio Engine");
    info!("  Server running at: {}", url);
    info!("============================================================");

    let should_launch_window = !is_server_mode || is_app_mode;

    if should_launch_window {
        let (shutdown_tx, shutdown_rx) = tokio::sync::oneshot::channel::<()>();
        let server_url = url.clone();
        let server_thread = std::thread::spawn(move || {
            runtime.block_on(async move {
                info!("SoundScope listening on {}", addr);
                let res = axum::serve(listener, app)
                    .with_graceful_shutdown(async move {
                        let _ = shutdown_rx.await;
                    })
                    .await;
                if let Err(e) = res {
                    error!("Axum server error on {}: {}", server_url, e);
                }
            });
            drop(runtime);
        });

        #[cfg(feature = "desktop")]
        {
            match desktop::run_native_window(&url, &settings.theme) {
                Ok(()) => {
                    info!("Window closed; shutting down SoundScope server...");
                    let _ = shutdown_tx.send(());
                    let _ = server_thread.join();
                    checkpoint_wal(&checkpoint_pool);
                }
                Err(e) => {
                    error!("Native WebView2 shell failed: {}. Falling back to default browser.", e);
                    desktop::open_in_default_browser(&url);
                    // Keep shutdown sender alive so the fallback browser session stays connected.
                    let _keep_alive = shutdown_tx;
                    let _ = server_thread.join();
                    checkpoint_wal(&checkpoint_pool);
                }
            }
        }

        #[cfg(not(feature = "desktop"))]
        {
            open_browser_fallback(&url);
            let _keep_alive = shutdown_tx;
            let _ = server_thread.join();
            checkpoint_wal(&checkpoint_pool);
        }
    } else {
        info!("Running in headless/server mode on {}", addr);
        runtime.block_on(async move {
            let res = axum::serve(listener, app)
                .with_graceful_shutdown(async {
                    let _ = tokio::signal::ctrl_c().await;
                    info!("Received Ctrl+C; shutting down gracefully...");
                })
                .await;
            if let Err(e) = res {
                error!("Axum server error: {}", e);
            }
        });
        drop(runtime);
        checkpoint_wal(&checkpoint_pool);
    }

    Ok(())
}
