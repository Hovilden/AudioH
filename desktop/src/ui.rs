use crate::server::{ServerCommand, UiMessage};
use crate::startup;
use crossbeam_channel::Receiver;
use serde::{Deserialize, Serialize};
use slint::{Color, ComponentHandle, ModelRc, Timer, TimerMode, VecModel};
use std::cell::Cell;
#[cfg(windows)]
use std::cell::RefCell;
use std::path::PathBuf;
use std::rc::Rc;
use std::sync::atomic::AtomicBool;
#[cfg(windows)]
use std::sync::atomic::Ordering;
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::sync::mpsc as tokio_mpsc;

slint::include_modules!();

const DEFAULT_ACCENT: (u8, u8, u8) = (255, 47, 69);
const BAR_COUNT: usize = 40;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
struct AppConfig {
    accent_r: u8,
    accent_g: u8,
    accent_b: u8,
    redundancy: bool,
}

impl Default for AppConfig {
    fn default() -> Self {
        Self {
            accent_r: DEFAULT_ACCENT.0,
            accent_g: DEFAULT_ACCENT.1,
            accent_b: DEFAULT_ACCENT.2,
            redundancy: false,
        }
    }
}

fn config_path() -> Option<PathBuf> {
    Some(dirs::config_dir()?.join("AudioH").join("config.json"))
}

fn load_config() -> AppConfig {
    let Some(path) = config_path() else {
        return AppConfig::default();
    };
    std::fs::read_to_string(path)
        .ok()
        .and_then(|text| serde_json::from_str(&text).ok())
        .unwrap_or_default()
}

fn save_config(config: &AppConfig) {
    let Some(path) = config_path() else {
        return;
    };
    if let Some(parent) = path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    if let Ok(text) = serde_json::to_string_pretty(config) {
        let _ = std::fs::write(path, text);
    }
}

fn clamp01(value: f32) -> f32 {
    value.clamp(0.0, 1.0)
}

fn hex_color(rgb: (u8, u8, u8)) -> String {
    format!("#{:02X}{:02X}{:02X}", rgb.0, rgb.1, rgb.2)
}

fn hsv_to_rgb(h: f32, s: f32, v: f32) -> (u8, u8, u8) {
    let h = h.rem_euclid(1.0) * 6.0;
    let sector = h.floor() as i32;
    let fraction = h - h.floor();
    let p = v * (1.0 - s);
    let q = v * (1.0 - s * fraction);
    let t = v * (1.0 - s * (1.0 - fraction));
    let (r, g, b) = match sector % 6 {
        0 => (v, t, p),
        1 => (q, v, p),
        2 => (p, v, t),
        3 => (p, q, v),
        4 => (t, p, v),
        _ => (v, p, q),
    };
    (
        (r * 255.0).round() as u8,
        (g * 255.0).round() as u8,
        (b * 255.0).round() as u8,
    )
}

fn rgb_to_hsv(rgb: (u8, u8, u8)) -> (f32, f32, f32) {
    let r = rgb.0 as f32 / 255.0;
    let g = rgb.1 as f32 / 255.0;
    let b = rgb.2 as f32 / 255.0;
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let delta = max - min;

    let hue = if delta == 0.0 {
        0.0
    } else if max == r {
        ((g - b) / delta).rem_euclid(6.0) / 6.0
    } else if max == g {
        (((b - r) / delta) + 2.0) / 6.0
    } else {
        (((r - g) / delta) + 4.0) / 6.0
    };
    let saturation = if max == 0.0 { 0.0 } else { delta / max };
    (hue, saturation, max)
}

fn apply_accent(window: &AppWindow, rgb: (u8, u8, u8)) {
    let (r, g, b) = rgb;
    window.set_accent(Color::from_rgb_u8(r, g, b));
    window.set_accent_soft(Color::from_argb_u8(46, r, g, b));
    window.set_accent_deep(Color::from_rgb_u8(
        (r as f32 * 0.34) as u8,
        (g as f32 * 0.34) as u8,
        (b as f32 * 0.34) as u8,
    ));
}

