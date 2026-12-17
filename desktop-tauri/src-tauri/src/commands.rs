use crate::server::ServerCommand;
use crate::settings;
use crate::startup;
use crate::{window, AppState};
use serde::Serialize;
use std::net::Ipv4Addr;
use tauri::{AppHandle, Manager};

#[derive(Serialize)]
pub struct InitialState {
    local_ip: String,
    port: u16,
    server_on: bool,
    startup: bool,
    startup_supported: bool,
    start_stream_on_launch: bool,
    allowed_ip: String,
    boost_db: f32,
    identity_error: Option<String>,
}

fn local_ipv4() -> String {
    if let Ok(socket) = std::net::UdpSocket::bind("0.0.0.0:0") {
        if socket.connect("8.8.8.8:80").is_ok() {
            if let Ok(address) = socket.local_addr() {
                if !address.ip().is_loopback() {
                    return address.ip().to_string();
                }
            }
        }
    }
    "Sin red".to_string()
}

#[tauri::command]
pub fn get_initial(app: AppHandle) -> InitialState {
    let state = app.state::<AppState>();
    let settings = settings::load();
    let boost_db = f32::from_bits(state.boost_gain.load(std::sync::atomic::Ordering::Relaxed))
        .clamp(0.0, 12.0);
    InitialState {
        local_ip: local_ipv4(),
        port: state.port,
        server_on: state.is_running(),
        startup: startup::enabled(),
        startup_supported: startup::supported(),
        start_stream_on_launch: settings.start_stream_on_launch,
        allowed_ip: settings.allowed_ip,
        boost_db,
        identity_error: state.identity_error.clone(),
    }
}

#[tauri::command]
pub fn toggle_server(app: AppHandle) {
    let state = app.state::<AppState>();
    let _ = state.cmd_tx.try_send(ServerCommand::ToggleServer);
}

#[tauri::command]
pub fn set_redundancy(app: AppHandle, enabled: bool) {
    let state = app.state::<AppState>();
    let _ = state.cmd_tx.try_send(ServerCommand::SetRedundancy(enabled));
}

#[tauri::command]
pub fn set_boost(app: AppHandle, db: f32) -> bool {
    if !db.is_finite() {
        return false;
    }
    let clamped = db.clamp(0.0, 12.0);
    let state = app.state::<AppState>();
    let previous = state
        .boost_gain
        .swap(clamped.to_bits(), std::sync::atomic::Ordering::Relaxed);
    let mut settings = settings::load();
    settings.boost_db = clamped;
    if let Err(error) = settings::save(&settings) {
        // Keep the live gain and the persisted value in sync if saving fails.
        state
            .boost_gain
            .store(previous, std::sync::atomic::Ordering::Relaxed);
        eprintln!("No se pudo guardar el refuerzo: {error}");
        return false;
    }
    true
}

#[tauri::command]
pub fn set_remote_volume(app: AppHandle, percent: u32) {
    let state = app.state::<AppState>();
    let _ = state
        .cmd_tx
        .try_send(ServerCommand::SetRemoteVolume(percent.min(100) as u8));
}

#[tauri::command]
pub fn set_startup(enabled: bool) -> bool {
    startup::set(enabled).is_ok()
}

#[tauri::command]
pub fn set_start_stream_on_launch(enabled: bool) -> bool {
    let mut settings = settings::load();
    settings.start_stream_on_launch = enabled;
    settings::save(&settings).is_ok()
}

#[tauri::command]
pub fn set_allowed_ip(app: AppHandle, ip: String) -> bool {
    let trimmed = ip.trim();
    let parsed = if trimmed.is_empty() {
        None
    } else {
        match trimmed.parse::<Ipv4Addr>() {
            Ok(value) if crate::server::is_lan_ipv4(value) => Some(value),
            _ => return false,
        }
    };
    let mut settings = settings::load();
    settings.allowed_ip = trimmed.to_string();
    if settings::save(&settings).is_err() {
        return false;
    }
    let state = app.state::<AppState>();
    let _ = state.cmd_tx.try_send(ServerCommand::SetAllowedIp(parsed));
    true
}

#[tauri::command]
pub fn copy_text(text: String) -> bool {
    arboard::Clipboard::new()
        .and_then(|mut clipboard| clipboard.set_text(text))
        .is_ok()
}

#[tauri::command]
pub fn window_minimize(app: AppHandle) {
    let state = app.state::<AppState>();
    if state
        .tray_available
        .load(std::sync::atomic::Ordering::SeqCst)
    {
        window::hide_main(&app);
    } else if let Some(window) = window::main_window(&app) {
        // No tray: keep the window reachable from the taskbar instead of
        // hiding it with no way back.
        let _ = window.minimize();
    }
}

#[tauri::command]
pub fn window_close(app: AppHandle) {
    // CloseRequested decides between hiding to the tray and quitting when no
    // tray is available, so both platforms behave sensibly.
    if let Some(window) = window::main_window(&app) {
        let _ = window.close();
    }
}

#[tauri::command]
pub fn quit_app(app: AppHandle) {
    window::quit(&app);
}

const ALLOWED_EXTERNAL_URLS: &[&str] = &[
    "https://linktr.ee/hovil",
    "https://github.com/anton1615/PC-Audio-Stream-to-Phone",
];

#[tauri::command]
pub fn open_external(url: String) -> Result<(), String> {
    if !ALLOWED_EXTERNAL_URLS.contains(&url.as_str()) {
        return Err("Enlace no permitido".to_string());
    }
    #[cfg(windows)]
    let result = std::process::Command::new("cmd")
        .args(["/C", "start", "", &url])
        .spawn();
    #[cfg(not(windows))]
    let result = std::process::Command::new("xdg-open").arg(&url).spawn();
    result.map(|_| ()).map_err(|error| error.to_string())
}

#[tauri::command]
pub fn frontend_ready(app: AppHandle) {
    let state = app.state::<AppState>();
    if state.start_hidden {
        return;
    }
    if !state
        .shown_once
        .swap(true, std::sync::atomic::Ordering::SeqCst)
    {
        window::show_main(&app);
    }
}
