package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * Watch and phone with Health Connect between them; rings pulse out of the watch and a dot
 * travels along the link while [active].
 */
@Composable
fun PairingAnimation(
    active: Boolean,
    modifier: Modifier = Modifier,
    nodeColor: Color = MaterialTheme.colorScheme.primaryContainer
) {
    // no running clock when idle, so a resting card costs nothing
    val (t, breathe) = if (active) pairingClock() else 0f to 1f
    val ring = MaterialTheme.colorScheme.primary
    val link = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(112.dp)) {
            if (active) {
                Canvas(Modifier.size(112.dp)) {
                    listOf(t, (t + 0.5f) % 1f).forEach { p ->
                        drawCircle(
                            color = ring.copy(alpha = (1f - p) * 0.45f),
                            radius = size.minDimension / 2f * (0.55f + 0.45f * p)
                        )
                    }
                }
            }
            Node(Icons.Default.Watch, nodeColor, Modifier.graphicsLayer {
                val s = if (active) breathe else 1f
                scaleX = s
                scaleY = s
            })
        }
        Canvas(Modifier.weight(1f).height(12.dp)) {
            val y = size.height / 2f
            drawLine(link, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
            if (active) drawCircle(ring, radius = 9f, center = Offset(size.width * t, y))
        }
        Node(Icons.Default.Favorite, nodeColor)
        Spacer(Modifier.width(0.dp))
        Canvas(Modifier.weight(1f).height(12.dp)) {
            val y = size.height / 2f
            drawLine(link, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
            if (active) drawCircle(ring, radius = 9f, center = Offset(size.width * ((t + 0.5f) % 1f), y))
        }
        Node(Icons.Default.PhoneAndroid, nodeColor)
    }
}

@Composable
private fun pairingClock(): Pair<Float, Float> {
    val loop = rememberInfiniteTransition(label = "pair")
    val t by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_600, easing = LinearEasing)),
        label = "pairTime"
    )
    val breathe by loop.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "breathe"
    )
    return t to breathe
}

@Composable
private fun Node(icon: ImageVector, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = color,
        modifier = modifier.size(72.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(36.dp)
            )
        }
    }
}
