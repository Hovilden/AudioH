# Seguridad de AudioH

AudioH es un emisor local de audio: el PC escucha UDP 12345 y el teléfono
se conecta por descubrimiento automático. **No usa cuentas, nube ni servidores
externos.** Desde la versión 1.0 el audio y el control viajan cifrados con
AES-256-GCM y la oferta del PC va firmada con una identidad persistente.

## Modelo de confianza

- La persona que usa el PC controla la aplicación.
- El sistema operativo y el perfil de usuario son confiables.
- La red local **no se considera confiable por defecto**.
- El receptor Android se empareja por proximidad y confianza en el primer uso
  (TOFU), no con una cuenta ni un código de emparejamiento.
- El APK de esta entrega es de depuración y no debe distribuirse como release.

## Diseño criptográfico

| Pieza | Implementación |
|---|---|
| Intercambio de claves | ECDH efímero sobre NIST P-256. El PC genera una clave por sesión de escucha; Android genera una por conexión. |
| Derivación | HKDF-SHA256 con sal `nonce_servidor || nonce_cliente` y etiquetas distintas para cada sentido. |
| Audio | AES-256-GCM. Nonce de 96 bits derivado del `media_tick`; AAD = prefijo + tick + timestamp. |
| Control | AES-256-GCM con nonce aleatorio de 96 bits dentro del sobre `AS2P_CTL2`. |
| Identidad del PC | Clave ECDSA P-256 persistente en `%APPDATA%\AudioH\identity.key`. Firma la oferta y demuestra posesión de la identidad. |
| Historial de confianza en Android | Las identidades aceptadas se guardan en `SharedPreferences` con huella SHA-256 corta, última IP, última conexión y número de conexiones. Una identidad nueva muestra «Este no es tu dispositivo habitual» y solo continúa con confirmación explícita; la primera conexión sigue siendo TOFU. |
| Claves de sesión | Solo en memoria; se descartan al desconectar. No se escriben en disco. |

El prefijo, el tick, el timestamp y la secuencia siguen visibles para la
telemetría y el reenvío, pero el contenido Opus y los comandos quedan
autenticados y cifrados. Un paquete manipulado falla la etiqueta GCM.

## Defensas implementadas

| Defensa | Detalle |
|---|---|
| Solo IPv4 de red local | El servidor descarta direcciones públicas, multicast, `0.0.0.0` y otras fuentes que no sean privadas, loopback, link-local o CGNAT. |
| Solo una IP (opcional) | En Ajustes se puede fijar la IPv4 del teléfono. Cualquier otro origen se ignora antes del handshake. |
| Un solo cliente | El destino se fija con `AS2P_DISCOVER`/`AS2P_CONNECT`; una oferta de otra IP no puede secuestrar la sesión. |
| Control autenticado | Stats/resend/alive/config/goodbye solo se aceptan desde la IP emparejada y dentro de un sobre AES-GCM válido. Android usa sockets efímeros, por eso se valida la IP y no el puerto. |
| Límite de control | Ventana fija de 300 paquetes de control por segundo; el audio va por su propio reloj de 20 ms. |
| Socket exclusivo en Windows | No se activa `SO_REUSEADDR` en Windows, evitando que otro proceso comparta el puerto. |
| Timeout | Una sesión sin actividad durante 5 s vuelve a escucha y libera el cliente. |
| Handshake con timeout | Android abandona un CONNECT sin READY/audio a los 5 s y vuelve a buscar. |
| Instancia única | El plugin de Tauri evita dos servidores AudioH en la misma sesión. |
| CSP estricta | El WebView solo carga recursos locales; no hay contenido remoto ni `eval` en la aplicación final. |
| Permisos mínimos | La ventana solo tiene permisos de núcleo y `startDragging`; no se exponen plugins innecesarios. |
| Instalador por usuario | NSIS instala en el perfil actual, sin elevar privilegios. |
| Sin secretos compartidos | No hay tokens, cuentas ni telemetría; la identidad y la configuración son locales. |
| UI honesta | La interfaz indica «red local · UDP 12345 · AES-256-GCM». |

## Riesgos residuales

1. **Primer uso (TOFU).** Si alguien intercepta activamente la primera conexión
   en una red hostil, podría hacerse pasar por el PC y quedar guardado en el
   historial. A partir de ahí, una identidad distinta dispara el aviso «Este no
   es tu dispositivo habitual», pero no existe un código de emparejamiento que
   autentique ese primer contacto.
2. **Suplantación o inundación de IP en LAN.** La validación por IP y el AEAD
   impiden inyectar comandos válidos o descifrar el audio, pero no evitan que
   un atacante falsifique la IP de origen o inunde UDP 12345. El límite de
   control reduce el impacto, no es una defensa DDoS.
3. **Robo de la identidad del PC.** Quien lea `identity.key` puede firmar
   ofertas en nombre del PC. Las claves de sesión son efímeras, así que el
   audio de sesiones pasadas no se recupera con esa clave.
4. **Borrado o cambio de la identidad.** Si se elimina `%APPDATA%\AudioH\identity.key`
   (o se cambia de ordenador), Android mostrará el aviso de ordenador nuevo y
   pedirá confirmación antes de añadir la nueva identidad al historial. El
   usuario debe aceptar solo si reconoce el cambio.
5. **Firewall mal configurado.** Si se abre UDP 12345 a Internet, el filtro de
   red local reduce pero no elimina la exposición.
6. **APK debug.** Está firmado con la clave de depuración; no es una cadena de
   distribución segura.
7. **Metadatos visibles.** IP, puertos, identidad pública y tiempos siguen siendo
   observables en la LAN aunque el contenido esté cifrado.
8. **Replay de descubrimiento/CONNECT.** Un tercero puede repetir paquetes de
   handshake para provocar un fallo de conexión. No obtiene claves ni audio.
9. **WebView2.** Usa el runtime del sistema; mantenlo actualizado.
10. **Dependencias del sistema en Linux.** La AppImage incluye WebKitGTK y GTK,
    pero requiere FUSE 2 (o `--appimage-extract-and-run`) y PulseAudio o
    PipeWire con `parec`; el instalador `.tar.gz` usa las bibliotecas del
    sistema. El cortafuegos debe permitir UDP 12345 en la red local.

## Recomendaciones de uso

- Usa la app solo en una red de confianza (casa, hotspot propio, USB tethering).
- Si el teléfono tiene IP fija o reservada, activa **Solo una IP** en Ajustes.
  Si cambia la IP del teléfono, actualízala o desactiva el filtro.
- Mantén el firewall de Windows en modo privado y permite UDP 12345 solo en esa
  red. En Linux permite UDP 12345 en UFW o firewalld solo para la red local.
- Cierra la transmisión cuando no la uses.
- Si aparece «Este no es tu dispositivo habitual», pulsa Cancelar salvo que
  reconozcas ese PC (por ejemplo, tras cambiar de equipo o reinstalar el
  sistema). Revisa u olvida dispositivos concretos en Ajustes → Seguridad.
- Para distribuir el APK, genera una clave release propia y revisa el binario.
- Conserva `%APPDATA%\AudioH\identity.key` con permisos de tu usuario; no lo
  copies a equipos compartidos.

## Referencias de diseño

La revisión de seguridad sigue los principios de **Crimson.Hov 0.91.6**
(modelo de confianza local, límites explícitos, CSP, mínimo privilegio y
rendimiento de lo oculto), adaptados al transporte UDP de AudioH. El diseño
criptográfico usa primitivas estándar: P-256, HKDF-SHA256 y AES-256-GCM.