fn update_picker_ui(ui: &AppWindow, h: f32, s: f32, v: f32) {
    let hue_rgb = hsv_to_rgb(h, 1.0, 1.0);
    let preview = hsv_to_rgb(h, s, v);
    ui.set_pick_hue(h);
    ui.set_pick_sat(s);
    ui.set_pick_val(v);
    ui.set_pick_hue_color(Color::from_rgb_u8(hue_rgb.0, hue_rgb.1, hue_rgb.2));
    ui.set_pick_preview(Color::from_rgb_u8(preview.0, preview.1, preview.2));
    ui.set_pick_hex(hex_color(preview).into());
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn primary_hues_map_to_pure_colors() {
        assert_eq!(hsv_to_rgb(0.0, 1.0, 1.0), (255, 0, 0));
        assert_eq!(hsv_to_rgb(1.0 / 3.0, 1.0, 1.0), (0, 255, 0));
        assert_eq!(hsv_to_rgb(2.0 / 3.0, 1.0, 1.0), (0, 0, 255));
    }

    #[test]
    fn accent_round_trips_through_hsv() {
        let original = (255, 47, 69);
        let (h, s, v) = rgb_to_hsv(original);
        let restored = hsv_to_rgb(h, s, v);
        assert!((original.0 as i16 - restored.0 as i16).abs() <= 1);
        assert!((original.1 as i16 - restored.1 as i16).abs() <= 1);
        assert!((original.2 as i16 - restored.2 as i16).abs() <= 1);
    }

    #[test]
    fn hex_uses_uppercase_rgb() {
        assert_eq!(hex_color((255, 47, 69)), "#FF2F45");
    }
}

fn local_ipv4() -> String {
    if let Ok(socket) = std::net::UdpSocket::bind("0.0.0.0:0") {
        if socket.connect("8.8.8.8:80").is_ok() {
            if let Ok(addr) = socket.local_addr() {
                if !addr.ip().is_loopback() {
                    return addr.ip().to_string();
                }
            }
        }
    }
    "Sin red".to_string()
}

