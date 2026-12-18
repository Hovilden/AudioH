package com.audioh.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.audioh.app.latency.LatencyMode
import java.util.Locale

private enum class SettingsTab(val label: String) {
    GENERAL("General"),
    PERSONALIZATION("Personalización")
}

fun LatencyMode.displayName(): String = when (this) {
    LatencyMode.LOW_LATENCY -> "Baja latencia"
    LatencyMode.BALANCE -> "Equilibrado"
    LatencyMode.HIGH_QUALITY -> "Alta calidad"
    LatencyMode.BEST_QUALITY -> "Máxima calidad"
    LatencyMode.CUSTOM_SETTING -> "Personalizado"
}

private fun LatencyMode.displayDetail(): String = when (this) {
    LatencyMode.LOW_LATENCY -> "40 ms · 96 kbps"
    LatencyMode.BALANCE -> "80 ms · 196 kbps"
    LatencyMode.HIGH_QUALITY -> "120 ms · 256 kbps"
    LatencyMode.BEST_QUALITY -> "160 ms · 320 kbps"
    LatencyMode.CUSTOM_SETTING -> "Tú decides el búfer y el códec"
}

@Composable
fun SettingsScreen(
    settings: AppearanceSettings,
    onSettingsChange: (AppearanceSettings) -> Unit,
    onDismiss: () -> Unit,
    currentMode: LatencyMode,
    serviceActive: Boolean,
    connected: Boolean,
    searching: Boolean,
    latency: Float,
    serverIp: String?,
    linkStats: LinkStats,
    onOpenAdvanced: () -> Unit,
    onOpenColorPicker: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onForgetTrust: () -> Unit,
    onForgetDevice: (String) -> Unit,
    trustVersion: Int = 0,
    startInPersonalization: Boolean = false,
    enableBackHandler: Boolean = true
) {
    val palette = LocalAudioHPalette.current
    var tab by remember {
        mutableStateOf(
            if (startInPersonalization) SettingsTab.PERSONALIZATION else SettingsTab.GENERAL
        )
    }
    if (enableBackHandler) BackHandler(onBack = onDismiss)

    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.94f))
            .clickable(
                interactionSource = interaction,
                indication = null
            ) { }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            SettingsTopBar(onDismiss)
            Spacer(Modifier.height(16.dp))
            SettingsTabs(
                selected = tab,
                accent = palette.accent,
                onSelect = { tab = it }
            )
            Spacer(Modifier.height(14.dp))
            Crossfade(targetState = tab, label = "settings-tab") { current ->
                when (current) {
                    SettingsTab.GENERAL -> GeneralTab(
                        currentMode = currentMode,
                        serviceActive = serviceActive,
                        connected = connected,
                        searching = searching,
                        latency = latency,
                        serverIp = serverIp,
                        linkStats = linkStats,
                        onOpenAdvanced = onOpenAdvanced,
                        onOpenHelp = onOpenHelp,
                        onOpenAbout = onOpenAbout,
                        onForgetTrust = onForgetTrust,
                        onForgetDevice = onForgetDevice,
                        trustVersion = trustVersion
                    )

                    SettingsTab.PERSONALIZATION -> PersonalizationTab(
                        settings = settings,
                        onSettingsChange = onSettingsChange,
                        onOpenColorPicker = onOpenColorPicker
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTopBar(onDismiss: () -> Unit) {
    val palette = LocalAudioHPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(palette.surface2)
                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                .semantics { contentDescription = "Volver" }
                .clickable(role = Role.Button) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            AudioHIcon(AudioHIconKind.BACK, palette.text, size = 17.dp)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "Ajustes",
                color = palette.text,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.2).sp
            )
            Text(
                text = "AudioH · personaliza tu experiencia",
                color = palette.muted,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(palette.surface2)
                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                .semantics { contentDescription = "Cerrar ajustes" }
                .clickable(role = Role.Button) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            AudioHIcon(AudioHIconKind.CLOSE, palette.muted, size = 14.dp)
        }
    }
}

