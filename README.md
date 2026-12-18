<p align="center">
  <img src="assets/icon-256.png" width="128" height="128" alt="AudioH icon">
</p>

<h1 align="center">AudioH</h1>

<p align="center">
  <strong>El audio de tu PC, en tu teléfono. Sin cables, sin cuentas, sin nube.</strong><br>
  Windows · Linux · Android · Opus 48 kHz · UDP local · Proyecto independiente
</p>

<p align="center">
  <img alt="Windows" src="https://img.shields.io/badge/Windows-10%2F11-0078D4">
  <img alt="Linux" src="https://img.shields.io/badge/Linux-X11%20%7C%20Wayland-FCC624">
  <img alt="Android" src="https://img.shields.io/badge/Android-9%2B-3DDC84">
  <img alt="Codec" src="https://img.shields.io/badge/Opus-48%20kHz-FF2F45">
  <img alt="License" src="https://img.shields.io/badge/License-Todos%20los%20derechos%20reservados-9B1C1C">
</p>

---

AudioH transmite en tiempo real el audio del sistema de tu ordenador al teléfono por la red local. El PC actúa como emisor y el teléfono como receptor. La aplicación de escritorio funciona en **Windows y Linux**, y el receptor es una app nativa de **Android** con decodificación Opus de baja latencia.

La interfaz parte del icono de la app: fondo profundo, acento neón y una forma de onda discreta. En Android, la pantalla principal se limita a un hero, una acción y los presets de calidad; los ajustes técnicos y la personalización viven en un menú superior. El escritorio usa **Rust + Tauri 2** (WebView2 en Windows, WebKitGTK en Linux), con toda la lógica de audio y red en Rust.

## Versión

**Versión actual: 1.6.0** para escritorio y Android.

- `1.0.0` — primera base estable.
- `1.1.0` — reescritura en Rust + Tauri 2, instalador NSIS, icono nuevo, tema oscuro, espectro real e inicio automático.
- `1.2.0` — cifrado AES-256-GCM, identidad firmada, pin TOFU y filtro por IP.
- `1.3.0` — AudioH, rediseño Android, menú de ajustes, personalización profunda, loader y estética Crimson.
- `1.3.1` — marco continuo, perfiles en acordeón, tamaño de letra ajustable, deslizadores nativos, transiciones del visualizador y versionado alineado.
- `1.3.2` — esquinas limpias: un solo borde continuo, sin anillo doble en las esquinas redondeadas.
- `1.3.3` — eliminación total del borde nativo de Windows y del contorno CSS; las esquinas quedan definidas solo por la silueta redondeada.
- `1.4.0` — volumen del teléfono controlado desde la pantalla principal del PC y refuerzo de hasta +12 dB con limitador suave.
- `1.5.0` — icono nuevo de la «A» roja con barra blanca y fondo transparente, sección **Sobre AudioH** con créditos, términos y descargo en escritorio y Android, corrección del borde residual de la ventana y revisión de estabilidad de audio, red, ajustes y app Android.
- `1.6.0` — personalización más limpia: se elimina la imagen de fondo y los controles de vidrio (brillo de imagen, transparencia y desenfoque); los perfiles de color muestran su paleta real en los indicadores; aviso MIT completo del loader de espera; inicio con Windows revisado y corregido. Primera compilación pública para Linux en AppImage y como instalador por usuario. Revisión de Android: historial de dispositivos compatibles con aviso ante un ordenador nuevo y correcciones de continuidad de audio (despertar del decodificador y retransmisión anticipada).

## Descargas

