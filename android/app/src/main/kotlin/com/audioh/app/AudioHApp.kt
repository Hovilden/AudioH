package com.audioh.app

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.audioh.app.latency.LatencyMode
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class PresetOption(
    val mode: LatencyMode,
    val title: String,
    val detail: String
)

private val PRESETS = listOf(
    PresetOption(LatencyMode.LOW_LATENCY, "Baja latencia", "40 ms · 96 kbps"),
    PresetOption(LatencyMode.BALANCE, "Equilibrado", "80 ms · 196 kbps"),
    PresetOption(LatencyMode.HIGH_QUALITY, "Alta calidad", "120 ms · 256 kbps"),
    PresetOption(LatencyMode.BEST_QUALITY, "Máxima", "160 ms · 320 kbps")
)

@Composable
fun AudioHApp(
    settings: AppearanceSettings,
    onSettingsChange: (AppearanceSettings) -> Unit,
    prefs: android.content.SharedPreferences
) {
    val context = LocalContext.current
    val palette = LocalAudioHPalette.current
    val haptics = LocalHapticFeedback.current
    val serviceState by AudioService.serviceState.collectAsState()
    val isSearching by AudioService.isSearchingFlow.collectAsState()
    val latency by AudioService.latencyFlow.collectAsState()
    val currentMode by AudioService.latencyModeFlow.collectAsState()
    val serverIp by AudioService.serverAddressFlow.collectAsState()
    val linkStats by AudioService.linkStatsFlow.collectAsState()
    val securityNotice by AudioService.securityNoticeFlow.collectAsState()
    val pendingTrust by AudioService.pendingTrustFlow.collectAsState()

    var showSettings by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var trustVersion by remember { mutableStateOf(0) }

    val connected = serviceState && !isSearching && serverIp != null

    val selectMode: (LatencyMode) -> Unit = { mode ->
        prefs.edit().putString("latency_mode", mode.name).apply()
        AudioService.setModeOffline(mode)
        if (serviceState) {
            context.startService(Intent(context, AudioService::class.java).apply {
                action = AudioService.ACTION_UPDATE_MODE
                putExtra(AudioService.EXTRA_MODE, mode.name)
            })
        }
        if (mode == LatencyMode.CUSTOM_SETTING) {
            showAdvanced = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        AudioHBackground(palette, Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            Header(
                accent = palette.accent,
                onSettings = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    showSettings = true
                }
            )

            if (securityNotice != null) {
                Spacer(Modifier.height(12.dp))
                SecurityBanner(message = securityNotice!!, accent = palette.accent)
            }

            Spacer(Modifier.height(16.dp))
            HeroCard(
                accent = palette.accent,
                active = serviceState,
                connected = connected,
                searching = isSearching,
                clientIp = serverIp,
                latency = latency
            )

            Spacer(Modifier.height(12.dp))
            ConnectButton(
                active = serviceState,
                accent = palette.accent,
                onConnect = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (serviceState) {
                        context.startService(Intent(context, AudioService::class.java).apply {
                            action = AudioService.ACTION_STOP
                        })
                    } else {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, AudioService::class.java).apply {
                                action = AudioService.ACTION_START
                            }
                        )
                    }
                }
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel(
                title = "CALIDAD DE AUDIO",
                hint = currentMode.displayName(),
                accent = palette.accent
            )
            Spacer(Modifier.height(9.dp))
            PresetGrid(
                currentMode = currentMode,
                accent = palette.accent,
                onSelect = selectMode,
                onAdvanced = { showAdvanced = true }
            )

            Spacer(Modifier.height(24.dp))
            Text(
                text = "AudioH 1.6.0 · Opus 48 kHz · AES-256-GCM",
                color = palette.muted.copy(alpha = 0.62f),
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.7.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(28.dp))
        }

        AnimatedVisibility(
            visible = showSettings,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(tween(180)),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(tween(150))
        ) {
            SettingsScreen(
                settings = settings,
                onSettingsChange = onSettingsChange,
                onDismiss = { showSettings = false },
                currentMode = currentMode,
                serviceActive = serviceState,
                connected = connected,
                searching = isSearching,
                latency = latency,
                serverIp = serverIp,
                linkStats = linkStats,
                onOpenAdvanced = { showAdvanced = true },
                onOpenColorPicker = { showColorPicker = true },
                onOpenHelp = {
                    showSettings = false
                    showHelp = true
                },
                onOpenAbout = { showAbout = true },
                onForgetTrust = {
                    TrustStore.forget(context)
                    AudioService.clearSecurityNotice()
                    trustVersion++
                    Toast.makeText(context, "Historial de dispositivos olvidado", Toast.LENGTH_SHORT).show()
                },
                onForgetDevice = { identityKey ->
                    TrustStore.forgetDevice(context, identityKey)
                    AudioService.clearSecurityNotice()
                    trustVersion++
                    Toast.makeText(context, "Dispositivo olvidado del historial", Toast.LENGTH_SHORT).show()
                },
                trustVersion = trustVersion
            )
        }
    }

    if (showAdvanced) {
        AdvancedDialog(
            prefs = prefs,
            serviceActive = serviceState,
            onDismiss = { showAdvanced = false },
            onApplied = { showAdvanced = false }
        )
    }
    if (showColorPicker) {
        ColorPickerDialog(
            initialColor = Color(settings.accentArgb),
            onDismiss = { showColorPicker = false },
            onApply = { color ->
                onSettingsChange(settings.copy(accentArgb = color.toArgbCompat()))
                showColorPicker = false
            }
        )
    }
    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }
    if (showAbout) {
        AboutAudioHDialog(onDismiss = { showAbout = false })
    }
    pendingTrust?.let { request ->
        TrustRequestDialog(
            request = request,
            onAccept = {
                AudioService.respondToPendingTrust(context, true)
            },
            onReject = {
                AudioService.respondToPendingTrust(context, false)
            }
        )
    }
}

