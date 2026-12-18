package com.audioh.app

import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.audioh.app.latency.LatencyMode

@Composable
fun AudioHDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalAudioHPalette.current
    val shape = RoundedCornerShape(palette.heroCorner)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 660.dp)
                    .clip(shape)
                    .background(palette.surface)
                    .border(1.dp, palette.border, shape)
            ) {
                Column(
                    modifier = Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Box(
                        Modifier
                            .width(34.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(palette.accent)
                    )
                    Spacer(Modifier.height(11.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            color = palette.text,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(palette.controlCorner))
                                .background(palette.surface2)
                                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                                .semantics { contentDescription = "Cerrar" }
                                .clickable(role = Role.Button) { onDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            AudioHIcon(AudioHIconKind.CLOSE, palette.muted, size = 14.dp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    content()
                }
            }
        }
    }
}

@Composable
fun TrustRequestDialog(
    request: PendingTrustRequest,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    AudioHDialog(title = "Ordenador nuevo", onDismiss = onReject) {
        Text(
            text = "Este no es tu dispositivo habitual.",
            color = palette.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = buildString {
                append("Se ha encontrado un ordenador en tu red local (${request.address}) ")
                if (request.knownDevices > 0) {
                    append("que no coincide con ")
                    append(
                        if (request.knownDevices == 1) "tu dispositivo compatible"
                        else "tus ${request.knownDevices} dispositivos compatibles"
                    )
                    append(" de tu historial.\n\n")
                } else {
                    append("que aún no está en tu historial de dispositivos compatibles.\n\n")
                }
                append("¿Deseas confiar en este ordenador y conectarte a él?")
            },
            color = palette.muted,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(palette.corner))
                .background(palette.surface2)
                .border(1.dp, palette.border, RoundedCornerShape(palette.corner))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column {
                Text(
                    text = "HUELLA DEL ORDENADOR",
                    color = palette.muted,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.2.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = request.fingerprint,
                    color = palette.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Si no reconoces este ordenador o no estás en una red de confianza, pulsa Cancelar. No se guardará en tu historial.",
            color = palette.muted.copy(alpha = 0.8f),
            fontSize = 9.sp,
            lineHeight = 14.sp
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(palette.controlCorner))
                    .background(palette.surface2)
                    .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                    .clickable { onReject() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "CANCELAR",
                    color = palette.muted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(palette.controlCorner))
                    .background(palette.accent)
                    .clickable { onAccept() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "CONFIAR Y CONECTAR",
                    color = palette.onAccent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun HelpDialog(onDismiss: () -> Unit) {
    val palette = LocalAudioHPalette.current
    AudioHDialog(title = "Cómo conectar AudioH", onDismiss = onDismiss) {
        Text(
            text = "Sin cuentas ni nube: el audio viaja directo por tu red local.",
            color = palette.muted,
            fontSize = 11.sp,
            lineHeight = 16.sp
        )
        Spacer(Modifier.height(14.dp))
        NumberedStep(1, "Abre AudioH en el PC", "El servidor arranca y muestra su IP local.", palette.accent)
        NumberedStep(2, "Misma red", "Wi-Fi, punto de acceso del teléfono o USB tethering.", palette.accent)
        NumberedStep(3, "Pulsa Conectar", "El teléfono encuentra el PC por UDP y empieza a sonar.", palette.accent)
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(palette.corner))
                .background(palette.accent.copy(alpha = 0.10f))
                .border(1.dp, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(palette.corner))
                .padding(12.dp)
        ) {
            Column {
                Text(
                    text = "CONSEJO USB",
                    color = palette.accent,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.3.sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Si el Wi-Fi falla, activa USB tethering y vuelve a conectar. No consume datos móviles y suele dar la menor latencia.",
                    color = palette.text.copy(alpha = 0.78f),
                    fontSize = 10.sp,
                    lineHeight = 15.sp
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "UDP 12345 · Opus 48 kHz · AES-256-GCM\nSi no conecta, permite UDP 12345 en el firewall del PC.",
            color = palette.muted.copy(alpha = 0.8f),
            fontSize = 9.sp,
            lineHeight = 14.sp
        )
    }
}

@Composable
private fun NumberedStep(number: Int, title: String, detail: String, accent: Color) {
    val palette = LocalAudioHPalette.current
    Row(modifier = Modifier.padding(vertical = 4.dp)) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.12f))
                .border(1.dp, accent.copy(alpha = 0.3f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(number.toString(), color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = palette.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = palette.muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
fun ColorPickerDialog(
    initialColor: Color,
    onDismiss: () -> Unit,
    onApply: (Color) -> Unit
) {
    val palette = LocalAudioHPalette.current
    val initialHsv = remember(initialColor) {
        FloatArray(3).also { AndroidColor.colorToHSV(initialColor.toArgbCompat(), it) }
    }
    var hue by remember { mutableStateOf(initialHsv[0]) }
    var saturation by remember { mutableStateOf(initialHsv[1]) }
    var brightness by remember { mutableStateOf(initialHsv[2]) }
    val hueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val previewColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness)))

    AudioHDialog(title = "Color de acento", onDismiss = onDismiss) {
        Text(
            text = "Toca la paleta para elegir el acento de AudioH. Se guarda en este dispositivo.",
            color = palette.muted,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(palette.corner))
                .background(hueColor)
                .border(1.dp, palette.border, RoundedCornerShape(palette.corner))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        saturation = (offset.x / size.width).coerceIn(0f, 1f)
                        brightness = (1f - offset.y / size.height).coerceIn(0f, 1f)
                    }
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val knob = Offset(saturation * size.width, (1f - brightness) * size.height)
                drawCircle(previewColor, 7.dp.toPx(), knob)
                drawCircle(Color.White, 10.dp.toPx(), knob, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "MATIZ",
            color = palette.muted,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.2.sp
        )
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        hue = (offset.x / size.width * 360f).coerceIn(0f, 360f)
                    }
                }
        ) {
            drawRect(
                Brush.horizontalGradient(
                    listOf(
                        Color.Red, Color.Yellow, Color.Green,
                        Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                    )
                )
            )
            drawCircle(
                color = Color.White,
                radius = 8.dp.toPx(),
                center = Offset(hue / 360f * size.width, size.height / 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(previewColor)
                    .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = accentHex(previewColor),
                color = palette.text,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "VISTA PREVIA",
                color = palette.muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(palette.controlCorner))
                    .background(palette.surface2)
                    .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                    .clickable { onDismiss() },
                contentAlignment = Alignment.Center
            ) {
                Text("CANCELAR", color = palette.muted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(palette.controlCorner))
                    .background(previewColor)
                    .clickable { onApply(previewColor) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "APLICAR",
                    color = if (previewColor.luminance() > 0.58f) Color(0xFF111318) else Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

@Composable
fun AdvancedDialog(
    prefs: SharedPreferences,
    serviceActive: Boolean,
    onDismiss: () -> Unit,
    onApplied: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    var bitrate by remember { mutableStateOf(prefs.getInt("adv_bitrate", 160000)) }
    var complexity by remember { mutableStateOf(prefs.getInt("adv_complexity", 8).toFloat()) }
    var bufferSize by remember { mutableStateOf(prefs.getInt("adv_buffer_size", 4).toFloat()) }
    var pcmTarget by remember { mutableStateOf(prefs.getInt("adv_pcm_target", 2).toFloat()) }
    var catchup by remember { mutableStateOf(prefs.getInt("adv_catchup", 1).toFloat()) }
    var plcEnabled by remember { mutableStateOf(prefs.getBoolean("plc_enabled", true)) }
    val bitrates = listOf(32000, 48000, 64000, 96000, 128000, 160000, 192000, 256000, 320000)

    AudioHDialog(title = "Ajustes personalizados", onDismiss = onDismiss) {
        Text(
            text = "Afina el códec y el búfer para tu red. Los cambios se aplican al instante si hay una sesión activa.",
            color = palette.muted,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ocultación de pérdidas", color = palette.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("PLC suaviza los huecos del enlace", color = palette.muted, fontSize = 9.sp)
            }
            Switch(
                checked = plcEnabled,
                onCheckedChange = { plcEnabled = it },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = palette.accent,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = palette.border
                )
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("Bitrate · ${bitrate / 1000} kbps", color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            bitrates.forEach { value ->
                val selected = value == bitrate
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(palette.tileCorner))
                        .background(if (selected) palette.accent.copy(alpha = 0.16f) else palette.surface2)
                        .border(
                            1.dp,
                            if (selected) palette.accent.copy(alpha = 0.6f) else palette.border,
                            RoundedCornerShape(palette.tileCorner)
                        )
                        .clickable { bitrate = value }
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "${value / 1000}k",
                        color = if (selected) palette.accent else palette.muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SliderRow("Complejidad", "${complexity.toInt()}", "0 = más liviano · 10 = mejor calidad") {
            Slider(
                value = complexity,
                onValueChange = { complexity = it },
                valueRange = 0f..10f,
                steps = 9,
                colors = accentSliderColors(palette)
            )
        }
        SliderRow("Búfer total", "${bufferSize.toInt()} frames", "≈ ${bufferSize.toInt() * 20} ms de margen") {
            Slider(
                value = bufferSize,
                onValueChange = {
                    bufferSize = it
                    if (pcmTarget > it) pcmTarget = it
                },
                valueRange = 1f..20f,
                steps = 18,
                colors = accentSliderColors(palette)
            )
        }
        SliderRow("Pre-decode PCM", "${pcmTarget.toInt()} frames", "Recomendado: 2. Más = más estabilidad de CPU") {
            Slider(
                value = pcmTarget.coerceAtMost(bufferSize),
                onValueChange = { pcmTarget = it },
                valueRange = 1f..bufferSize.coerceAtLeast(1f),
                steps = (bufferSize.toInt() - 2).coerceAtLeast(0),
                colors = accentSliderColors(palette)
            )
        }
        SliderRow("Catch-up", "+${catchup.toInt()} frames", "Recupera margen cuando la red se estabiliza") {
            Slider(
                value = catchup,
                onValueChange = { catchup = it },
                valueRange = 1f..10f,
                steps = 8,
                colors = accentSliderColors(palette)
            )
        }
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(Brush.horizontalGradient(listOf(palette.accent.copy(alpha = 0.78f), palette.accent)))
                .clickable {
                    prefs.edit().apply {
                        putString("latency_mode", LatencyMode.CUSTOM_SETTING.name)
                        putInt("adv_bitrate", bitrate)
                        putInt("adv_complexity", complexity.toInt())
                        putInt("adv_buffer_size", bufferSize.toInt())
                        putInt("adv_pcm_target", pcmTarget.toInt())
                        putInt("adv_catchup", catchup.toInt())
                        putBoolean("plc_enabled", plcEnabled)
                        apply()
                    }
                    AudioService.setModeOffline(LatencyMode.CUSTOM_SETTING)
                    AudioService.updatePlcEnabled(plcEnabled)
                    AudioService.applyAdvancedSettings(
                        bitrate,
                        complexity.toInt(),
                        bufferSize.toInt(),
                        pcmTarget.toInt(),
                        catchup.toInt()
                    )
                    onApplied()
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (serviceActive) "APLICAR AHORA" else "GUARDAR AJUSTES",
                color = palette.onAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.3.sp
            )
        }
    }
}

@Composable
fun SliderRow(title: String, value: String, hint: String, content: @Composable () -> Unit) {
    val palette = LocalAudioHPalette.current
    Column(Modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(value, color = palette.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(hint, color = palette.muted.copy(alpha = 0.75f), fontSize = 8.sp, lineHeight = 12.sp)
        content()
    }
}

@Composable
fun accentSliderColors(palette: AudioHPalette) = SliderDefaults.colors(
    thumbColor = palette.accent,
    activeTrackColor = palette.accent,
    inactiveTrackColor = palette.border,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent
)

internal fun Color.toArgbCompat(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(),
    (red * 255).toInt(),
    (green * 255).toInt(),
    (blue * 255).toInt()
)

internal fun accentHex(color: Color): String =
    String.format("#%06X", 0xFFFFFF and color.toArgbCompat())
