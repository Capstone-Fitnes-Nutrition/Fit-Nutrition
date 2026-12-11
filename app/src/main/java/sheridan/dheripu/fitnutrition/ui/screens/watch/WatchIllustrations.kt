package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

private const val COACH_LOOP_MILLIS = 5_000
private const val TOUCH_DOT_DP = 44

/**
 * A miniature of Health Connect's permission sheet with a finger dot that taps "Allow all",
 * then "Allow", on a loop. It is a drawing, not the real screen: it shows the user what to
 * press before the real one opens.
 */
@Composable
fun HealthConnectCoach(appName: String, modifier: Modifier = Modifier) {
    val loop = rememberInfiniteTransition(label = "coach")
    val t by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(COACH_LOOP_MILLIS, easing = LinearEasing)),
        label = "coachTime"
    )
    var origin by remember { mutableStateOf(Offset.Zero) }
    var toggleAt by remember { mutableStateOf(Offset.Zero) }
    var allowAt by remember { mutableStateOf(Offset.Zero) }
    val allOn = t in 0.28f..0.95f
    val allowed = t in 0.66f..0.95f

    Box(modifier = modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    Icons.Default.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp).align(Alignment.CenterHorizontally)
                )
                Text(
                    text = "Allow $appName to access your fitness and wellness data?",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    MockRow("Allow all", allOn, Modifier.padding(horizontal = 14.dp)) {
                        toggleAt = it.centerIn(origin)
                    }
                }
                listOf("Steps", "Resting heart rate", "Sleep").forEach { label ->
                    MockRow(label, allOn, Modifier.padding(horizontal = 14.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MockButton("Don't allow", filled = false)
                    MockButton(
                        text = if (allowed) "Allowed" else "Allow",
                        filled = allowed,
                        modifier = Modifier.onGloballyPositioned { allowAt = it.centerIn(origin) }
                    )
                }
            }
        }
        TouchDot(t, toggleAt, allowAt)
    }
}

/** Where the finger is and how hard it is pressing, from the loop time. */
@Composable
private fun TouchDot(t: Float, toggleAt: Offset, allowAt: Offset) {
    if (toggleAt == Offset.Zero || allowAt == Offset.Zero) return
    val start = Offset(toggleAt.x - 120f, toggleAt.y + 260f)
    val half = TOUCH_DOT_DP / 2f
    Box(
        modifier = Modifier
            .offset {
                val at = when {
                    t < 0.18f -> lerp(start, toggleAt, t / 0.18f)
                    t < 0.40f -> toggleAt
                    t < 0.58f -> lerp(toggleAt, allowAt, (t - 0.40f) / 0.18f)
                    else -> allowAt
                }
                val px = half * density
                IntOffset((at.x - px).roundToInt(), (at.y - px).roundToInt())
            }
            .size(TOUCH_DOT_DP.dp)
            .graphicsLayer {
                val pressed = t in 0.20f..0.28f || t in 0.60f..0.68f
                val scale = if (pressed) 0.75f else 1f
                scaleX = scale
                scaleY = scale
                alpha = if (t > 0.95f) 0f else 0.85f
            }
            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f), CircleShape)
            .border(3.dp, MaterialTheme.colorScheme.tertiary, CircleShape)
    )
}

private fun lerp(a: Offset, b: Offset, f: Float) = Offset(lerp(a.x, b.x, f), lerp(a.y, b.y, f))

private fun LayoutCoordinates.centerIn(origin: Offset): Offset =
    positionInRoot() - origin + Offset(size.width / 2f, size.height / 2f)

@Composable
private fun MockRow(
    label: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    onSwitchPlaced: (LayoutCoordinates) -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        // not clickable: it's a picture of Health Connect, not a control
        Switch(
            checked = on,
            onCheckedChange = null,
            modifier = Modifier.onGloballyPositioned(onSwitchPlaced)
        )
    }
}

@Composable
private fun MockButton(text: String, filled: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (filled) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.primary
        },
        border = if (filled) null else androidx.compose.foundation.BorderStroke(
            1.dp, MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )
    }
}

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
