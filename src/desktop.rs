use std::env;
use std::fs;
use std::path::PathBuf;
use std::process::Command;
use tao::dpi::LogicalSize;
use tao::event::{Event, WindowEvent};
use tao::event_loop::{ControlFlow, EventLoopBuilder};
use tao::platform::run_return::EventLoopExtRunReturn;
#[cfg(target_os = "windows")]
use tao::platform::windows::WindowBuilderExtWindows;
use tao::window::{Icon, WindowBuilder};
use tracing::{info, warn};
#[cfg(target_os = "windows")]
use wry::WebViewBuilderExtWindows;
use wry::{Theme, WebContext, WebView, WebViewBuilder};

const EMBEDDED_ICON_ICO: &[u8] = include_bytes!("../icon.ico");

const INIT_SCRIPT: &str = r#"(function () {
  window.__SOUNDSCOPE_NATIVE__ = true;
  if (typeof window.__SOUNDSCOPE_MAXIMIZED__ !== "boolean") {
    window.__SOUNDSCOPE_MAXIMIZED__ = false;
  }
  window.__SOUNDSCOPE_IPC__ = function (msg) {
    try {
      if (window.ipc && typeof window.ipc.postMessage === "function") {
        window.ipc.postMessage(String(msg));
        return true;
      }
    } catch (_) {}
    return false;
  };
  function markNativeRoot() {
    if (document.documentElement) {
      document.documentElement.dataset.native = "true";
    }
  }
  if (document.documentElement) {
    markNativeRoot();
  } else {
    document.addEventListener("DOMContentLoaded", markNativeRoot, { once: true });
  }
})();"#;

#[derive(Debug, Clone)]
enum UserEvent {
    Drag,
    Minimize,
    ToggleMaximize,
    Close,
    QueryState,
    SetTheme(String),
}

fn load_window_icon() -> Option<Icon> {
    let mut candidates = Vec::new();
    if let Ok(exe) = env::current_exe() {
        let mut dir = exe.parent().map(PathBuf::from);
        for _ in 0..4 {
            if let Some(d) = dir {
                candidates.push(d.join("icon.ico"));
                candidates.push(d.join("static").join("favicon.ico"));
                dir = d.parent().map(PathBuf::from);
            } else {
                break;
            }
        }
    }
    if let Ok(cwd) = env::current_dir() {
        candidates.push(cwd.join("icon.ico"));
        candidates.push(cwd.join("static").join("favicon.ico"));
    }

    for path in candidates {
        if path.is_file() {
            if let Ok(bytes) = fs::read(&path) {
                if let Some(icon) = decode_ico_bytes(&bytes) {
                    info!("Loaded window icon from {}", path.display());
                    return Some(icon);
                }
            }
        }
    }

    if let Some(icon) = decode_ico_bytes(EMBEDDED_ICON_ICO) {
        info!("Loaded embedded window icon");
        return Some(icon);
    }

    warn!("Could not decode window icon");
    None
}

fn decode_ico_bytes(bytes: &[u8]) -> Option<Icon> {
    let img = image::load_from_memory_with_format(bytes, image::ImageFormat::Ico)
        .ok()
        .or_else(|| image::load_from_memory(bytes).ok())?;
    let rgba = img.to_rgba8();
    let (width, height) = rgba.dimensions();
    Icon::from_rgba(rgba.into_raw(), width, height).ok()
}

fn resolve_webview_data_dir() -> PathBuf {
    let base = dirs::data_local_dir()
        .unwrap_or_else(env::temp_dir)
        .join("SoundScope")
        .join("webview");
    if let Err(e) = fs::create_dir_all(&base) {
        warn!("Could not create WebView2 data dir {}: {}", base.display(), e);
    }
    base
}

fn theme_visuals(theme: &str) -> (Theme, (u8, u8, u8, u8)) {
    match theme.trim().to_ascii_lowercase().as_str() {
        "light" => (Theme::Light, (246, 244, 239, 255)), // --bg-canvas #F6F4EF
        "oled" => (Theme::Dark, (0, 0, 0, 255)),          // --bg-canvas #000000
        _ => (Theme::Dark, (10, 9, 8, 255)),              // --bg-app #0A0908
    }
}

fn emit_window_state(webview: &WebView, is_maximized: bool) {
    let flag = if is_maximized { "true" } else { "false" };
    let script = format!(
        "window.__SOUNDSCOPE_MAXIMIZED__ = {flag}; \
         if (document.documentElement) {{ document.documentElement.dataset.maximized = '{flag}'; }} \
         window.dispatchEvent(new CustomEvent('ss-window-state', {{ detail: {{ isMaximized: {flag} }} }}));"
    );
    let _ = webview.evaluate_script(&script);
}

pub fn open_in_default_browser(url: &str) {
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
        let mut cmd = Command::new("rundll32.exe");
        cmd.args(["url.dll,FileProtocolHandler", trimmed])
            .creation_flags(0x0800_0000); // CREATE_NO_WINDOW
        let _ = cmd.spawn();
    }
    #[cfg(target_os = "macos")]
    {
        let _ = Command::new("open").arg(trimmed).spawn();
    }
    #[cfg(target_os = "linux")]
    {
        let _ = Command::new("xdg-open").arg(trimmed).spawn();
    }
}