@Composable
private fun Header(accent: Color, onSettings: () -> Unit) {
    val palette = LocalAudioHPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(Color(0xFF08090D))
                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner)),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.app_icon),
                contentDescription = null,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape((palette.controlCorner.value - 2).coerceAtLeast(6f).dp))
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "AudioH",
                color = palette.text,
                fontSize = 21.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "PC  →  TELÉFONO",
                color = palette.muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                maxLines = 1
            )
        }
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(palette.surface2)
                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                .clickable { onSettings() },
            contentAlignment = Alignment.Center
        ) {
            AudioHIcon(
                AudioHIconKind.GEAR,
                color = accent,
                size = 18.dp,
                contentDescription = "Ajustes"
            )
        }
    }
}

@Composable
private fun SecurityBanner(message: String, accent: Color) {
    val palette = LocalAudioHPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(palette.corner))
            .background(accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(palette.corner))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AudioHIcon(AudioHIconKind.SHIELD, accent, size = 16.dp)
        Spacer(Modifier.width(9.dp))
        Text(
            text = message,
            color = palette.text.copy(alpha = 0.88f),
            fontSize = 9.sp,
            lineHeight = 13.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun HeroCard(
    accent: Color,
    active: Boolean,
    connected: Boolean,
    searching: Boolean,
    clientIp: String?,
    latency: Float
) {
    val palette = LocalAudioHPalette.current
    val shape = RoundedCornerShape(palette.heroCorner)
    val searchMode = active && !connected
    val title = when {
        connected -> "Tu PC suena en el teléfono"
        searchMode && searching -> "Buscando tu PC"
        searchMode -> "Conectando"
        else -> "Conecta y escucha"
    }
    val detail = when {
        connected -> (clientIp ?: "Servidor local") + " · Audio en vivo"
        searchMode -> "Misma red Wi-Fi, hotspot o USB tethering"
        else -> "La música de tu PC, sin cables y sin nube"
    }

    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "TRANSMISIÓN",
                    color = palette.muted,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.7.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = when {
                        connected -> "OPUS · 48 kHz"
                        searchMode && searching -> "BUSCANDO..."
                        searchMode -> "CONECTANDO"
                        else -> "ESPERANDO"
                    },
                    color = palette.muted.copy(alpha = 0.8f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }
            Spacer(Modifier.height(7.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (searchMode) 172.dp else 124.dp)
                    .clip(RoundedCornerShape((palette.heroCorner.value - 4).coerceAtLeast(8f).dp))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = if (active) 0.10f else 0.04f),
                                Color.Transparent
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (searchMode) {
                    AudioHRippleLoader(
                        accent = accent,
                        modifier = Modifier
                            .size(128.dp)
                            .padding(4.dp)
                    )
                } else {
                    Waveform(
                        accent = accent,
                        active = active,
                        connected = connected,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp, vertical = 9.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            LatencyReadout(
                accent = accent,
                active = active,
                connected = connected,
                searching = searching,
                latency = latency
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                color = palette.text,
                fontSize = 21.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.3).sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = detail,
                color = palette.muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun LatencyReadout(
    accent: Color,
    active: Boolean,
    connected: Boolean,
    searching: Boolean,
    latency: Float
) {
    val palette = LocalAudioHPalette.current
    val animatedLatency by animateFloatAsState(
        targetValue = if (connected) latency else 0f,
        animationSpec = tween(400),
        label = "latency"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "LATENCIA",
            color = palette.muted.copy(alpha = 0.82f),
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.4.sp
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = if (connected) String.format(Locale.US, "%.1f", animatedLatency) else "—",
                color = if (connected) accent else palette.muted,
                fontSize = 28.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.7).sp
            )
            Text(
                text = " ms",
                color = palette.muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            connected -> palette.green
                            active -> accent
                            else -> palette.muted
                        }
                    )
            )
            Text(
                text = when {
                    connected -> "EN VIVO"
                    searching -> "BUSCANDO"
                    active -> "CONECTANDO"
                    else -> "EN ESPERA"
                },
                color = when {
                    connected -> palette.green
                    active -> accent
                    else -> palette.muted
                },
                fontSize = 7.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.9.sp
            )
        }
    }
}