Los instaladores oficiales se publican en [GitHub Releases](https://github.com/Hovilden/AudioH/releases):

- **Windows 10/11 (x64)**: `AudioH-setup.exe` (instalador NSIS por usuario) y `AudioH-windows-x64.zip` (portable opcional).
- **Linux (x64)**: `AudioH-x86_64.AppImage` (AppImage autocontenida) y `AudioH-linux-x64.tar.gz` (instalador por usuario sin root con `install.sh`).
- **Android 9+**: `AudioH-android-debug.apk` (firmado con la clave de depuración local).

Los hashes SHA-256 de cada entrega están en `SHA256SUMS.txt` dentro de la release.

## Capturas

<p align="center">
  <img src="docs/screenshot-desktop.png" width="270" alt="AudioH para Windows y Linux">
  <img src="docs/screenshot-loader.png" width="270" alt="AudioH esperando al teléfono">
</p>

<p align="center">
  <img src="docs/screenshot-personalization.png" width="270" alt="Personalización de AudioH en escritorio">
  <img src="docs/screenshot-settings.png" width="270" alt="Ajustes de AudioH">
</p>

<p align="center">
  <img src="docs/screenshot-color-picker.png" width="270" alt="Selector de color HSV integrado">
  <img src="docs/screenshot-about.png" width="270" alt="Sobre AudioH en escritorio">
</p>

<p align="center">
  <em>440 × 680 px, marco redondeado, barra de título integrada, arrastre nativo de Tauri, espectro real, loader de espera, personalización con perfiles en acordeón, tamaño de letra, esquinas y animaciones, y sección Sobre AudioH con créditos y términos.</em>
</p>

<p align="center">
  <img src="docs/android-home.png" width="250" alt="AudioH para Android">
  <img src="docs/android-settings.png" width="250" alt="Ajustes de AudioH">
  <img src="docs/android-personalization.png" width="250" alt="Personalización de AudioH">
</p>

<p align="center">
  <img src="docs/android-about.png" width="250" alt="Sobre AudioH en Android">
</p>

<p align="center">
  <em>AudioH Android: inicio limpio, ajustes en un menú superior con General y Personalización, y <strong>Sobre AudioH</strong> con créditos, creador, términos y descargo. Incluye temas, perfiles con su paleta real, acento, brillo y animaciones.</em>
</p>

## Lo que hace

- **Audio del sistema, no micrófono.** En Windows captura el bucle WASAPI del dispositivo de salida. En Linux captura el monitor de PulseAudio o PipeWire.
- **Baja latencia real.** Opus CBR estéreo a 48 kHz con tramas de 20 ms, búfer adaptativo y reenvío de paquetes perdidos bajo petición.
- **Volumen desde el PC.** La pantalla principal controla el volumen multimedia real del teléfono (el mismo de los botones de Android) y añade hasta +12 dB de refuerzo antes de Opus, con limitador suave para no saturar.
- **Dos clics, sin IPs.** Inicia la transmisión en el PC y pulsa **CONECTAR** en Android. El teléfono anuncia por UDP y el PC responde con su oferta; no hay que escribir ninguna dirección.
- **Sin cuentas, sin publicidad, sin servidores externos.** Todo viaja por tu red local.
- **Interfaz compacta y tranquila.** Una ventana Tauri de 440 × 680 px con marco redondeado, panel de estado, forma de onda, estadísticas en vivo y barra de título integrada. Se arrastra con `startDragging` de Tauri y los clics nunca se confunden con el movimiento de la ventana. Al esperar al teléfono, el hero cambia a un loader de ondas concéntricas con transiciones suaves entre reposo, espera y sesión activa.
- **Espectro real del audio.** 40 bandas calculadas con FFT sobre la mezcla capturada de WASAPI/PulseAudio, con ataque instantáneo y actualización a 50 fps para seguir el ritmo de la música. Se detiene cuando la ventana está oculta o no hay teléfono conectado.
- **Inicio de transmisión automático.** Ajuste opcional para empezar a escuchar en cuanto se abre AudioH, sin pulsar el botón.
- **Personalización profunda en Android y escritorio.** Tema oscuro, claro o automático; 9 perfiles de color inspirados en Crimson.Hov en un selector de acordeón con indicadores de su paleta real; acento con presets y selector HSV; tamaño de letra, brillo de la interfaz, esquinas y animaciones. En el PC, el engranaje superior abre las pestañas General, Personalización y Sobre AudioH.
- **Sobre AudioH.** En escritorio (tercera pestaña de Ajustes) y Android (desde General), la sección Sobre AudioH reúne la ficha de la app, la tarjeta del creador con su avatar integrado, el enlace al creador, los términos de uso y el descargo de responsabilidad con los créditos de componentes de terceros y la inspiración en PC Audio Stream to Phone con toque personal y características propias.
- **Instalador de Windows.** NSIS por usuario, acceso directo, desinstalador y WebView2 bootstrapper incluido. También hay ZIP portable.
- **Bandeja del sistema en Windows.** Cerrar la ventana no corta la emisión; el icono de la bandeja permite volver a abrirla o salir.
- **Inicio automático con el sistema.** Windows crea un acceso directo en la carpeta Inicio; Linux escribe un archivo `.desktop` en `~/.config/autostart`.
- **Sesión cifrada.** ECDH P-256 + HKDF-SHA256 + AES-256-GCM para audio y control, oferta firmada con identidad persistente y pin TOFU en Android. Opcionalmente, solo se acepta la IP del teléfono. Ver [SECURITY.md](SECURITY.md).
- **Receptor Android completo.** Servicio en primer plano, MediaStyle, wake lock, audio focus, Oboe en modo exclusivo, visualización de latencia y presets de calidad. Al buscar o conectar, el hero muestra un loader de ondas concéntricas; al enlazar, vuelve el espectro.
- **Ajustes ordenados en Android.** Un engranaje superior abre General (con acceso a Sobre AudioH y Batería sin límites) y Personalización. La pantalla principal ya no repite latencia, estadísticas ni ajustes: todo eso vive en el menú.

## Requisitos

| Plataforma | Requisitos |
|---|---|
| Windows 10/11 | x64. Instalador NSIS o ZIP portable. WebView2 (el instalador incluye el bootstrapper). Permite UDP 12345 en el firewall (red privada). |
| Linux (x64) | X11 o Wayland. AppImage con FUSE 2 (o `--appimage-extract-and-run`) o instalador `.tar.gz`. PulseAudio o PipeWire con `parec` (`libpulse` / `pulseaudio-utils` / `pipewire-pulse`). Permite UDP 12345 en el cortafuegos (red privada). Para compilar: Tauri 2 con WebKitGTK 4.1. |
| Android | Android 9.0 o superior (API 28). |

El PC y el teléfono deben estar en la **misma red**: Wi-Fi, punto de acceso del teléfono o USB tethering.

> [!IMPORTANT]
> El audio y el control van cifrados con AES-256-GCM, pero el descubrimiento sigue siendo UDP local y el PC no tiene una cuenta de usuario. Está pensado para redes de confianza (tu casa, tu hotspot). No lo expongas a Internet ni lo uses en redes públicas.

## Seguridad

Cada conexión negocia claves efímeras P-256 y cifra el audio y los paquetes de control con AES-256-GCM. La oferta del PC va firmada con una identidad persistente; Android guarda un historial de dispositivos compatibles con su huella y, si detecta un ordenador que no está en la lista, pide confirmación («Este no es tu dispositivo habitual») antes de confiar en él. En **Ajustes → Seguridad** se pueden revisar u olvidar dispositivos concretos. El servidor solo acepta peers de red privada, puede limitarse a una única IP, fija un cliente, valida la IP de control, limita su frecuencia, usa socket exclusivo en Windows, aplica timeout de sesión y ejecuta la interfaz con CSP estricta y permisos Tauri mínimos. El instalador es por usuario y no eleva privilegios.

El primer emparejamiento es TOFU: si alguien intercepta esa primera conexión podría suplantar al PC. A partir de ahí, el pin detecta el cambio. Los detalles, riesgos residuales y recomendaciones están en [SECURITY.md](SECURITY.md).

## Cómo usarlo

1. **Instala AudioH**: en Windows con `AudioH-setup.exe` (o el ZIP portable); en Linux ejecuta `AudioH-x86_64.AppImage` o instala con `install.sh` desde `AudioH-linux-x64.tar.gz`. El primer arranque ya usa el tema oscuro.
2. **Abre AudioH en el PC** y pulsa **INICIAR TRANSMISIÓN**. Si activas *Iniciar transmisión al abrir* en Ajustes, este paso se hace solo. El servidor escucha en UDP 12345 y muestra la IP local.
3. **Abre AudioH en Android** y pulsa **CONECTAR**. El teléfono busca el PC en todas las interfaces de red; no hay campo de IP.
4. **Elige la calidad** en el teléfono: Baja latencia, Equilibrado, Alta calidad, Máxima o Personalizado.
5. **Reproduce cualquier cosa en el PC.** El sonido saldrá por el altavoz del teléfono y las líneas del PC reaccionarán al espectro real.

### USB tethering (sin Wi-Fi)

1. Conecta el teléfono por USB.
2. En Android, abre **Tethering USB** desde AudioH y activa el anclaje.
3. En Windows, deja que aparezca la nueva red y pulsa **CONECTAR** en el teléfono.
4. Permite UDP 12345 en el firewall y marca esa red como **Privada**.

> [!TIP]
> Windows puede mostrar el adaptador USB como «Sin acceso a Internet». Es normal: AudioH solo necesita conectividad local.

### Si no conecta

- Comprueba que el PC y el teléfono están en la misma red.
- Permite **UDP 12345** de entrada y salida en el firewall del PC.
- En Linux, comprueba que el cortafuegos no bloquea UDP 12345. Con **UFW**:
  ```bash
  sudo ufw allow 12345/udp comment 'AudioH'
  ```
  Con **firewalld**:
  ```bash
  sudo firewall-cmd --permanent --add-port=12345/udp && sudo firewall-cmd --reload
  ```
- En Linux, verifica que `parec` funciona:
  ```bash
  parec --raw --format=float32le --rate=48000 --channels=2 --device=@DEFAULT_MONITOR@ | wc -c
  ```
- Si Android muestra **«Este no es tu dispositivo habitual»**, es un PC cuya huella no está en el historial del teléfono (por ejemplo, tras cambiar de ordenador o reinstalar el sistema). Acepta solo si reconoces ese PC; también puedes gestionar la lista en **Ajustes → Seguridad**.
- En Android, pulsa **Ajustes → General → Batería sin límites** para abrir el diálogo del sistema y eximir AudioH de la optimización de batería. Si tu fabricante oculta ese diálogo, el botón abre la ficha de AudioH para desactivar la restricción de batería o actividad en segundo plano.
- Si el audio entrecorta, sube el preset a **Alta calidad** o usa USB tethering.
- Windows Defender o SmartScreen pueden advertir al abrir un `.exe` sin firma comercial. El binario se compila desde este código; puedes revisarlo y compilarlo tú mismo.
- El APK de depuración está firmado con la clave de depuración local. Para distribuir actualizaciones crea una clave de release propia (ver abajo).

## Compilar

### Escritorio (Rust + Tauri 2)

Requisitos: Rust estable (probado con 1.98), Tauri CLI 2 y, en Windows, Visual Studio Build Tools con el SDK de Windows. Windows 10/11 ya incluye WebView2; en Linux hace falta WebKitGTK 4.1.

```bash
cargo install tauri-cli --version "^2" --locked
cd desktop-tauri
cargo tauri build
```

El instalador NSIS queda en `desktop-tauri/src-tauri/target/release/bundle/nsis/` y el ejecutable base en `.../release/audioh.exe`. Para generar solo el portable usa `cargo tauri build --no-bundle`.

> Nota de empaquetado: AudioH no usa el updater de Tauri, así que el instalador de esta entrega incluye el ejecutable sin la marca de bundle (`__TAURI_BUNDLE_TYPE_VAR_UNK`). Algunas definiciones de Windows Defender marcan como falso positivo (`Trojan:Win32/Bearfoos.B!ml`) la variante que Tauri parchea para NSIS (`..._NSS`); el binario sin parchear es idéntico salvo esas 3 letras y funciona igual.

En Linux instala las dependencias nativas **en una máquina Linux** (WebKitGTK no se puede cruzar desde Windows):

```bash
# Debian / Ubuntu
sudo apt install build-essential pkg-config libwebkit2gtk-4.1-dev \
  libappindicator3-dev librsvg2-dev patchelf libgtk-3-dev \
  libayatana-appindicator3-dev pulseaudio-utils

# Arch / CachyOS
sudo pacman -S --needed base-devel webkit2gtk-4.1 libappindicator \
  librsvg patchelf gtk3 libpulse

# Compila la AppImage y el instalador tar.gz en dist/
./scripts/build-linux.sh
```

La AppImage aparece en `desktop-tauri/src-tauri/target/release/bundle/appimage/` y los paquetes finales en `dist/AudioH-x86_64.AppImage` y `dist/AudioH-linux-x64.tar.gz`. También puedes ejecutar `cargo tauri build --bundles appimage` (o `--bundles deb`) dentro de `desktop-tauri`.

No se puede generar una AppImage Tauri desde Windows: WebKitGTK es nativo de Linux. Usa una máquina Linux o tu propio flujo de integración continua.

Opus se enlaza estáticamente desde `desktop-tauri/src-tauri/third_party/opus/linux/libopus.a`; no hace falta instalar `libopus-dev` ni el SDK de PulseAudio. El backend lanza `parec` sobre el monitor del dispositivo de salida predeterminado, así que no enlaza contra libpulse.

Flags útiles:

```bash
audioh --debug             # logs de red, captura y diagnóstico
audioh --port 12345        # puerto UDP (el cliente Android usa 12345)
audioh --drop-rate 0.1     # simula 10 % de pérdida de paquetes
audioh --autostart         # empieza a escuchar sin pulsar el botón (pruebas)
```

### Android

Requisitos: **JDK 17** (JDK 21+ puede fallar con Gradle 8.10), Android SDK 34, NDK `25.1.8937393`, CMake `3.22.1`. Oboe y Opus se descargan con CMake en la primera compilación.

```bash
cd android
echo "sdk.dir=/ruta/a/Android/Sdk" > local.properties
./gradlew :app:assembleDebug
```

APK de depuración: `android/app/build/outputs/apk/debug/app-debug.apk`.

Si el wrapper de Gradle falla en Windows por la ruta con espacios, invócalo directamente:

```powershell
java -cp gradle\wrapper\gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :app:assembleDebug
```

### Firma de release Android

Crea un keystore y un `android/keystore.properties` (nunca lo subas al repositorio):

```properties
storeFile=audioh-release.keystore
storePassword=...
keyAlias=audioh
keyPassword=...
```

Después:

```bash
cd android
./gradlew :app:assembleRelease
```

Sin material de firma, la variante release falla a propósito para no publicar un APK sin firmar.

## Cómo está hecho

```
┌──────────────────── PC (Windows / Linux) ────────────────────┐
│  WASAPI loopback  /  monitor PulseAudio                     │
│            │                                                 │
│            ▼                                                 │
│  mezcla a estéreo + remuestreo a 48 kHz                     │
│            │                                                 │
│            ▼                                                 │
│  Opus CBR 20 ms  ──►  cabecera v9  ──►  UDP 12345           │
│  (caché de reenvío)                        │                 │
└────────────────────────────────────────────┼─────────────────┘
                                             │ LAN
┌──────────────────────── Android ───────────▼─────────────────┐
│  socket UDP 12345  ──►  decodificador Opus nativo            │
│                              │                               │
│                              ▼                               │
│  búfer adaptativo + PLC  ──►  Oboe (exclusivo / baja latencia)│
└───────────────────────────────────────────────────────────────┘
```

### Protocolo

La sesión usa un handshake v10 y conserva la cabecera de audio v9 del proyecto AS2P. Todos los enteros van en little-endian. El PC y el APK deben actualizarse juntos: un cliente antiguo no puede descifrar la sesión.

| Mensaje | Dirección | Contenido |
|---|---|---|
| `AS2P_DISCOVER` | Android → PC | anuncio de búsqueda por broadcast |
| `AS2P_OFFER` | PC → Android | versión, clave efímera P-256, nonce, identidad y firma ECDSA |
| `AS2P_CONNECT` | Android → PC | clave efímera, nonce de vuelta, nonce propio y calidad inicial |
| `AS2P_READY` | PC → Android | confirmación cifrada de sesión |
| `AS2P_CTL2` | ambos | sobre cifrado para config/resend/stats/alive/goodbye |
| `AS2P_AUDIO` | PC → Android | cabecera v9 de 38 B + payload Opus cifrado |
| `AS2P_CONFIG` | Android → PC | bitrate (i32) + complejidad (u8), dentro de `AS2P_CTL2` |
| `AS2P_RESEND` | Android → PC | tick de medios perdido (u64), dentro de `AS2P_CTL2` |
| `AS2P_STATS` | Android → PC | latencia, tardíos, pérdida y underruns, dentro de `AS2P_CTL2` |
| `AS2P_ALIVE` | Android → PC | latido de sesión, dentro de `AS2P_CTL2` |
| `AS2P_GOODBYE` | ambos | cierre limpio, dentro de `AS2P_CTL2` |

Oferta firmada:

```
 0..10   "AS2P_OFFER"
10       versión de protocolo (10)
11..76   clave pública efímera del PC (P-256 sin comprimir)
76..92   nonce del servidor
92..157  clave pública de identidad del PC
157..159 longitud de la firma (u16)
159..    firma ECDSA SHA-256 en DER sobre "AS2P-OFFER-V10" + claves + nonce
```

`AS2P_CONNECT` devuelve el nonce del servidor y añade 65 B de clave efímera, 16 B de nonce de cliente, bitrate i32 y complejidad u8. Con ECDH P-256 y HKDF-SHA256 se derivan dos claves AES-256-GCM, una por sentido.

Cabecera de audio:

```
 0..10   "AS2P_AUDIO"
10..18   media_tick    u64   contador monótono, 20 ms por tick
18..26   send_ts_ms    u64   reloj de pared del emisor
26..34   flags         u64   bit 0 = retransmisión
34..38   seq           u32   orden de transmisión
38..     payload Opus cifrado (AES-256-GCM, tag de 16 B incluido)
```

El nonce de audio se deriva del `media_tick`; el AAD autentica prefijo, tick y timestamp. Los flags y la secuencia quedan fuera del AEAD para poder reenviar el mismo ciphertext desde la caché sin reutilizar un nonce con otro texto. El receptor decide si un paquete llega tarde usando `media_tick`, no la hora de llegada.

### Búfer adaptativo

La app Android usa un controlador de cinco estados. La latencia solo sube cuando se confirma un underrun y vuelve a bajar cuando el enlace se estabiliza:

`Normal → PreHolding → Holding → PreEmptying → Emptying → Normal`

El receptor pide los ticks perdidos al emisor, que mantiene una caché de 128 paquetes. El reenvío cuesta cero ancho de banda cuando no se pierde nada.

## Estructura del proyecto

```
AudioH/
├─ assets/                 Iconos maestros y derivados (scripts/generate-icons.py)
├─ desktop-tauri/          Emisor Windows/Linux (Rust + Tauri 2)
│  ├─ src/                 Interfaz HTML/CSS/JS
│  ├─ src-tauri/src/       Backend Rust: audio, red, ventana y bandeja
│  ├─ src-tauri/third_party/ Opus estático para Linux (licencia BSD)
│  └─ tests/               Prueba de protocolo contra el servidor real
├─ desktop/                Versión anterior en Slint (legado, no empaquetada)
├─ android/                Receptor Android (Kotlin + Compose + C++/Oboe)
│  └─ app/src/main/
│     ├─ kotlin/…          UI, servicio en primer plano y redes
│     ├─ cpp/              Decodificador Opus y búfer adaptativo
│     └─ res/              Iconos, tema y recursos
├─ docs/                   Capturas y documentación
├─ packaging/              .desktop, notas y textos de distribución
├─ LICENSE                 Licencia propietaria de AudioH
├─ THIRD_PARTY_NOTICES.md  Avisos y licencias de componentes de terceros
├─ SECURITY.md             Modelo de confianza y hardening
├─ scripts/                Empaquetado Windows, Linux y AppImage
└─ tools/                  Utilidades de iconos
```

## Pruebas

```bash
# Backend Tauri: audio, red, encoder, espectro y controles locales
cd desktop-tauri/src-tauri
cargo test

# Prueba de protocolo cifrada contra una instancia real (Node.js 18+)
cargo run -- --port 12346 --autostart
# en otra terminal:
node ../tests/protocol_smoke.mjs 12346 127.0.0.2

# Android: tests de JVM, incluidos los vectores P-256/HKDF/AES-GCM compartidos con Rust
cd android
./gradlew testDebugUnitTest
```

La prueba de protocolo verifica la firma de la oferta, ECDH P-256, HKDF-SHA256, el descifrado real del audio y del control, la cabecera v9, la monotonicidad de ticks y secuencias, el reenvío cifrado bajo petición y una tasa de suministro de 50 tramas/s. Los vectores de `desktop-tauri/tests/secure_vectors.mjs` comprueban que Rust y Kotlin derivan las mismas claves.

## Créditos

AudioH se basa e inspira en el proyecto open source **PC Audio Stream to Phone (AS2P)** de Anton (https://github.com/anton1615/PC-Audio-Stream-to-Phone), publicado bajo licencia MIT, pero con el toque personal y las características propias de Hovilden. Se ha reescrito la interfaz de escritorio en **Rust + Tauri 2**, añadido soporte para Linux, rediseñado la app Android, añadido el cifrado de sesión, el control remoto de volumen y el refuerzo de audio, entre otras mejoras. El motor nativo de decodificación, el búfer adaptativo y el protocolo v9 conservan la lógica probada del proyecto original.

La interfaz de escritorio toma inspiración visual de **WiFi Audio Streaming (Desktop)** de Marco Morosi y de **AccessH** (Tauri 2) para la estructura de ventana, bandeja y ajustes. No se ha reutilizado su código; WiFi Audio Streaming se distribuye bajo EUPL.

El analizador de espectro ligero (FFT radix-2, 40 bandas, ataque instantáneo y 50 fps) y parte de los principios de seguridad, rendimiento y tema oscuro se adaptaron de **Crimson.Hov 0.91.6**, con su guía de diseño como referencia. Se mantiene el lenguaje visual propio de AudioH.

El icono, el avatar del creador y el arte originales de AudioH son propiedad de Hovilden y se incluyen en la aplicación; no se ceden para su reutilización fuera de ella.

La interfaz Android usa **Manrope**, distribuida bajo SIL Open Font License; el aviso está en `android/third_party/Manrope-OFL.txt`. El loader de espera (escritorio y Android) está adaptado del elemento **«Tricky Turtle» de Smit-Prajapati** publicado en Uiverse.io; la ficha del componente y Uiverse.io lo publican bajo licencia MIT, que permite usar, modificar y distribuir libremente el código. El aviso completo se incluye con la aplicación en `Uiverse-Loader-MIT.txt` (y `android/third_party/Uiverse-Loader-MIT.txt` en el repositorio).

El binario Linux enlaza estáticamente una compilación de **Opus** de Xiph.Org
(licencia BSD). Su aviso de copyright está en `desktop-tauri/src-tauri/third_party/opus/COPYRIGHT`.

El detalle de las licencias de todos los componentes de terceros está en [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Licencia

**Licencia Propietaria de AudioH v1.0 — Todos los derechos reservados.**

El código fuente original de AudioH, sus binarios oficiales, iconos, avatar,
textos, documentación e identidad visual son propiedad de Hovilden. El
repositorio es público únicamente para consulta y transparencia, y los
instaladores oficiales se ofrecen para uso personal y no comercial. **No está
permitido copiar, modificar, reutilizar, redistribuir, publicar forks ni crear
obras derivadas sin autorización previa por escrito de Hovilden.** AudioH no es
software libre ni de código abierto.

Los componentes de terceros (AS2P, Manrope, Opus, Oboe, AndroidX/Compose,
Rust/Tokio/Tauri, WebView2 y el loader de Uiverse) mantienen sus propias
licencias, que no se ven modificadas por la licencia de AudioH. Consulta el
texto completo en [LICENSE](LICENSE) y los avisos en
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Para permisos o licencias
comerciales, contacta con Hovilden en https://linktr.ee/hovil.
