package sheridan.dheripu.fitnutrition.ui.screens

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sheridan.dheripu.fitnutrition.model.recommendation.SwipeDirection
import kotlin.math.abs
import kotlin.math.min

/**
 * Lets a suggestion be swiped: right for "looks good", left for "not for me". Past the
 * threshold the card slides off and [onSwipe] fires; short of it the card springs back.
 * The like and skip badges fade in with the drag so the user sees what letting go will do.
 */
@Composable
fun SwipeableSuggestion(
    enabled: Boolean,
    onSwipe: (SwipeDirection) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val offset = remember { Animatable(0f) }
    var width by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val gestures = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragEnd = {
                val direction = SwipeDirection.of(offset.value, width)
                scope.launch {
                    if (direction == null) {
                        offset.animateTo(0f, tween(SPRING_BACK_MILLIS))
                    } else {
                        val target = width * SLIDE_OFF_FACTOR *
                            if (direction == SwipeDirection.RIGHT) 1f else -1f
                        offset.animateTo(target, tween(SLIDE_OFF_MILLIS))
                        currentOnSwipe(direction)
                        offset.snapTo(0f)
                    }
                }
            },
            onDragCancel = { scope.launch { offset.animateTo(0f, tween(SPRING_BACK_MILLIS)) } }
        ) { change, dragAmount ->
            change.consume()
            scope.launch { offset.snapTo(offset.value + dragAmount) }
        }
    }
    Box(modifier = modifier.fillMaxWidth().onSizeChanged { width = it.width.toFloat() }) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = offset.value
                    rotationZ = if (width > 0f) offset.value / width * MAX_TILT_DEGREES else 0f
                }
                .then(gestures)
        ) {
            content()
            val progress = if (width > 0f) {
                min(1f, abs(offset.value) / (width * SwipeDirection.THRESHOLD))
            } else 0f
            if (progress > 0f) {
                SwipeBadge(
                    liked = offset.value > 0f,
                    modifier = Modifier
                        .align(if (offset.value > 0f) Alignment.TopStart else Alignment.TopEnd)
                        .padding(12.dp)
                        .graphicsLayer { alpha = progress }
                )
            }
        }
    }
}

@Composable
private fun SwipeBadge(liked: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (liked) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.errorContainer
        },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (liked) Icons.Default.Favorite else Icons.Default.Close,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(if (liked) "Like" else "Skip", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The one-time "swipe right if it looks good" hint, shown until the user's first swipe. */
@Composable
fun SwipeHint(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                "Swipe right if it looks good, left to skip. It teaches your suggestions.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Remembers whether the user has swiped yet, so the hint shows once per install. */
@Composable
fun rememberSwipeHintState(): SwipeHintState {
    val context = LocalContext.current
    return remember { SwipeHintState(context.applicationContext) }
}

class SwipeHintState internal constructor(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    var show by mutableStateOf(!prefs.getBoolean(KEY_SWIPED, false))
        private set

    fun swiped() {
        if (!show) return
        show = false
        prefs.edit().putBoolean(KEY_SWIPED, true).apply()
    }

    private companion object {
        const val PREFS = "recommendation_ui"
        const val KEY_SWIPED = "has_swiped"
    }
}

private const val SLIDE_OFF_MILLIS = 220
private const val SPRING_BACK_MILLIS = 180
private const val MAX_TILT_DEGREES = 8f
private const val SLIDE_OFF_FACTOR = 1.2f
