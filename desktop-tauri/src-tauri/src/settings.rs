use serde::{Deserialize, Serialize};
use std::path::PathBuf;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    /// Start the UDP sender as soon as the desktop app opens, without waiting
    /// for the primary action.
    pub start_stream_on_launch: bool,
    /// When set, only this IPv4 address may discover or connect to the sender.
    /// Empty means any device on the local network.
    pub allowed_ip: String,
    /// Extra gain applied before Opus, in dB. 0 is transparent, 12 is the max.
    pub boost_db: f32,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            start_stream_on_launch: false,
            allowed_ip: String::new(),
            boost_db: 0.0,
        }
    }
}

fn path() -> Option<PathBuf> {
    Some(dirs::config_dir()?.join("AudioH").join("settings.json"))
}

/// Parse each field on its own so a single malformed value never discards the
/// rest of the user's settings.
fn parse_settings(text: &str) -> Settings {
    let mut settings = Settings::default();
    // Tolerate a UTF-8 BOM left by Windows editors/PowerShell.
    let Ok(value) = serde_json::from_str::<serde_json::Value>(text.trim_start_matches('\u{feff}'))
    else {
        return settings;
    };
    if let Some(launch) = value
        .get("start_stream_on_launch")
        .and_then(|v| v.as_bool())
    {
        settings.start_stream_on_launch = launch;
    }
    if let Some(ip) = value.get("allowed_ip").and_then(|v| v.as_str()) {
        let trimmed = ip.trim();
        if trimmed.is_empty()
            || trimmed
                .parse::<std::net::Ipv4Addr>()
                .is_ok_and(crate::server::is_lan_ipv4)
        {
            settings.allowed_ip = trimmed.to_string();
        }
    }
    if let Some(db) = value.get("boost_db").and_then(|v| v.as_f64()) {
        if db.is_finite() {
            settings.boost_db = (db as f32).clamp(0.0, 12.0);
        }
    }
    settings
}

pub fn load() -> Settings {
    let Some(path) = path() else {
        return Settings::default();
    };
    match std::fs::read_to_string(path) {
        Ok(text) => parse_settings(&text),
        Err(_) => Settings::default(),
    }
}

pub fn save(settings: &Settings) -> Result<(), String> {
    let path = path().ok_or_else(|| "No se encontró la carpeta de configuración".to_string())?;
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|error| error.to_string())?;
    }
    let text = serde_json::to_string_pretty(settings).map_err(|error| error.to_string())?;
    // Write next to the target and rename atomically so a crash mid-write
    // cannot leave a truncated settings.json behind.
    let tmp = path.with_extension("json.tmp");
    std::fs::write(&tmp, text).map_err(|error| error.to_string())?;
    if let Err(error) = std::fs::rename(&tmp, &path) {
        let _ = std::fs::remove_file(&tmp);
        return Err(error.to_string());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn malformed_field_does_not_discard_the_others() {
        let parsed = parse_settings(
            r#"{"start_stream_on_launch":true,"allowed_ip":"192.168.1.50","boost_db":null}"#,
        );
        assert!(parsed.start_stream_on_launch);
        assert_eq!(parsed.allowed_ip, "192.168.1.50");
        assert_eq!(parsed.boost_db, 0.0);
    }

    #[test]
    fn boost_is_clamped_and_invalid_ip_is_ignored() {
        let parsed = parse_settings(r#"{"allowed_ip":"8.8.8.8","boost_db":99}"#);
        assert_eq!(parsed.allowed_ip, "");
        assert_eq!(parsed.boost_db, 12.0);
    }

    #[test]
    fn bom_and_garbage_fall_back_to_defaults() {
        assert!(!parse_settings("\u{feff}{not json").start_stream_on_launch);
        let parsed = parse_settings("\u{feff}{\"boost_db\":4.5}");
        assert_eq!(parsed.boost_db, 4.5);
    }
}
