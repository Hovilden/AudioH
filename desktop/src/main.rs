#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

mod audio;
mod encoder;
mod network;
mod server;
mod startup;
mod ui;

use clap::Parser;
use crossbeam_channel::unbounded;
use std::sync::atomic::AtomicBool;
use std::sync::Arc;
use tokio::sync::mpsc as tokio_mpsc;

#[derive(Parser, Debug)]
#[command(author, version, about = "AudioH — system audio to your phone")]
struct Args {
    #[arg(short, long, default_value_t = false)]
    debug: bool,
    #[arg(long, default_value_t = 0.0)]
    drop_rate: f32,
    /// UDP port. The Android client always uses 12345; this exists for
    /// development and for running a second instance on one machine.
    #[arg(long, default_value_t = 12_345)]
    port: u16,
    /// Start listening immediately instead of waiting for the UI.
    #[arg(long, hide = true)]
    autostart: bool,
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args = Args::parse();

    #[cfg(windows)]
    let _single_instance = {
        use windows::core::w;
        use windows::Win32::Foundation::{GetLastError, ERROR_ALREADY_EXISTS};
        use windows::Win32::System::Threading::CreateMutexW;
        use windows::Win32::UI::WindowsAndMessaging::{
            FindWindowW, SetForegroundWindow, ShowWindow, SW_SHOW,
        };

        let handle = unsafe { CreateMutexW(None, true, w!("AudioH_SingleInstance")) }.ok();
        if unsafe { GetLastError() } == ERROR_ALREADY_EXISTS {
            // A second launch is also a convenient "show me the window"
            // gesture when the first instance is hidden in the tray.
            if let Ok(hwnd) = unsafe { FindWindowW(None, w!("AudioH")) } {
                unsafe {
                    let _ = ShowWindow(hwnd, SW_SHOW);
                    let _ = SetForegroundWindow(hwnd);
                }
            }
            return Ok(());
        }
        handle
    };

    #[cfg(windows)]
    {
        use windows::Win32::System::Threading::{
            GetCurrentProcess, SetPriorityClass, HIGH_PRIORITY_CLASS,
        };
        // Audio capture must win against Discord/Chromium spikes. This is a
        // process-wide base priority only; MMCSS is registered per audio
        // thread inside the capture backend.
        unsafe {
            if SetPriorityClass(GetCurrentProcess(), HIGH_PRIORITY_CLASS).is_err() && args.debug {
                eprintln!("[SYS] Could not raise process priority");
            }
        }
    }

    let (ui_tx, ui_rx) = unbounded();
    let (cmd_tx, cmd_rx) = tokio_mpsc::channel(32);
    let running = Arc::new(AtomicBool::new(false));

    server::spawn(
        server::ServerConfig {
            debug: args.debug,
            drop_rate: args.drop_rate,
            port: args.port,
            autostart: args.autostart,
        },
        cmd_rx,
        ui_tx,
        running.clone(),
    );

    ui::run_ui(ui_rx, cmd_tx, running, args.debug, args.port)?;
    Ok(())
}