pub fn run_ui(
    messages: Receiver<UiMessage>,
    commands: tokio_mpsc::Sender<ServerCommand>,
    running: Arc<AtomicBool>,
    debug: bool,
    port: u16,
) -> Result<(), slint::PlatformError> {
    let window = AppWindow::new()?;
    let config = load_config();
    #[cfg(not(windows))]
    let _ = &running;

    window.set_custom_frame(cfg!(windows));
    window.set_local_ip(local_ipv4().into());
    window.set_port_text(port.to_string().into());
    window.set_server_on(false);
    window.set_connected(false);

    let initial_accent = (config.accent_r, config.accent_g, config.accent_b);
    apply_accent(&window, initial_accent);
    window.set_redundancy(config.redundancy);
    window.set_startup(startup::enabled());
    window.set_startup_supported(startup::supported());
    let _ = commands.try_send(ServerCommand::SetRedundancy(config.redundancy));

    let current_accent = Rc::new(Cell::new(initial_accent));
    let initial_hsv = rgb_to_hsv(initial_accent);
    let picker = Rc::new(Cell::new(initial_hsv));
    update_picker_ui(&window, initial_hsv.0, initial_hsv.1, initial_hsv.2);

    // ---- actions --------------------------------------------------------
    let cmd_server = commands.clone();
    window.on_toggle_server(move || {
        let _ = cmd_server.try_send(ServerCommand::ToggleServer);
    });

    let weak_copy = window.as_weak();
    window.on_copy_ip(move || {
        if let Some(ui) = weak_copy.upgrade() {
            let ip = if ui.get_connected() {
                ui.get_client_ip().to_string()
            } else {
                ui.get_local_ip().to_string()
            };
            if ip != "Sin red" && ip != "—" {
                if let Ok(mut clipboard) = arboard::Clipboard::new() {
                    let _ = clipboard.set_text(ip);
                }
            }
        }
    });

    // ---- colour picker --------------------------------------------------
    let weak_open = window.as_weak();
    let picker_open = picker.clone();
    let accent_open = current_accent.clone();
    window.on_open_picker(move || {
        if let Some(ui) = weak_open.upgrade() {
            let hsv = rgb_to_hsv(accent_open.get());
            picker_open.set(hsv);
            update_picker_ui(&ui, hsv.0, hsv.1, hsv.2);
            ui.set_picker_open(true);
        }
    });

    let weak_close = window.as_weak();
    window.on_close_picker(move || {
        if let Some(ui) = weak_close.upgrade() {
            ui.set_picker_open(false);
        }
    });

    let weak_hue = window.as_weak();
    let picker_hue = picker.clone();
    window.on_set_picker_hue(move |hue| {
        let (_, saturation, value) = picker_hue.get();
        let hue = clamp01(hue);
        picker_hue.set((hue, saturation, value));
        if let Some(ui) = weak_hue.upgrade() {
            update_picker_ui(&ui, hue, saturation, value);
        }
    });

    let weak_sv = window.as_weak();
    let picker_sv = picker.clone();
    window.on_set_picker_sv(move |saturation, value| {
        let (hue, _, _) = picker_sv.get();
        let saturation = clamp01(saturation);
        let value = clamp01(value);
        picker_sv.set((hue, saturation, value));
        if let Some(ui) = weak_sv.upgrade() {
            update_picker_ui(&ui, hue, saturation, value);
        }
    });

    let weak_apply = window.as_weak();
    let picker_apply = picker.clone();
    let accent_apply = current_accent.clone();
    window.on_apply_picker(move || {
        let (hue, saturation, value) = picker_apply.get();
        let rgb = hsv_to_rgb(hue, saturation, value);
        accent_apply.set(rgb);
        if let Some(ui) = weak_apply.upgrade() {
            apply_accent(&ui, rgb);
            save_config(&AppConfig {
                accent_r: rgb.0,
                accent_g: rgb.1,
                accent_b: rgb.2,
                redundancy: ui.get_redundancy(),
            });
            ui.set_picker_open(false);
        }
    });

    // ---- settings -------------------------------------------------------
    let weak_settings_open = window.as_weak();
    window.on_open_settings(move || {
        if let Some(ui) = weak_settings_open.upgrade() {
            ui.set_settings_open(true);
        }
    });

    let weak_settings_close = window.as_weak();
    window.on_close_settings(move || {
        if let Some(ui) = weak_settings_close.upgrade() {
            ui.set_settings_open(false);
        }
    });

    let cmd_redundancy = commands.clone();
    let accent_for_redundancy = current_accent.clone();
    window.on_toggle_redundancy(move |enabled| {
        let _ = cmd_redundancy.try_send(ServerCommand::SetRedundancy(enabled));
        let rgb = accent_for_redundancy.get();
        save_config(&AppConfig {
            accent_r: rgb.0,
            accent_g: rgb.1,
            accent_b: rgb.2,
            redundancy: enabled,
        });
    });

    let weak_startup = window.as_weak();
    window.on_toggle_startup(move |enabled| {
        if let Err(error) = startup::set(enabled) {
            eprintln!("[STARTUP] {error}");
            if let Some(ui) = weak_startup.upgrade() {
                ui.set_startup(!enabled);
                ui.set_notice("No se pudo cambiar el inicio automático".into());
            }
        }
    });

    // ---- window controls (Windows custom frame) -------------------------
    window.on_minimize_window(|| hide_window());
    window.on_close_window(|| close_window());

    // ---- tray -----------------------------------------------------------
    #[cfg(windows)]
    let tray_slot: Rc<RefCell<Option<tray_icon::TrayIcon>>> = Rc::new(RefCell::new(create_tray()));
    #[cfg(windows)]
    let tray_available = tray_slot.borrow().is_some();
    #[cfg(windows)]
    if !tray_available {
        eprintln!("[TRAY] tray icon unavailable; closing will quit");
    }
    #[cfg(not(windows))]
    let tray_available = false;

    window.window().on_close_requested(move || {
        if tray_available {
            hide_window();
            slint::CloseRequestResponse::KeepWindowShown
        } else {
            let _ = slint::quit_event_loop();
            slint::CloseRequestResponse::HideWindow
        }
    });

    // ---- live state -----------------------------------------------------
    let weak_stats = window.as_weak();
    let stats_timer = Timer::default();
    stats_timer.start(TimerMode::Repeated, Duration::from_millis(120), move || {
        let Some(ui) = weak_stats.upgrade() else {
            return;
        };
        while let Ok(message) = messages.try_recv() {
            match message {
                UiMessage::State {
                    server_on,
                    connected,
                    client_ip,
                } => {
                    ui.set_notice("".into());
                    ui.set_server_on(server_on);
                    ui.set_connected(connected);
                    if let Some(ip) = client_ip {
                        ui.set_client_ip(ip.into());
                    }
                    if !connected {
                        ui.set_latency("—".into());
                    }
                    if !server_on {
                        ui.set_bitrate("—".into());
                        ui.set_latency("—".into());
                        ui.set_packets("0".into());
                        ui.set_level(0.0);
                    }
                }
                UiMessage::Stats {
                    bitrate_kbps,
                    latency_ms,
                    packets,
                    level,
                    ..
                } => {
                    ui.set_bitrate(
                        if bitrate_kbps > 0 {
                            bitrate_kbps.to_string()
                        } else {
                            "—".to_string()
                        }
                        .into(),
                    );
                    ui.set_latency(format!("{:.1}", latency_ms as f32).into());
                    ui.set_packets(packets.to_string().into());
                    ui.set_level(level.clamp(0.0, 1.0));
                }
                UiMessage::Notice(text) => {
                    eprintln!("[NOTICE] {text}");
                    ui.set_notice(text.into());
                }
            }
        }
    });

    // ---- waveform -------------------------------------------------------
    let weak_anim = window.as_weak();
    let started = Instant::now();
    let anim_timer = Timer::default();
    #[cfg(windows)]
    let native_hwnd = app_hwnd();
    let mut shown_level = 0.0f32;
    anim_timer.start(TimerMode::Repeated, Duration::from_millis(33), move || {
        let Some(ui) = weak_anim.upgrade() else {
            return;
        };
        // Hiding to the tray uses a native ShowWindow(SW_HIDE), which Slint
        // does not observe. Skip redraws while the window is not visible.
        #[cfg(windows)]
        if let Some(hwnd) = native_hwnd {
            use windows::Win32::UI::WindowsAndMessaging::IsWindowVisible;
            if !unsafe { IsWindowVisible(hwnd).as_bool() } {
                return;
            }
        }
        let t = started.elapsed().as_secs_f32();
        let target = ui.get_level();
        shown_level += (target - shown_level) * 0.14;
        let connected = ui.get_connected();
        let server_on = ui.get_server_on();

        let mut bars = Vec::with_capacity(BAR_COUNT);
        for i in 0..BAR_COUNT {
            let phase = i as f32 / BAR_COUNT as f32;
            let wave = ((t * 2.7 + phase * 9.0).sin() * 0.5 + 0.5)
                * (0.62 + 0.38 * ((t * 1.15 + phase * 4.1).cos() * 0.5 + 0.5));
            let value = if connected {
                0.16 + shown_level * 1.08 + wave * 0.34
            } else if server_on {
                0.18 + wave * 0.36
            } else {
                0.10 + wave * 0.22
            };
            bars.push(value.clamp(0.03, 1.0));
        }
        ui.set_bars(ModelRc::from(Rc::new(VecModel::from(bars))));
    });

    // ---- tray event pump ------------------------------------------------
    #[cfg(windows)]
    let _tray_timer = {
        let weak_tray = window.as_weak();
        let tray_slot_timer = tray_slot.clone();
        let cmd_tray = commands.clone();
        let running_tray = running.clone();
        let timer = Timer::default();
        let mut last_running = false;
        timer.start(TimerMode::Repeated, Duration::from_millis(140), move || {
            let Some(ui) = weak_tray.upgrade() else {
                return;
            };
            while let Ok(event) = tray_icon::menu::MenuEvent::receiver().try_recv() {
                match event.id.0.as_str() {
                    "show" => {
                        let _ = ui.show();
                        show_window();
                        ui.window().request_redraw();
                    }
                    "toggle" => {
                        let _ = cmd_tray.try_send(ServerCommand::ToggleServer);
                    }
                    "quit" => {
                        tray_slot_timer.borrow_mut().take();
                        let _ = slint::quit_event_loop();
                    }
                    _ => {}
                }
            }

            while let Ok(event) = tray_icon::TrayIconEvent::receiver().try_recv() {
                if let tray_icon::TrayIconEvent::DoubleClick { .. } = event {
                    let _ = ui.show();
                    show_window();
                    ui.window().request_redraw();
                }
            }

            if let Some(tray) = tray_slot_timer.borrow().as_ref() {
                let current = running_tray.load(Ordering::SeqCst);
                if current != last_running {
                    last_running = current;
                    let _ = tray.set_tooltip(Some(if current {
                        "AudioH · Servidor activo"
                    } else {
                        "AudioH · Servidor detenido"
                    }));
                }
            }
        });
        timer
    };

    if debug {
        println!(
            "[UI] ready · local IP {} · UDP {}",
            window.get_local_ip(),
            port
        );
    }

    window.show()?;
    window.run()
}