@Composable
private fun SettingsTabs(selected: SettingsTab, accent: Color, onSelect: (SettingsTab) -> Unit) {
    val palette = LocalAudioHPalette.current
    val motion = LocalMotionEnabled.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(palette.controlCorner))
            .background(palette.surface2)
            .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
    ) {
        val half = maxWidth / 2
        val index = if (selected == SettingsTab.GENERAL) 0 else 1
        val offset by animateDpAsState(
            targetValue = half * index,
            animationSpec = if (motion) tween(240) else snap(),
            label = "tab-thumb"
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(half)
                .fillMaxHeight()
                .padding(3.dp)
                .clip(RoundedCornerShape((palette.controlCorner.value - 2).coerceAtLeast(6f).dp))
                .background(accent)
        )
        Row(Modifier.fillMaxSize()) {
            SettingsTab.values().forEach { item ->
                val active = item == selected
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onSelect(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.label,
                        color = if (active) palette.onAccent else palette.muted,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Black else FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneralTab(
    currentMode: LatencyMode,
    serviceActive: Boolean,
    connected: Boolean,
    searching: Boolean,
    latency: Float,
    serverIp: String?,
    linkStats: LinkStats,
    onOpenAdvanced: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onForgetTrust: () -> Unit,
    onForgetDevice: (String) -> Unit,
    trustVersion: Int
) {
    val context = LocalContext.current
    val palette = LocalAudioHPalette.current
    val statusColor = when {
        connected -> palette.green
        searching -> palette.accent
        else -> palette.muted
    }
    val statusText = when {
        connected -> "EN VIVO"
        searching -> "BUSCANDO"
        serviceActive -> "CONECTANDO"
        else -> "EN ESPERA"
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        SettingsCard(title = "Conexión", hint = "Estado técnico de la sesión") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(statusText, statusColor)
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (connected) "AES-256-GCM" else "Sin sesión",
                    color = palette.muted,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoTile(
                    "LATENCIA",
                    if (connected) String.format(Locale.US, "%.1f ms", latency) else "—",
                    Modifier.weight(1f)
                )
                InfoTile("SERVIDOR", serverIp ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoTile(
                    "BÚFER",
                    if (serviceActive) "${linkStats.bufferFrames} frames" else "—",
                    Modifier.weight(1f)
                )
                InfoTile(
                    "CORTES",
                    if (serviceActive) linkStats.underflows.toString() else "—",
                    Modifier.weight(1f)
                )
                InfoTile(
                    "OCULTOS",
                    if (serviceActive) linkStats.plc.toString() else "—",
                    Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Calidad de audio", hint = "Se aplica al conectar") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = currentMode.displayName(),
                        color = palette.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = currentMode.displayDetail(),
                        color = palette.muted,
                        fontSize = 10.sp
                    )
                }
                AudioHIcon(AudioHIconKind.CHECK, palette.accent, size = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            GhostButton("Ajustes personalizados", onOpenAdvanced)
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Acceso rápido", hint = "Todo lo que no cabe en la pantalla principal") {
            QuickRow(
                icon = AudioHIconKind.USB,
                title = "Tethering USB",
                detail = "Comparte la red del PC sin Wi-Fi",
                onClick = { openTetheringSettings(context) }
            )
            DividerLine()
            QuickRow(
                icon = AudioHIconKind.BATTERY,
                title = "Batería sin límites",
                detail = "Evita que Android corte la reproducción",
                onClick = { openBatterySettings(context) }
            )
            DividerLine()
            QuickRow(
                icon = AudioHIconKind.HELP,
                title = "Cómo conectar",
                detail = "Tres pasos y consejos de red",
                onClick = onOpenHelp
            )
        }

        Spacer(Modifier.height(12.dp))
        SecurityCard(trustVersion, onForgetTrust, onForgetDevice)

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Sobre AudioH", hint = "Creador, términos, créditos y versión") {
            QuickRow(
                icon = AudioHIconKind.INFO,
                title = "Sobre AudioH",
                detail = "Versión 1.6.0 · Hovilden · términos y descargo",
                onClick = onOpenAbout
            )
        }
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun SecurityCard(
    trustVersion: Int,
    onForgetTrust: () -> Unit,
    onForgetDevice: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAudioHPalette.current
    val devices = remember(trustVersion) { TrustStore.devices(context) }
    SettingsCard(
        title = "Seguridad",
        hint = when (devices.size) {
            0 -> "Aún no hay un PC vinculado"
            1 -> "1 dispositivo compatible en tu historial"
            else -> "${devices.size} dispositivos compatibles en tu historial"
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(palette.controlCorner))
                    .background(palette.accent.copy(alpha = 0.12f))
                    .border(1.dp, palette.accent.copy(alpha = 0.3f), RoundedCornerShape(palette.controlCorner)),
                contentAlignment = Alignment.Center
            ) {
                AudioHIcon(AudioHIconKind.SHIELD, palette.accent, size = 18.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Cifrado de sesión", color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Los ordenadores conocidos se guardan por huella",
                    color = palette.muted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (devices.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Al conectar con un PC por primera vez, su huella se guardará aquí. Si aparece un ordenador distinto, AudioH te pedirá confirmación antes de conectar.",
                color = palette.muted.copy(alpha = 0.85f),
                fontSize = 9.sp,
                lineHeight = 13.sp
            )
        } else {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "DISPOSITIVOS COMPATIBLES",
                color = palette.muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(4.dp))
            devices.forEachIndexed { index, device ->
                if (index > 0) DividerLine()
                TrustedDeviceRow(
                    device = device,
                    isHabitual = index == 0,
                    onForget = { onForgetDevice(device.identity) }
                )
            }
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = if (devices.size > 1) "Olvidar todos los dispositivos" else "Olvidar este dispositivo",
                onClick = onForgetTrust
            )
        }
    }
}

@Composable
private fun TrustedDeviceRow(
    device: TrustStore.TrustedDevice,
    isHabitual: Boolean,
    onForget: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "PC ${device.fingerprint}",
                    color = palette.text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isHabitual) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "HABITUAL",
                            color = palette.accent,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.6.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = deviceDetail(device),
                color = palette.muted,
                fontSize = 8.sp,
                lineHeight = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(palette.surface2)
                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
                .clickable { onForget() }
                .padding(horizontal = 9.dp, vertical = 7.dp)
        ) {
            Text(
                text = "OLVIDAR",
                color = palette.muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.6.sp
            )
        }
    }
}