/// Opens the frameless native WebView2 desktop window on the main thread and
/// blocks until the user closes it. Returns `Err` if window or WebView2 init fails.
pub fn run_native_window(url: &str, theme: &str) -> Result<(), String> {
    let mut event_loop = EventLoopBuilder::<UserEvent>::with_user_event().build();
    let proxy = event_loop.create_proxy();

    let icon = load_window_icon();
    let mut wb = WindowBuilder::new()
        .with_title("SoundScope")
        .with_inner_size(LogicalSize::new(1440.0, 900.0))
        .with_min_inner_size(LogicalSize::new(960.0, 640.0))
        .with_decorations(false)
        .with_resizable(true)
        .with_window_icon(icon);

    #[cfg(target_os = "windows")]
    {
        wb = wb.with_undecorated_shadow(true);
    }

    let window = wb
        .build(&event_loop)
        .map_err(|e| format!("Failed to create native window: {}", e))?;

    let data_dir = resolve_webview_data_dir();
    info!("WebView2 profile dir: {}", data_dir.display());
    let mut web_context = WebContext::new(Some(data_dir));
    let (webview_theme, bg_color) = theme_visuals(theme);

    let mut builder = WebViewBuilder::new_with_web_context(&mut web_context)
        .with_url(url)
        .with_devtools(cfg!(debug_assertions))
        .with_clipboard(true)
        .with_autoplay(true)
        .with_hotkeys_zoom(false)
        .with_general_autofill_enabled(false)
        .with_background_color(bg_color)
        .with_initialization_script_for_main_only(INIT_SCRIPT, true)
        .with_new_window_req_handler(|target_url, _features| {
            open_in_default_browser(&target_url);
            wry::NewWindowResponse::Deny
        })
        .with_ipc_handler(move |req| {
            let msg = req.body().trim();
            let ev = match msg {
                "window:drag" => Some(UserEvent::Drag),
                "window:minimize" => Some(UserEvent::Minimize),
                "window:toggle_maximize" => Some(UserEvent::ToggleMaximize),
                "window:close" => Some(UserEvent::Close),
                "window:query_state" => Some(UserEvent::QueryState),
                other => other
                    .strip_prefix("theme:")
                    .filter(|t| matches!(*t, "obsidian" | "oled" | "light"))
                    .map(|t| UserEvent::SetTheme(t.to_string())),
            };
            if let Some(ev) = ev {
                let _ = proxy.send_event(ev);
            }
        });

    #[cfg(target_os = "windows")]
    {
        // Keep WebView2 default context menus enabled so native Cut/Copy/Paste still works
        // inside <input>, <textarea>, and [contenteditable="true"]. Our global JS contextmenu
        // listener prevents default everywhere else and renders Spotify-style menus.
        builder = builder
            .with_default_context_menus(true)
            .with_browser_accelerator_keys(cfg!(debug_assertions))
            .with_theme(webview_theme);
    }

    let webview = builder
        .build(&window)
        .map_err(|e| format!("Failed to initialize WebView2: {}", e))?;

    let mut last_maximized = window.is_maximized();
    emit_window_state(&webview, last_maximized);

    info!("Native SoundScope window opened for {}", url);

    let exit_code = event_loop.run_return(move |event, _target, control_flow| {
        *control_flow = ControlFlow::Wait;

        match event {
            Event::UserEvent(user_event) => match user_event {
                UserEvent::Drag => {
                    if let Err(e) = window.drag_window() {
                        warn!("drag_window failed: {}", e);
                    }
                }
                UserEvent::Minimize => {
                    window.set_minimized(true);
                }
                UserEvent::ToggleMaximize => {
                    let next = !window.is_maximized();
                    window.set_maximized(next);
                    last_maximized = next;
                    emit_window_state(&webview, next);
                }
                UserEvent::Close => {
                    *control_flow = ControlFlow::Exit;
                }
                UserEvent::QueryState => {
                    let cur = window.is_maximized();
                    last_maximized = cur;
                    emit_window_state(&webview, cur);
                }
                UserEvent::SetTheme(name) => {
                    let (_wv_theme, bg) = theme_visuals(&name);
                    if let Err(e) = webview.set_background_color(bg) {
                        warn!("set_background_color failed for theme {}: {}", name, e);
                    }
                }
            },
            Event::WindowEvent { event, .. } => match event {
                WindowEvent::CloseRequested => {
                    *control_flow = ControlFlow::Exit;
                }
                WindowEvent::Resized(_) | WindowEvent::ScaleFactorChanged { .. } => {
                    let cur = window.is_maximized();
                    if cur != last_maximized {
                        last_maximized = cur;
                        emit_window_state(&webview, cur);
                    }
                }
                _ => {}
            },
            Event::MainEventsCleared => {
                // Keep idle CPU usage zero; Wait control flow handles wakeups.
            }
            _ => {}
        }
    });

    info!("Native window event loop exited with code {}", exit_code);
    Ok(())
}
