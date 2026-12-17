use std::path::PathBuf;

pub fn supported() -> bool {
    cfg!(any(windows, target_os = "linux"))
}

#[cfg(windows)]
fn shortcut_path() -> Option<PathBuf> {
    let mut path = dirs::config_dir()?;
    path.push("Microsoft");
    path.push("Windows");
    path.push("Start Menu");
    path.push("Programs");
    path.push("Startup");
    path.push("AudioH.lnk");
    Some(path)
}

#[cfg(windows)]
pub fn enabled() -> bool {
    shortcut_path().map(|path| path.exists()).unwrap_or(false)
}

#[cfg(windows)]
pub fn set(enabled: bool) -> Result<(), String> {
    let path = shortcut_path().ok_or_else(|| "No config directory".to_string())?;
    if enabled {
        let exe = std::env::current_exe().map_err(|e| e.to_string())?;
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        let mut link = mslnk::ShellLink::new(&exe).map_err(|e| e.to_string())?;
        // Start in the tray; streaming still honours "Iniciar transmisión al abrir".
        link.set_arguments(Some("--hidden".to_string()));
        link.create_lnk(&path).map_err(|e| e.to_string())?;
    } else if path.exists() {
        std::fs::remove_file(&path).map_err(|e| e.to_string())?;
    }
    Ok(())
}

#[cfg(target_os = "linux")]
fn desktop_path() -> Option<PathBuf> {
    let mut path = dirs::config_dir()?;
    path.push("autostart");
    path.push("audioh.desktop");
    Some(path)
}

#[cfg(target_os = "linux")]
pub fn enabled() -> bool {
    desktop_path().map(|path| path.exists()).unwrap_or(false)
}

#[cfg(target_os = "linux")]
pub fn set(enabled: bool) -> Result<(), String> {
    let path = desktop_path().ok_or_else(|| "No config directory".to_string())?;
    if enabled {
        // Inside an AppImage current_exe() points at the temporary mount,
        // which disappears on exit. The runtime exposes the real file here.
        let appimage = std::env::var_os("APPIMAGE").map(PathBuf::from);
        let exe = match &appimage {
            Some(path) => path.clone(),
            None => std::env::current_exe().map_err(|e| e.to_string())?,
        };
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        let icon = if appimage.is_some() {
            "audioh".to_string()
        } else {
            exe.parent()
                .map(|parent| parent.join("icon.png"))
                .filter(|path| path.exists())
                .map(|path| path.display().to_string())
                .unwrap_or_else(|| "audioh".to_string())
        };
        let body = format!(
            "[Desktop Entry]\n\
             Type=Application\n\
             Name=AudioH\n\
             Comment=Transmite el audio del PC al teléfono\n\
             Exec=\"{}\" --hidden\n\
             Icon={}\n\
             Terminal=false\n\
             Categories=AudioVideo;Network;\n\
             StartupWMClass=audioh\n\
             X-GNOME-Autostart-enabled=true\n",
            exe.display(),
            icon
        );
        std::fs::write(&path, body).map_err(|e| e.to_string())?;
    } else if path.exists() {
        std::fs::remove_file(&path).map_err(|e| e.to_string())?;
    }
    Ok(())
}

#[cfg(not(any(windows, target_os = "linux")))]
pub fn enabled() -> bool {
    false
}

#[cfg(not(any(windows, target_os = "linux")))]
pub fn set(_enabled: bool) -> Result<(), String> {
    Err("Auto-start is not supported on this platform".into())
}
