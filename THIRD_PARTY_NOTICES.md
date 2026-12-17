# Avisos de terceros / Third-party notices

AudioH se distribuye bajo la **Licencia Propietaria de AudioH** (consulta
[LICENSE](LICENSE)). Esa licencia solo cubre el trabajo original de Hovilden.
Los siguientes componentes de terceros conservan sus propias licencias y se
incluyen o adaptan conforme a ellas. Nada de lo dispuesto en la licencia de
AudioH limita los derechos que esas licencias otorgan sobre sus respectivos
componentes.

## Componentes incluidos o adaptados

| Componente | Autor / origen | Licencia | Aviso en el repositorio |
|---|---|---|---|
| **PC Audio Stream to Phone (AS2P)** | Anton — https://github.com/anton1615/PC-Audio-Stream-to-Phone | MIT | Texto completo más abajo |
| **Loader «Tricky Turtle» («Loader»)** | Smit-Prajapati (Smit Prajapati) — https://uiverse.io/Smit-Prajapati/tricky-turtle-16 | MIT | `android/third_party/Uiverse-Loader-MIT.txt` (incluido también como `Uiverse-Loader-MIT.txt` en escritorio, APK y ZIP portable) |
| **Tipografía Manrope** | Mikhail Sharanda | SIL Open Font License 1.1 | `android/third_party/Manrope-OFL.txt` (incluido también como `Manrope-OFL.txt` / `MANROPE-OFL`) |
| **Opus** | Xiph.Org Foundation | BSD de 3 cláusulas | `desktop-tauri/src-tauri/third_party/opus/COPYRIGHT` (incluido también como `OPUS-COPYRIGHT`) |
| **Oboe** | Google | Apache-2.0 | Dependencia descargada por CMake al compilar Android |
| **Rust, Tokio, Tauri, Serde, aes-gcm, p256, hkdf, sha2, rand, mslnk y demás crates** | Respectivos autores | MIT / Apache-2.0 | Licencias en cada crate de Cargo |
| **Kotlin, AndroidX, Jetpack Compose y Material 3** | JetBrains / Google / Open Handset Alliance | Apache-2.0 | Licencias en los artefactos de Gradle |
| **Microsoft Edge WebView2** | Microsoft | Términos de Microsoft | Runtime del sistema; el instalador incluye el bootstrapper oficial de Microsoft |

AudioH se basa e inspira en AS2P (MIT) con el toque personal y las
características propias de Hovilden. Se han reescrito la interfaz de
escritorio, la aplicación Android, el cifrado de sesión, el control remoto de
volumen y el refuerzo de audio. El motor nativo de decodificación, el búfer
adaptativo y la lógica del protocolo v9 conservan lógica del proyecto original
y, por tanto, el aviso MIT de AS2P se mantiene y se reproduce a continuación.

Otras inspiraciones visuales o de estructura (WiFi Audio Streaming (Desktop)
de Marco Morosi, AccessH y Crimson.Hov) no aportan código reutilizado según
lo documentado en el README.

## AS2P — MIT License

```
MIT License

Copyright (c) 2026 Anton

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Nota

La licencia de AS2P y las licencias de los demás componentes de terceros se
aplican únicamente a esos componentes. El resto del código, la interfaz, los
iconos, los textos y los binarios originales de AudioH son propiedad de
Hovilden y están protegidos por la Licencia Propietaria de AudioH.
