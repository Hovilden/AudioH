// From Uiverse.io by Smit-Prajapati - https://uiverse.io/Smit-Prajapati/tricky-turtle-16
// MIT License, Copyright (c) 2026 Smit-Prajapati (Smit Prajapati).
// Full notice shipped with the app: assets/Uiverse-Loader-MIT.txt
// Uiverse publishes all UI elements under MIT (free to use, modify and share).
package com.audioh.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/**
 * Adaptación del loader de Uiverse: cinco círculos que respiran hacia fuera
 * con 200 ms de desfase, y el icono de AudioH en el centro. El ritmo y los
 * retardos son los del original (2 s, ease-in-out).
 */
@Composable
fun AudioHRippleLoader(
    accent: Color,
    modifier: Modifier = Modifier
) {
    val motion = LocalMotionEnabled.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (motion) {
            val transition = rememberInfiniteTransition(label = "ripple")
            repeat(5) { index ->
                val animated by transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.3f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = 1000,
                            delayMillis = index * 200,
                            easing = FastOutSlowInEasing
                        ),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "ripple-$index"
                )
                RippleRing(index = index, accent = accent, scale = animated, animated = true)
            }
        } else {
            // No infinite transition is created or observed when motion is off.
            repeat(5) { index ->
                RippleRing(index = index, accent = accent, scale = 1f, animated = false)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize(0.34f)
                .clip(CircleShape)
                .background(Color(0xFF08090D))
                .border(1.dp, accent.copy(alpha = 0.32f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.app_icon),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize(0.78f)
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
private fun RippleRing(index: Int, accent: Color, scale: Float, animated: Boolean) {
    val fraction = 0.38f + index * 0.155f
    Box(
        modifier = Modifier
            .fillMaxSize(fraction)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .shadow(if (animated) (10 + index * 3).dp else 4.dp, CircleShape)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.05f + index * 0.018f),
                        accent.copy(alpha = 0.16f - index * 0.02f)
                    )
                )
            )
            .border(
                width = 1.dp,
                color = accent.copy(alpha = 0.44f - index * 0.075f),
                shape = CircleShape
            )
    )
}