@Composable
private fun Waveform(accent: Color, active: Boolean, connected: Boolean, modifier: Modifier) {
    val transition = rememberInfiniteTransition()
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                if (connected) 1200 else if (active) 1700 else 2300,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        )
    )
    Canvas(modifier = modifier) {
        val bars = 40
        val slot = size.width / bars
        val barWidth = slot * 0.50f
        for (i in 0 until bars) {
            val wave = (sin(phase + i * 0.48f) * 0.5f + 0.5f) *
                (0.68f + 0.32f * (cos(phase * 0.7f + i * 0.19f) * 0.5f + 0.5f))
            val envelope = (sin(i * 0.18f) * 0.22f + 0.78f)
            val amplitude = when {
                connected -> 0.20f + wave * 0.80f
                active -> 0.18f + wave * 0.32f
                else -> 0.12f + wave * 0.18f
            }
            val h = (size.height * amplitude * envelope.coerceIn(0.2f, 1f))
                .coerceAtLeast(3.dp.toPx())
            val left = i * slot + (slot - barWidth) / 2f
            drawRoundRect(
                color = accent.copy(
                    alpha = when {
                        connected -> 0.45f + amplitude * 0.55f
                        active -> 0.40f + amplitude * 0.36f
                        else -> 0.20f
                    }
                ),
                topLeft = Offset(left, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
private fun ConnectButton(active: Boolean, accent: Color, onConnect: () -> Unit) {
    val palette = LocalAudioHPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.976f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "connect-press"
    )
    val shape = RoundedCornerShape(palette.controlCorner)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(shape)
            .background(
                if (active) {
                    Brush.horizontalGradient(listOf(palette.surface2, palette.surface))
                } else {
                    Brush.horizontalGradient(listOf(deepAccent(accent), accent))
                }
            )
            .border(
                1.dp,
                if (active) accent.copy(alpha = 0.4f) else accent.copy(alpha = 0.65f),
                shape
            )
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onConnect
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConnectGlyph(active = active, color = if (active) accent else palette.onAccent)
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (active) "DETENER TRANSMISIÓN" else "CONECTAR",
                color = if (active) accent else palette.onAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp
            )
        }
    }
}

@Composable
private fun ConnectGlyph(active: Boolean, color: Color) {
    Canvas(Modifier.size(21.dp)) {
        if (active) {
            drawRoundRect(
                color = color,
                topLeft = Offset(size.width * 0.22f, size.height * 0.22f),
                size = Size(size.width * 0.56f, size.height * 0.56f),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
        } else {
            val path = Path().apply {
                moveTo(size.width * 0.32f, size.height * 0.2f)
                lineTo(size.width * 0.8f, size.height * 0.5f)
                lineTo(size.width * 0.32f, size.height * 0.8f)
                close()
            }
            drawPath(path, color)
        }
    }
}

@Composable
private fun SectionLabel(title: String, hint: String, accent: Color) {
    val palette = LocalAudioHPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(3.dp)
                .height(12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = palette.muted,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.6.sp
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = hint,
            color = palette.muted.copy(alpha = 0.72f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun PresetGrid(
    currentMode: LatencyMode,
    accent: Color,
    onSelect: (LatencyMode) -> Unit,
    onAdvanced: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PRESETS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                row.forEach { preset ->
                    PresetCard(
                        preset = preset,
                        selected = currentMode == preset.mode,
                        accent = accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(preset.mode) }
                    )
                }
            }
        }
        val customSelected = currentMode == LatencyMode.CUSTOM_SETTING
        val customBg by animateColorAsState(
            if (customSelected) accent.copy(alpha = 0.10f) else palette.surface,
            animationSpec = tween(220),
            label = "custom-bg"
        )
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(palette.tileCorner))
                .background(customBg)
                .border(
                    if (customSelected) 1.5.dp else 1.dp,
                    if (customSelected) accent.copy(alpha = 0.55f) else palette.border,
                    RoundedCornerShape(palette.tileCorner)
                )
                .clickable { onAdvanced() }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Personalizado", color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Bitrate, búfer, PLC y más", color = palette.muted, fontSize = 8.sp)
            }
            Text(
                text = "AJUSTAR  ›",
                color = if (customSelected) accent else palette.muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun PresetCard(
    preset: PresetOption,
    selected: Boolean,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    val background by animateColorAsState(
        if (selected) accent.copy(alpha = 0.10f) else palette.surface,
        animationSpec = tween(220),
        label = "preset-bg"
    )
    val borderColor by animateColorAsState(
        if (selected) accent.copy(alpha = 0.55f) else palette.border,
        animationSpec = tween(220),
        label = "preset-border"
    )
    Column(
        modifier
            .height(62.dp)
            .clip(RoundedCornerShape(palette.tileCorner))
            .background(background)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(palette.tileCorner))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = preset.title,
                color = palette.text,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = preset.detail,
            color = if (selected) accent.copy(alpha = 0.9f) else palette.muted,
            fontSize = 8.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun deepAccent(color: Color): Color {
    val r = color.red * 0.55f
    val g = color.green * 0.55f
    val b = color.blue * 0.55f
    return Color(r, g, b)
}
