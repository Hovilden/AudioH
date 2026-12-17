# The Tauri Linux AppImage cannot be cross-built from Windows: WebKitGTK is a
# native Linux dependency. Use a Linux machine or the GitHub Actions workflow.
Write-Error "Compila la AppImage Tauri en Linux con scripts/build-linux.sh (o el workflow de CI)."
exit 1
