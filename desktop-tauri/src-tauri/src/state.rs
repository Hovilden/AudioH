use crate::server::ServerCommand;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::Arc;
use tokio::sync::mpsc;

pub struct AppState {
    pub cmd_tx: mpsc::Sender<ServerCommand>,
    pub running: Arc<AtomicBool>,
    pub quitting: AtomicBool,
    pub start_hidden: bool,
    pub shown_once: AtomicBool,
    pub tray_available: AtomicBool,
    pub spectrum_enabled: Arc<AtomicBool>,
    /// Pre-encode gain in dB, stored as f32 bits so the audio thread can read
    /// it without a lock.
    pub boost_gain: Arc<AtomicU32>,
    pub port: u16,
    /// Human-readable reason when the persistent identity could not be loaded.
    pub identity_error: Option<String>,
}

impl AppState {
    pub fn is_running(&self) -> bool {
        self.running.load(Ordering::SeqCst)
    }
}
