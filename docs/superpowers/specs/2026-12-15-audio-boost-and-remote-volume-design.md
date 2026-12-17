# AudioH 1.4.0 — Refuerzo de audio y volumen remoto

## Intención

El teléfono se queda corto de volumen incluso al máximo. Se añaden dos controles
en la pantalla de inicio del escritorio, entre los indicadores (latencia, bitrate,
paquetes) y los pasos:

- **Volumen del teléfono**: cambia el volumen multimedia real de Android desde el PC.
- **Refuerzo**: aplica ganancia extra al audio capturado antes de Opus, con un
  limitador suave para evitar saturación.

El refuerzo es lo que permite superar el máximo del teléfono; el volumen remoto
sirve para ajustar o bajar sin tocar el móvil.

## Alcance

- Escritorio: dos sliders compactos en la página principal; el refuerzo se guarda
  en `settings.json` y se aplica al iniciar cada transmisión.
- Android: obedece el comando cifrado de volumen, aplica el cambio al stream
  multimedia del sistema y devuelve su volumen actual al PC para mantener el
  slider sincronizado.
- Sin cambios en el transporte: se usan los paquetes de control AEAD existentes.
- Sin controles nuevos en Android; el volumen se gestiona desde el PC.

## Protocolo

- PC → Android: `AS2P_VOLSET` + 1 byte (porcentaje 0–100).
- Android → PC: `AS2P_VOLSTATE` + 1 byte (porcentaje actual 0–100).
- Android envía su estado al completar READY y cada vez que cambia el volumen
  multimedia (botones del teléfono incluidos).
- El PC solo acepta estos paquetes de la IP emparejada y con la sesión ya cifrada.

## Refuerzo

- Rango 0 a +12 dB, paso de 1 dB, por defecto 0 dB.
- Se aplica en el PC tras el fader y antes de Opus.
- Limitador estático suave: transparente por debajo de 0.95 de amplitud; por
  encima comprime progresivamente hacia 1.0, sin clipping duro.
- Se persiste como `boost_db` en la configuración del escritorio.

## Interfaz

En la página de inicio, sección `audio-controls` de dos columnas:

```
VOLUMEN DEL TELÉFONO            REFUERZO
[——————●——————] 62%             [——————●——————] +4 dB
```

- El volumen del teléfono queda deshabilitado y muestra `—` sin conexión.
- El refuerzo siempre está disponible.
- Se respeta el estilo Crimson, los sliders nativos con `accent-color` y la
  escala de fuente personalizada.

## Errores y límites

- Si Android rechaza el cambio de volumen (política de no molestar), se ignora
  sin cortar el audio.
- El comando de volumen no se reintenta; el siguiente movimiento del slider o el
  estado devuelto por el teléfono corrige la posición.
- En Android 5.1 no se puede probar; la app requiere Android 9+.

## Verificación

- Tests Rust del limitador: 0 dB transparente, ninguna muestra supera 1.0,
  el refuerzo aumenta el nivel.
- Test de codificación/parseo de los mensajes de volumen.
- Compilación Android y pruebas unitarias existentes.
- Smoke del protocolo cifrado a 50 fps.
- Instalador: instalar, ejecutar, desinstalar.