// ---- Windows window helpers ---------------------------------------------

#[cfg(windows)]
fn app_hwnd() -> Option<windows::Win32::Foundation::HWND> {
    use windows::core::w;
    use windows::Win32::UI::WindowsAndMessaging::FindWindowW;
    unsafe { FindWindowW(None, w!("AudioH")).ok() }
}

#[cfg(windows)]
fn hide_window() {
    use windows::Win32::UI::WindowsAndMessaging::{ShowWindow, SW_HIDE};
    if let Some(hwnd) = app_hwnd() {
        unsafe {
            let _ = ShowWindow(hwnd, SW_HIDE);
        }
    }
}

#[cfg(not(windows))]
fn hide_window() {}

#[cfg(windows)]
fn show_window() {
    use windows::Win32::UI::WindowsAndMessaging::{SetForegroundWindow, ShowWindow, SW_SHOW};
    if let Some(hwnd) = app_hwnd() {
        unsafe {
            let _ = ShowWindow(hwnd, SW_SHOW);
            let _ = SetForegroundWindow(hwnd);
        }
    }
}

#[cfg(windows)]
fn close_window() {
    use windows::Win32::Foundation::{LPARAM, WPARAM};
    use windows::Win32::UI::WindowsAndMessaging::{PostMessageW, WM_CLOSE};
    if let Some(hwnd) = app_hwnd() {
        unsafe {
            let _ = PostMessageW(hwnd, WM_CLOSE, WPARAM(0), LPARAM(0));
        }
    }
}

