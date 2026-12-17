//! Ventana principal: mostrar, ocultar y comportarse como una app de bandeja.

use crate::state::AppState;
use std::sync::atomic::Ordering;
use tauri::{AppHandle, Emitter, Manager, WebviewWindow, Window, WindowEvent};

pub fn main_window(app: &AppHandle) -> Option<WebviewWindow> {
    app.get_webview_window("main")
}

/// Quita el borde nativo que Windows 11 dibuja alrededor de la ventana y
/// mantiene las esquinas redondeadas del sistema, sin ninguna línea visible.
#[cfg(windows)]
pub fn remove_native_border(app: &AppHandle) {
    use windows::Win32::Graphics::Dwm::{
        DwmSetWindowAttribute, DWMWA_BORDER_COLOR, DWMWA_COLOR_NONE,
        DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_ROUND,
    };

    let Some(window) = main_window(app) else {
        return;
    };
    let Ok(hwnd) = window.hwnd() else {
        return;
    };

    let corner = DWMWCP_ROUND;
    let color = DWMWA_COLOR_NONE;
    unsafe {
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_WINDOW_CORNER_PREFERENCE,
            &corner as *const _ as _,
            std::mem::size_of_val(&corner) as u32,
        );
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_BORDER_COLOR,
            &color as *const _ as _,
            std::mem::size_of_val(&color) as u32,
        );
    }
}

#[cfg(not(windows))]
pub fn remove_native_border(_app: &AppHandle) {}

pub fn show_main(app: &AppHandle) {
    if let Some(window) = main_window(app) {
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
        if let Some(state) = app.try_state::<AppState>() {
            state.shown_once.store(true, Ordering::SeqCst);
            state.spectrum_enabled.store(true, Ordering::SeqCst);
        }
        let _ = app.emit("ui-shown", ());
    }
}

pub fn hide_main(app: &AppHandle) {
    if let Some(state) = app.try_state::<AppState>() {
        state.spectrum_enabled.store(false, Ordering::SeqCst);
    }
    if let Some(window) = main_window(app) {
        let _ = window.hide();
    }
    let _ = app.emit("ui-hidden", ());
}

pub fn toggle_main(app: &AppHandle) {
    if let Some(window) = main_window(app) {
        if window.is_visible().unwrap_or(false) {
            hide_main(app);
        } else {
            show_main(app);
        }
    }
}

pub fn quit(app: &AppHandle) {
    if let Some(state) = app.try_state::<AppState>() {
        state.quitting.store(true, Ordering::SeqCst);
    }
    app.exit(0);
}

/// Cerrar y minimizar ocultan la ventana en la bandeja.
pub fn on_window_event(window: &Window, event: &WindowEvent) {
    if window.label() != "main" {
        return;
    }
    let app = window.app_handle();
    let Some(webview) = app.get_webview_window("main") else {
        return;
    };

    match event {
        WindowEvent::CloseRequested { api, .. } => {
            let state = app.try_state::<AppState>();
            let quitting = state
                .as_ref()
                .map(|s| s.quitting.load(Ordering::SeqCst))
                .unwrap_or(false);
            let tray = state
                .as_ref()
                .map(|s| s.tray_available.load(Ordering::SeqCst))
                .unwrap_or(false);

            if !quitting && tray {
                api.prevent_close();
                if let Some(state) = app.try_state::<AppState>() {
                    state.spectrum_enabled.store(false, Ordering::SeqCst);
                }
                let _ = webview.hide();
                let _ = app.emit("ui-hidden", ());
            }
        }
        WindowEvent::Resized(_) => {
            let state = app.try_state::<AppState>();
            let tray = state
                .as_ref()
                .map(|s| s.tray_available.load(Ordering::SeqCst))
                .unwrap_or(false);
            if tray && webview.is_minimized().unwrap_or(false) {
                if let Some(state) = state.as_ref() {
                    state.spectrum_enabled.store(false, Ordering::SeqCst);
                }
                // Hide straight away; show_main() unminimizes when restoring.
                let _ = webview.hide();
                let _ = app.emit("ui-hidden", ());
            } else if webview.is_visible().unwrap_or(false) {
                if let Some(state) = state.as_ref() {
                    state.spectrum_enabled.store(true, Ordering::SeqCst);
                }
                let _ = app.emit("ui-shown", ());
            }
        }
        _ => {}
    }
}