private fun deviceDetail(device: TrustStore.TrustedDevice): String {
    val parts = mutableListOf<String>()
    device.lastIp?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    if (device.lastSeen > 0L) {
        val format = java.text.SimpleDateFormat("dd MMM yyyy · HH:mm", java.util.Locale.getDefault())
        parts.add(format.format(java.util.Date(device.lastSeen)))
    } else {
        parts.add("Vinculado anteriormente")
    }
    parts.add(if (device.connections == 1) "1 conexión" else "${device.connections} conexiones")
    return parts.joinToString(" · ")
}

@Composable
private fun PersonalizationTab(
    settings: AppearanceSettings,
    onSettingsChange: (AppearanceSettings) -> Unit,
    onOpenColorPicker: () -> Unit
) {
    val palette = LocalAudioHPalette.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        SettingsCard(title = "Tema", hint = "AudioH sigue el sistema o fuerza un modo") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.values().forEach { mode ->
                    ThemeChoice(
                        mode = mode,
                        selected = settings.themeMode == mode,
                        modifier = Modifier.weight(1f),
                        onClick = { onSettingsChange(settings.copy(themeMode = mode)) }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Perfil de color", hint = "Tiñe los grises sin cambiar el acento") {
            ThemeProfile.values().toList().chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { profile ->
                        ProfileTile(
                            profile = profile,
                            selected = settings.profile == profile,
                            modifier = Modifier.weight(1f),
                            onClick = { onSettingsChange(settings.copy(profile = profile)) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = settings.profile.hint,
                color = palette.muted,
                fontSize = 9.sp,
                lineHeight = 13.sp
            )
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Color de acento", hint = "Botones, focos y detalles activos") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ACCENT_PRESETS.forEach { preset ->
                    AccentDot(
                        color = Color(preset),
                        selected = settings.accentArgb == preset,
                        onClick = { onSettingsChange(settings.copy(accentArgb = preset)) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GhostButton("Elegir un color exacto", onOpenColorPicker)
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Brillo de la interfaz", hint = "Aclara u oscurece las superficies") {
            SliderSetting(
                valueText = "${settings.brightness}%",
                value = settings.brightness.toFloat(),
                range = 60f..140f,
                steps = 79,
                onChange = { onSettingsChange(settings.copy(brightness = it.toInt())) }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Más oscuro", color = palette.muted, fontSize = 8.sp)
                Text("Más claro", color = palette.muted, fontSize = 8.sp)
            }
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Bordes", hint = "El mismo lenguaje en todas las superficies") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CornerStyle.values().forEach { style ->
                    SegmentChoice(
                        label = style.label,
                        selected = settings.corners == style,
                        modifier = Modifier.weight(1f),
                        onClick = { onSettingsChange(settings.copy(corners = style)) }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SettingsCard(title = "Movimiento", hint = "Transiciones, ondas y cambios de estado") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Animaciones", color = palette.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (settings.animations) "La interfaz respira y acompaña cada acción" else "Interfaz quieta, sin transiciones",
                        color = palette.muted,
                        fontSize = 9.sp
                    )
                }
                Switch(
                    checked = settings.animations,
                    onCheckedChange = { onSettingsChange(settings.copy(animations = it)) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = palette.accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = palette.border
                    )
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        GhostButton(
            text = "Restablecer apariencia",
            onClick = { onSettingsChange(AppearanceSettings()) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    hint: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalAudioHPalette.current
    val shape = RoundedCornerShape(palette.corner)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .padding(14.dp)
    ) {
        Text(title, color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.Black)
        if (hint != null) {
            Spacer(Modifier.height(2.dp))
            Text(hint, color = palette.muted, fontSize = 9.sp, lineHeight = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun InfoTile(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalAudioHPalette.current
    Column(
        modifier
            .clip(RoundedCornerShape(palette.tileCorner))
            .background(palette.surface2)
            .border(1.dp, palette.border, RoundedCornerShape(palette.tileCorner))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, color = palette.muted, fontSize = 7.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp)

        Spacer(Modifier.height(2.dp))
        Text(value, color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun QuickRow(
    icon: AudioHIconKind,
    title: String,
    detail: String,
    onClick: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(palette.controlCorner))
            .clickable { onClick() }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(palette.controlCorner))
                .background(palette.surface2)
                .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner)),
            contentAlignment = Alignment.Center
        ) {
            AudioHIcon(icon, palette.accent, size = 17.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = palette.muted, fontSize = 9.sp)
        }
        AudioHIcon(AudioHIconKind.CHEVRON, palette.muted, size = 14.dp)
    }
}

@Composable
private fun DividerLine() {
    val palette = LocalAudioHPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .height(1.dp)
            .background(palette.border.copy(alpha = 0.6f))
    )
}

@Composable
private fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAudioHPalette.current
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(palette.controlCorner))
            .background(palette.surface2)
            .border(1.dp, palette.border, RoundedCornerShape(palette.controlCorner))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = palette.text.copy(alpha = 0.9f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp)
        )
    }
}

@Composable
private fun StatusChip(label: String, color: Color) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(color))
        Text(label, color = color, fontSize = 7.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp)
    }
}

