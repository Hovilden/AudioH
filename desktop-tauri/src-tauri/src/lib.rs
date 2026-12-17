mod audio;
mod commands;
mod crypto;
mod encoder;
mod network;
mod server;
mod settings;
mod spectrum;
mod startup;
mod state;
mod tray;
mod window;

pub use state::AppState;

use crate::server::{ServerCommand, ServerConfig, UiMessage};
use serde_json::json;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tauri::{Emitter, Manager, RunEvent};
use tokio::sync::mpsc as tokio_mpsc;

#[derive(Default)]
struct Args {
    debug: bool,
    hidden: bool,
    autostart: bool,
    drop_rate: f32,
    port: u16,
}

fn parse_args() -> Args {
    let mut args = Args {
        drop_rate: 0.0,
        port: 12_345,
        ..Args::default()
    };
    let mut iter = std::env::args().skip(1);
    while let Some(arg) = iter.next() {
        match arg.as_str() {
            "--debug" => args.debug = true,
            "--hidden" => args.hidden = true,
            "--autostart" => args.autostart = true,
            "--port" => {
                if let Some(value) = iter.next() {
                    if let Ok(port) = value.parse::<u16>() {
                        if port > 0 {
                            args.port = port;
                        }
                    }
                }
            }
            "--drop-rate" => {
                if let Some(value) = iter.next() {
                    if let Ok(rate) = value.parse() {
                        args.drop_rate = rate;
                    }
                }
            }
            _ => {}
        }
    }
    args
}

pub fn run() {
    let args = parse_args();
    let initial_settings = settings::load();
    let spectrum_enabled = Arc::new(AtomicBool::new(false));

    let app = tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| {
            window::show_main(app);
        }))
        .invoke_handler(tauri::generate_handler![
            commands::get_initial,
            commands::toggle_server,
            commands::set_redundancy,
            commands::set_boost,
            commands::set_remote_volume,
            commands::set_startup,
            commands::set_start_stream_on_launch,
            commands::set_allowed_ip,
            commands::copy_text,
            commands::window_minimize,
            commands::window_close,
            commands::quit_app,
            commands::open_external,
            commands::frontend_ready,
        ])
        .on_window_event(window::on_window_event)
        .setup(move |app| {
            let (ui_tx, ui_rx) = crossbeam_channel::unbounded();
            let (cmd_tx, cmd_rx) = tokio_mpsc::channel::<ServerCommand>(32);
            let running = Arc::new(AtomicBool::new(false));
            let (identity, identity_error) = match crypto::Identity::load_or_create() {
                Ok(identity) => (identity, None),
                Err(error) => {
                    eprintln!("No se pudo cargar la identidad segura: {error}");
                    (crypto::Identity::ephemeral(), Some(error))
                }
            };
            let identity = Arc::new(identity);
            let allowed_ip = initial_settings.allowed_ip.parse().ok();
            let boost_gain = Arc::new(AtomicU32::new(
                initial_settings.boost_db.clamp(0.0, 12.0).to_bits(),
            ));

            server::spawn(
                ServerConfig {
                    debug: args.debug,
                    drop_rate: args.drop_rate,
                    port: args.port,
                    autostart: args.autostart || initial_settings.start_stream_on_launch,
                    spectrum_enabled: spectrum_enabled.clone(),
                    allowed_ip,
                    identity,
                    boost_gain: boost_gain.clone(),
                },
                cmd_rx,
                ui_tx,
                running.clone(),
            );

            let state = AppState {
                cmd_tx,
                running: running.clone(),
                quitting: AtomicBool::new(false),
                start_hidden: args.hidden,
                shown_once: AtomicBool::new(false),
                tray_available: AtomicBool::new(false),
                spectrum_enabled: spectrum_enabled.clone(),
                boost_gain,
                port: args.port,
                identity_error,
            };
            app.manage(state);

            // A missing tray (e.g. Linux without AppIndicator) must not make
            // the whole app fail to start.
            if let Err(error) = tray::create(app) {
                eprintln!("No se pudo crear el icono de la bandeja: {error}");
            }
            window::remove_native_border(app.handle());

            let handle = app.handle().clone();
            std::thread::spawn(move || {
                while let Ok(message) = ui_rx.recv() {
                    match message {
                        UiMessage::State {
                            server_on,
                            connected,
                            client_ip,
                        } => {
                            tray::update_tooltip(&handle, server_on);
                            let _ = handle.emit(
                                "audio-state",
                                json!({
                                    "server_on": server_on,
                                    "connected": connected,
                                    "client_ip": client_ip,
                                }),
                            );
                        }
                        UiMessage::Stats {
                            bitrate_kbps,
                            latency_ms,
                            packets,
                            level,
                        } => {
                            let _ = handle.emit(
                                "audio-stats",
                                json!({
                                    "bitrate_kbps": bitrate_kbps,
                                    "latency_ms": latency_ms,
                                    "packets": packets,
                                    "level": level,
                                }),
                            );
                        }
                        UiMessage::Spectrum { level, bands } => {
                            let _ = handle
                                .emit("audio-spectrum", json!({ "level": level, "bands": bands }));
                        }
                        UiMessage::RemoteVolume(percent) => {
                            let _ = handle.emit("audio-volume", json!({ "percent": percent }));
                        }
                        UiMessage::Notice(text) => {
                            let _ = handle.emit("audio-notice", text);
                        }
                    }
                }
            });

            if !args.hidden {
                let fallback = app.handle().clone();
                tauri::async_runtime::spawn(async move {
                    tokio::time::sleep(Duration::from_secs(4)).await;
                    let state = fallback.state::<AppState>();
                    if !state.shown_once.swap(true, Ordering::SeqCst) {
                        window::show_main(&fallback);
                    }
                });
            }

            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error al construir AudioH");

    app.run(|app_handle, event| {
        if let RunEvent::ExitRequested { code, api, .. } = event {
            let state = app_handle.state::<AppState>();
            if code.is_none()
                && !state.quitting.load(Ordering::SeqCst)
                && state.tray_available.load(Ordering::SeqCst)
            {
                api.prevent_exit();
            }
        }
    });
}
