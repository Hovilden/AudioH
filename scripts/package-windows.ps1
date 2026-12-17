param(
    [string]$Configuration = "release"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
# Tauri uses the system WebView2 runtime (present on Windows 10/11).
$Dist = Join-Path $Root "dist"
$Stage = Join-Path $Dist "AudioH-windows-x64"
$Exe = if ($Configuration -eq "release") {
    Join-Path $Root "desktop-tauri\src-tauri\target\release\audioh.exe"
} else {
    Join-Path $Root "desktop-tauri\src-tauri\target\debug\audioh.exe"
}

if (-not (Test-Path $Exe)) {
    throw "No existe $Exe. Compila primero con: cd desktop; cargo build --release"
}

if (Test-Path $Stage) {
    Remove-Item $Stage -Recurse -Force
}
New-Item -ItemType Directory -Path (Join-Path $Stage "docs") -Force | Out-Null
New-Item -ItemType Directory -Path (Join-Path $Stage "assets") -Force | Out-Null

Copy-Item $Exe (Join-Path $Stage "AudioH.exe")
Copy-Item (Join-Path $Root "README.md") $Stage
Copy-Item (Join-Path $Root "SECURITY.md") $Stage
Copy-Item (Join-Path $Root "LICENSE") $Stage
Copy-Item (Join-Path $Root "THIRD_PARTY_NOTICES.md") $Stage
Copy-Item (Join-Path $Root "desktop-tauri\src-tauri\third_party\opus\COPYRIGHT") (Join-Path $Stage "OPUS-COPYRIGHT")
Copy-Item (Join-Path $Root "assets\icon-256.png") (Join-Path $Stage "icon.png")
Copy-Item (Join-Path $Root "assets\icon-256.png") (Join-Path $Stage "assets\icon-256.png")
Copy-Item (Join-Path $Root "docs\screenshot-desktop.png") (Join-Path $Stage "docs\screenshot-desktop.png")
Copy-Item (Join-Path $Root "docs\screenshot-loader.png") (Join-Path $Stage "docs\screenshot-loader.png")
Copy-Item (Join-Path $Root "docs\screenshot-color-picker.png") (Join-Path $Stage "docs\screenshot-color-picker.png")
Copy-Item (Join-Path $Root "docs\screenshot-settings.png") (Join-Path $Stage "docs\screenshot-settings.png")
Copy-Item (Join-Path $Root "docs\screenshot-personalization.png") (Join-Path $Stage "docs\screenshot-personalization.png")
Copy-Item (Join-Path $Root "docs\screenshot-about.png") (Join-Path $Stage "docs\screenshot-about.png")
Copy-Item (Join-Path $Root "docs\android-home.png") (Join-Path $Stage "docs\android-home.png")
Copy-Item (Join-Path $Root "docs\android-settings.png") (Join-Path $Stage "docs\android-settings.png")
Copy-Item (Join-Path $Root "docs\android-personalization.png") (Join-Path $Stage "docs\android-personalization.png")
Copy-Item (Join-Path $Root "docs\android-about.png") (Join-Path $Stage "docs\android-about.png")
Copy-Item (Join-Path $Root "docs\android-light.png") (Join-Path $Stage "docs\android-light.png")
Copy-Item (Join-Path $Root "docs\android-loader.png") (Join-Path $Stage "docs\android-loader.png")
Copy-Item (Join-Path $Root "android\third_party\Manrope-OFL.txt") (Join-Path $Stage "MANROPE-OFL")
Copy-Item (Join-Path $Root "android\third_party\Uiverse-Loader-MIT.txt") (Join-Path $Stage "UIVERSE-LOADER-MIT")

$Leeme = @"
AudioH para Windows (portable)
==================================

La versión instalable es AudioH-setup.exe, junto a este ZIP.
Este paquete no crea accesos directos ni desinstalador.

1. Ejecuta AudioH.exe.
2. Pulsa INICIAR TRANSMISIÓN. La app escucha en UDP 12345.
   En la pantalla principal puedes subir el volumen multimedia del
   teléfono y añadir refuerzo si el audio suena bajo.
3. En el teléfono, instala AudioH-android-debug.apk (está junto a este
   ZIP), conecta el teléfono a la misma red Wi-Fi y pulsa CONECTAR.
   No hay que escribir ninguna IP.
4. El engranaje superior abre Ajustes con las pestañas General,
   Personalización y Sobre AudioH. Personalización incluye tema, perfiles
   de color en acordeón con su paleta real, acento, tamaño de letra,
   brillo de la interfaz, bordes y animaciones. Sobre AudioH reúne
   créditos, creador, términos de uso y descargo de responsabilidad.
5. Minimizar o cerrar la ventana la oculta en la bandeja del sistema.
   Vuelve a abrirla desde el icono de AudioH o ejecutando de nuevo
   AudioH.exe. Usa "Salir" en el menú de la bandeja para cerrar del todo.

AudioH se basa e inspira en PC Audio Stream to Phone (AS2P):
https://github.com/anton1615/PC-Audio-Stream-to-Phone
con toque personal y características propias. En Android, Ajustes → General
→ «Batería sin límites» abre el diálogo del sistema para eximir la
optimización de batería.
El loader de espera está adaptado de Smit-Prajapati (Uiverse.io) bajo
licencia MIT; aviso completo en UIVERSE-LOADER-MIT.

Licencia: AudioH es propiedad de Hovilden; todos los derechos reservados.
No está permitido copiar, modificar ni redistribuir el código o los binarios
sin autorización previa por escrito (ver LICENSE). Los componentes de
terceros conservan sus licencias (ver THIRD_PARTY_NOTICES.md).

Windows usa WebView2 (incluido en Windows 10/11). Si falta, instálalo desde
https://developer.microsoft.com/microsoft-edge/webview2/
Si el firewall de Windows pregunta, permite la red privada.
El audio y el control viajan cifrados con AES-256-GCM. Android fija la
identidad del PC la primera vez (TOFU); si el PC cambia, pulsa OLVIDAR en
Ajustes antes de reconectar. También puedes activar "Solo una IP" en el PC.
Usa siempre el PC y el APK de esta misma entrega (protocolo cifrado v10).

El APK de Android es de depuración. Para distribuir actualizaciones crea
tu propia clave de release (ver README.md).
"@
[System.IO.File]::WriteAllText(
    (Join-Path $Stage "LEEME.txt"),
    $Leeme,
    (New-Object System.Text.UTF8Encoding($false))
)

$Zip = Join-Path $Dist "AudioH-windows-x64.zip"
if (Test-Path $Zip) {
    Remove-Item $Zip -Force
}
Compress-Archive -Path $Stage -DestinationPath $Zip -Force
Remove-Item $Stage -Recurse -Force

Write-Output "Built $Zip"
