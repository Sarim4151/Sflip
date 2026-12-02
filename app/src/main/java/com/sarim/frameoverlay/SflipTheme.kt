package com.sarim.frameoverlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Sflip's Liquid Glass design system.
 *
 * Glass is intentionally simulated with layered translucency, a restrained
 * highlight stroke and depth. We avoid continuous backdrop blur so the UI
 * stays responsive on mid-range phones and never softens the animation canvas.
 */
private val SflipColorScheme = darkColorScheme(
    primary = Color(0xFFB8B5FF),
    onPrimary = Color(0xFF17152D),
    primaryContainer = Color(0xFF302C56),
    onPrimaryContainer = Color(0xFFE8E6FF),
    secondary = Color(0xFF8CE7D8),
    onSecondary = Color(0xFF092721),
    secondaryContainer = Color(0xFF17443F),
    onSecondaryContainer = Color(0xFFD0FFF6),
    tertiary = Color(0xFFFFB5A1),
    onTertiary = Color(0xFF35140F),
    background = Color(0xFF090C16),
    onBackground = Color(0xFFF7F8FF),
    surface = Color(0xF0171D2B),
    onSurface = Color(0xFFF7F8FF),
    surfaceVariant = Color(0xE6252E40),
    onSurfaceVariant = Color(0xFFC0C9DA),
    outline = Color(0xFF8290AA),
    outlineVariant = Color(0xFF48546B),
    error = Color(0xFFFF8D9A),
    onError = Color(0xFF3B0711)
)

internal val SflipBackdrop = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF11182A),
        Color(0xFF090C16),
        Color(0xFF101321)
    )
)

@Composable
internal fun SflipTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SflipColorScheme,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp)
        ),
        content = content
    )
}

/** Translucent floating panel used for navigation and compact tool surfaces. */
@Composable
internal fun SflipGlassSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.48f)),
        tonalElevation = 3.dp,
        shadowElevation = 10.dp
    ) {
        Box(modifier = Modifier.background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.075f), Color.White.copy(alpha = 0.012f))
            )
        ), content = content)
    }
}
