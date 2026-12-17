package com.audioh.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class AboutTerm(val title: String, val body: String)

private data class AboutCredit(
    val title: String,
    val body: String,
    val linkUrl: String? = null,
    val linkLabel: String? = null
)

private const val CREATOR_URL = "https://linktr.ee/hovil"
private const val SOURCE_URL = "https://github.com/anton1615/PC-Audio-Stream-to-Phone"

private val ABOUT_TERMS = listOf(
    AboutTerm(
        "Uso de AudioH",
        "AudioH se ofrece como aplicación personal y gratuita para transmitir el audio de tu PC a tu propio teléfono. Puedes descargar y usar los instaladores oficiales sin modificar en tus propios equipos. El código se publica únicamente para consulta y transparencia bajo la Licencia Propietaria de AudioH: todos los derechos están reservados y no se permite copiar, modificar, redistribuir, crear versiones derivadas ni presentar AudioH como obra propia sin autorización previa por escrito de Hovilden."
    ),
    AboutTerm(
        "Datos y privacidad",
        "AudioH no tiene cuentas, nube ni servidores remotos propios. La configuración se guarda en este teléfono y en el PC; el audio y el control viajan directamente entre ambos por tu red local, cifrados con AES-256-GCM. La aplicación no recopila ni envía telemetría."
    ),
    AboutTerm(
        "Emparejamiento y red local",
        "El teléfono se conecta por descubrimiento automático en la red Wi-Fi. La primera conexión es de confianza por proximidad (TOFU) y a partir de ahí se recuerda la identidad del PC. Cualquier dispositivo de tu red podría intentar conectar si no activas la opción «Solo una IP» en Ajustes del PC."
    ),
    AboutTerm(
        "Contenido y responsabilidad",
        "Tú decides qué audio transmites. Eres responsable de respetar los derechos de autor y las condiciones de los servicios cuyo sonido reproduzcas. AudioH no graba, almacena ni distribuye el audio que emite."
    ),
    AboutTerm(
        "Disponibilidad y garantías",
        "AudioH se entrega «tal cual», sin garantía de disponibilidad ni de ausencia de errores. La latencia y la calidad dependen de tu red Wi-Fi y de los dispositivos. El proyecto puede cambiar, pausarse o actualizarse sin previo aviso."
    ),
    AboutTerm(
        "Proyecto independiente",
        "AudioH es un proyecto independiente creado por Hovilden. No está afiliado, patrocinado ni respaldado por Microsoft, Google, Xiph.Org ni por los autores de las bibliotecas utilizadas."
    ),
    AboutTerm(
        "Cambios en estos términos",
        "Estos términos pueden actualizarse cuando cambie la aplicación. La fecha de la última revisión aparece al inicio de este panel; el uso continuado de AudioH implica aceptar la versión vigente."
    ),
    AboutTerm(
        "Contacto",
        "Para dudas, comentarios o incidencias, el canal oficial del creador es linktr.ee/hovil."
    )
)

private val ABOUT_DISCLAIMER = listOf(
    AboutCredit(
        "Inspiración y base original",
        "AudioH se basa e inspira en el programa PC Audio Stream to Phone (AS2P), pero con el toque personal y las características propias de Hovilden: interfaz renovada, aplicación de escritorio en Rust + Tauri 2, cifrado AES-256-GCM, control del volumen del teléfono, refuerzo de audio y otras mejoras.",
        linkUrl = SOURCE_URL,
        linkLabel = "https://github.com/anton1615/PC-Audio-Stream-to-Phone ↗"
    ),
    AboutCredit(
        "Iconos",
        "El icono de la aplicación es el arte de la «A» oscura con barra blanca aportado para AudioH. El icono animado del cargador está adaptado de la animación «Tricky Turtle» de Uiverse.io, creada por Smit-Prajapati (Smit Prajapati) bajo licencia MIT; el texto completo de la licencia se incluye con la aplicación (Uiverse-Loader-MIT.txt)."
    ),
    AboutCredit(
        "Fuentes y recursos gráficos",
        "La interfaz usa la tipografía Manrope (Mikhail Sharanda), distribuida bajo SIL Open Font License 1.1; el texto de la licencia se incluye con la aplicación (Manrope-OFL.txt)."
    ),
    AboutCredit(
        "Bibliotecas y componentes de terceros",
        "Rust y Tokio (MIT/Apache-2.0), Tauri 2 (MIT/Apache-2.0), WebView2 de Microsoft, Opus de Xiph.Org (BSD de 3 cláusulas), Oboe de Google (Apache-2.0), Kotlin, AndroidX y Jetpack Compose (Apache-2.0)."
    ),
    AboutCredit(
        "Servicios, marcas y contenidos externos",
        "Windows, Microsoft Edge WebView2, Android, Google, Rust, Tauri, Opus, Xiph.Org y Oboe son marcas o proyectos de sus respectivos titulares. AudioH no está afiliado ni patrocinado por ellos. La aplicación no se conecta a ningún servicio externo."
    ),
    AboutCredit(
        "Contenido reproducido por el usuario",
        "El audio que se transmite es el que reproduce el propio usuario en su PC. AudioH no incluye música, sonidos ni contenido de terceros."
    )
)

private fun openExternalUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // No hay navegador disponible; el enlace queda visible.
    }
}