@Composable
private fun ThemeChoice(
    mode: ThemeMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    val icon = when (mode) {
        ThemeMode.DARK -> AudioHIconKind.MOON
        ThemeMode.LIGHT -> AudioHIconKind.SUN
        ThemeMode.AUTO -> AudioHIconKind.AUTO
    }
    val label = when (mode) {
        ThemeMode.DARK -> "Oscuro"
        ThemeMode.LIGHT -> "Claro"
        ThemeMode.AUTO -> "Auto"
    }
    val background by animateColorAsState(
        if (selected) palette.accent else palette.surface2,
        animationSpec = if (LocalMotionEnabled.current) tween(220) else snap(),
        label = "theme-choice"
    )
    Column(
        modifier
            .height(62.dp)
            .clip(RoundedCornerShape(palette.tileCorner))
            .background(background)
            .border(1.dp, if (selected) palette.accent else palette.border, RoundedCornerShape(palette.tileCorner))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AudioHIcon(icon, if (selected) palette.onAccent else palette.muted, size = 17.dp)
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = if (selected) palette.onAccent else palette.muted,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black
        )
    }
}

@Composable
private fun SegmentChoice(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    val background by animateColorAsState(
        if (selected) palette.accent.copy(alpha = 0.16f) else palette.surface2,
        animationSpec = if (LocalMotionEnabled.current) tween(220) else snap(),
        label = "segment"
    )
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(palette.controlCorner))
            .background(background)
            .border(1.dp, if (selected) palette.accent.copy(alpha = 0.6f) else palette.border, RoundedCornerShape(palette.controlCorner))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.accent else palette.muted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ProfileTile(
    profile: ThemeProfile,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAudioHPalette.current
    val dark = palette.isDark
    val dots = if (dark) {
        // Real palette colors of the profile: deep border + tinted light border
        // and surface, so the hue is readable over the dark card.
        listOf(profile.darkBorder, profile.lightBorder, profile.lightSurface2)
    } else {
        listOf(profile.lightBorder, profile.darkBorder, profile.lightSurface2)
    }
    val ring = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.16f)
    Column(
        modifier
            .height(62.dp)
            .clip(RoundedCornerShape(palette.tileCorner))
            .background(if (selected) palette.accent.copy(alpha = 0.12f) else palette.surface2)
            .border(
                if (selected) 1.5.dp else 1.dp,
                if (selected) palette.accent.copy(alpha = 0.65f) else palette.border,
                RoundedCornerShape(palette.tileCorner)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            dots.forEach { dot ->
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(dot))
                        .border(1.dp, ring, CircleShape)
                )
            }
            Spacer(Modifier.weight(1f))
            if (selected) {
                AudioHIcon(AudioHIconKind.CHECK, palette.accent, size = 10.dp)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = profile.label,
            color = if (selected) palette.text else palette.muted,
            fontSize = 8.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AccentDot(color: Color, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalAudioHPalette.current
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.text else palette.border,
                shape = CircleShape
            )
            .padding(4.dp)
            .clip(CircleShape)
            .background(color)
            .semantics {
                contentDescription = "Color de acento #%06X".format(color.toArgb() and 0xFFFFFF)
            }
            .clickable(role = Role.RadioButton) { onClick() }
    )
}

@Composable
private fun SliderSetting(
    title: String? = null,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit
) {
    val palette = LocalAudioHPalette.current
    Column {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = palette.text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(valueText, color = palette.muted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(valueText, color = palette.muted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = accentSliderColors(palette)
        )
    }
}

private fun openTetheringSettings(context: Context) {
    val actions = listOf(
        "android.settings.TETHER_SETTINGS",
        Settings.ACTION_WIRELESS_SETTINGS,
        Settings.ACTION_SETTINGS
    )
    for (action in actions) {
        try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: Exception) {
        }
    }
}

private fun openBatterySettings(context: Context) {
    val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    if (power?.isIgnoringBatteryOptimizations(context.packageName) == true) {
        Toast.makeText(
            context,
            "AudioH ya está sin restricciones de batería",
            Toast.LENGTH_SHORT
        ).show()
        return
    }
    val packageUri = Uri.parse("package:${context.packageName}")
    // Direct system dialog ("Allow AudioH to run in background?"). It needs
    // REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, declared in the manifest.
    try {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return
    } catch (_: Exception) {
    }
    // Some OEM firmwares hide the direct dialog; the app details page still
    // exposes Battery / background activity controls for AudioH.
    try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
