//! Icono y menú de la bandeja del sistema.

use crate::server::ServerCommand;
use crate::state::AppState;
use crate::window;
use std::sync::atomic::Ordering;
use tauri::image::Image;
use tauri::menu::{Menu, MenuItem, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{App, AppHandle, Manager};

pub fn create(app: &App) -> tauri::Result<()> {
    let show = MenuItem::with_id(app, "show", "Mostrar AudioH", true, None::<&str>)?;
    let toggle = MenuItem::with_id(
        app,
        "toggle",
        "Iniciar / detener servidor",
        true,
        None::<&str>,
    )?;
    let separator = PredefinedMenuItem::separator(app)?;
    let quit = MenuItem::with_id(app, "quit", "Salir", true, None::<&str>)?;
    let menu = Menu::with_items(app, &[&show, &toggle, &separator, &quit])?;

    let icon = Image::from_bytes(include_bytes!("../icons/tray.png"))?;
    let tray = TrayIconBuilder::with_id("main")
        .tooltip("AudioH")
        .icon(icon)
        .menu(&menu)
        .show_menu_on_left_click(false)
        .on_menu_event(|app, event| match event.id().as_ref() {
            "show" => window::show_main(app),
            "toggle" => toggle_server(app),
            "quit" => window::quit(app),
            _ => {}
        })
        .on_tray_icon_event(|tray, event| {
            if let TrayIconEvent::Click {
                button: MouseButton::Left,
                button_state: MouseButtonState::Up,
                ..
            } = event
            {
                window::toggle_main(tray.app_handle());
            }
        })
        .build(app)?;

    let _ = tray.set_tooltip(Some("AudioH · Detenido"));
    if let Some(state) = app.try_state::<AppState>() {
        state.tray_available.store(true, Ordering::SeqCst);
    }
    Ok(())
}

fn toggle_server(app: &AppHandle) {
    if let Some(state) = app.try_state::<AppState>() {
        let _ = state.cmd_tx.try_send(ServerCommand::ToggleServer);
    }
}

pub fn update_tooltip(app: &AppHandle, running: bool) {
    if let Some(tray) = app.tray_by_id("main") {
        let _ = tray.set_tooltip(Some(if running {
            "AudioH · Escuchando"
        } else {
            "AudioH · Detenido"
        }));
    }
}