@Composable
fun AboutAudioHDialog(onDismiss: () -> Unit) {
    val palette = LocalAudioHPalette.current
    val context = LocalContext.current
    var termsOpen by remember { mutableStateOf(false) }
    var disclaimerOpen by remember { mutableStateOf(false) }

    AudioHDialog(title = "Sobre AudioH", onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(palette.tileCorner))
                    .background(palette.surface2)
                    .border(1.dp, palette.border, RoundedCornerShape(palette.tileCorner))
                    .padding(5.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.app_icon),
                    contentDescription = "Icono de AudioH",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(46.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SOBRE AUDIOH",
                    color = palette.accent,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.4.sp
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "Audio",
                        color = palette.text,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.4).sp
                    )
                    Text(
                        text = "H",
                        color = palette.accent,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.4).sp
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.12f))
                            .border(1.dp, palette.accent.copy(alpha = 0.30f), CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "v1.6.0",
                            color = palette.accent,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Text(
                        text = "Creado por Hovilden",
                        color = palette.muted,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Convierte tu teléfono Android en el altavoz de tu PC: audio Opus cifrado por la red local, con volumen del teléfono y refuerzo controlados desde el escritorio.",
            color = palette.muted,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )

        Spacer(Modifier.height(12.dp))
        AboutBlock {
            AboutRow("Versión", "1.6.0")
            AboutRow("Audio", "Opus 48 kHz · 20 ms")
            AboutRow("Cifrado", "AES-256-GCM")
            AboutRow("Transporte", "UDP 12345 · red local")
        }

        Spacer(Modifier.height(10.dp))
        AboutBlock {
            Row(verticalAlignment = Alignment.Top) {
                Image(
                    painter = painterResource(R.drawable.creator_avatar),
                    contentDescription = "Hovilden",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(1.dp, palette.border, CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "CREADOR",
                        color = palette.muted,
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = "Hovilden",
                        color = palette.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "AudioH es un proyecto personal creado y mantenido por Hovilden. La app nació para escuchar el audio del PC en el teléfono sin cables ni cuentas en la nube: el audio viaja cifrado por la red local y el volumen del teléfono se controla desde la pantalla principal.",
                        color = palette.muted,
                        fontSize = 9.5.sp,
                        lineHeight = 14.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "linktr.ee/hovil ↗",
                        color = palette.accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.clickable { openExternalUrl(context, CREATOR_URL) }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        AboutAccordion(
            title = "Términos y condiciones",
            meta = "Última actualización: 17 de diciembre de 2026",
            expanded = termsOpen,
            onToggle = { termsOpen = !termsOpen }
        ) {
            ABOUT_TERMS.forEachIndexed { index, term ->
                AboutTermItem(number = index + 1, title = term.title, body = term.body)
                if (index != ABOUT_TERMS.lastIndex) {
                    Spacer(Modifier.height(10.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Al instalar y usar AudioH aceptas estos términos y condiciones.",
                color = palette.muted,
                fontSize = 8.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(10.dp))
        AboutAccordion(
            title = "Descargo de responsabilidad",
            meta = "Elementos externos y no originales · Revisado: 17 de diciembre de 2026",
            expanded = disclaimerOpen,
            onToggle = { disclaimerOpen = !disclaimerOpen }
        ) {
            Text(
                text = "AudioH usa fuentes, bibliotecas y componentes de terceros que no fueron creados por Hovilden. Aquí se acredita su origen, su inspiración y se aclara que pertenecen a sus respectivos autores o titulares.",
                color = palette.muted,
                fontSize = 9.5.sp,
                lineHeight = 14.sp
            )
            ABOUT_DISCLAIMER.forEachIndexed { index, credit ->
                Spacer(Modifier.height(10.dp))
                AboutTermItem(number = index + 1, title = credit.title, body = credit.body)
                val linkUrl = credit.linkUrl
                val linkLabel = credit.linkLabel
                if (linkUrl != null && linkLabel != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = linkLabel,
                        color = palette.accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier
                            .padding(start = 18.dp)
                            .clickable { openExternalUrl(context, linkUrl) }
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun AboutBlock(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalAudioHPalette.current
    val shape = RoundedCornerShape(palette.controlCorner)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface2.copy(alpha = 0.55f))
            .border(1.dp, palette.border, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

@Composable
private fun AboutRow(label: String, value: String) {
    val palette = LocalAudioHPalette.current
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = palette.muted, fontSize = 9.5.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = palette.text, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AboutAccordion(
    title: String,
    meta: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalAudioHPalette.current
    val motion = LocalMotionEnabled.current
    val shape = RoundedCornerShape(palette.controlCorner)
    val angle by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = if (motion) tween(200) else snap(),
        label = "about-chevron"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface2.copy(alpha = 0.55f))
            .border(1.dp, palette.border, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.text, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(1.dp))
                Text(meta, color = palette.muted, fontSize = 8.sp, lineHeight = 11.sp)
            }
            Spacer(Modifier.width(8.dp))
            AudioHIcon(
                kind = AudioHIconKind.CHEVRON,
                color = palette.muted,
                size = 13.dp,
                modifier = Modifier.rotate(angle)
            )
        }
        if (motion) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(240)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(120))
            ) {
                AboutAccordionBody(content)
            }
        } else if (expanded) {
            AboutAccordionBody(content)
        }
    }
}

@Composable
private fun AboutAccordionBody(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalAudioHPalette.current
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.border.copy(alpha = 0.7f))
        )
        Column(
            modifier = Modifier.padding(12.dp),
            content = content
        )
    }
}

@Composable
private fun AboutTermItem(number: Int, title: String, body: String) {
    val palette = LocalAudioHPalette.current
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = "$number.",
            color = palette.accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.width(18.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, fontSize = 10.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(2.dp))
            Text(body, color = palette.muted, fontSize = 9.5.sp, lineHeight = 14.sp)
        }
    }
}
