package com.audioh.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Fondo estático de AudioH: degradado vertical del perfil activo y dos brillos
 * radiales del color de acento. Desde 1.6.0 ya no se admiten imágenes propias
 * ni efectos de vidrio.
 */
@Composable
fun AudioHBackground(
    palette: AudioHPalette,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.background,
                        if (palette.isDark) palette.background else palette.surface2,
                        palette.background
                    )
                )
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.accent.copy(alpha = 0.15f), Color.Transparent),
                    center = Offset(size.width * 0.16f, 0f),
                    radius = size.width * 1.12f
                ),
                radius = size.width * 1.12f,
                center = Offset(size.width * 0.16f, 0f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.accent.copy(alpha = 0.055f), Color.Transparent),
                    center = Offset(size.width, size.height * 0.58f),
                    radius = size.width * 0.88f
                ),
                radius = size.width * 0.88f,
                center = Offset(size.width, size.height * 0.58f)
            )
        }
    }
}