#[cfg(not(windows))]
fn close_window() {}

#[cfg(windows)]
fn create_tray() -> Option<tray_icon::TrayIcon> {
    use tray_icon::menu::{Menu, MenuItem};
    use tray_icon::{Icon, TrayIconBuilder};

    let image = match image::load_from_memory(include_bytes!("../assets/icon.png")) {
        Ok(image) => image.into_rgba8(),
        Err(error) => {
            eprintln!("[TRAY] could not decode icon: {error}");
            return None;
        }
    };
    let icon_image = image::imageops::resize(&image, 32, 32, image::imageops::FilterType::Lanczos3);
    let (width, height) = icon_image.dimensions();
    let icon = match Icon::from_rgba(icon_image.into_raw(), width, height) {
        Ok(icon) => icon,
        Err(error) => {
            eprintln!("[TRAY] could not create icon: {error}");
            return None;
        }
    };

    let menu = Menu::new();
    let show = MenuItem::with_id("show", "Mostrar AudioH", true, None);
    let toggle = MenuItem::with_id("toggle", "Iniciar / detener servidor", true, None);
    let quit = MenuItem::with_id("quit", "Salir", true, None);
    let _ = menu.append_items(&[&show, &toggle, &quit]);

    match TrayIconBuilder::new()
        .with_menu(Box::new(menu))
        .with_icon(icon)
        .with_tooltip("AudioH")
        .build()
    {
        Ok(tray) => Some(tray),
        Err(error) => {
            eprintln!("[TRAY] build failed: {error}");
            None
        }
    }
}
