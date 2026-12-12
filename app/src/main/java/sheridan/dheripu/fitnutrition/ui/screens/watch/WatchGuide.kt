package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.R
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import sheridan.dheripu.fitnutrition.model.health.WatchBrand

/** Which walkthrough to show: getting a watch's app to share, or letting FitNutrition read. */
enum class WatchGuide { SHARE_WATCH, ALLOW_ACCESS }

/**
 * One step and where on it to tap. [image] is a real screenshot of Health Connect; null means
 * the watch's own app, drawn from [WatchBrand.menuPath] because every brand's app differs.
 * Targets are fractions of the picture, so they hold at any size.
 */
private data class GuideStep(
    @DrawableRes val image: Int?,
    val title: String,
    val body: String,
    val targets: List<Rect>,
    val ratio: Float = SCREENSHOT_RATIO
)

private fun stepsFor(guide: WatchGuide, brand: WatchBrand): List<GuideStep> = when (guide) {
    WatchGuide.SHARE_WATCH -> listOf(
        GuideStep(
            null,
            "Open ${brand.companionApp}",
            "Your watch syncs to its own app first. In that app, go to ${brand.pathText}.",
            pathTargets(brand.menuPath.size),
            ratio = MENU_RATIO
        ),
        GuideStep(
            R.drawable.guide_hc_allow,
            "Let it share with Health Connect",
            "Health Connect asks what ${brand.companionApp} may save. Turn on Allow all, " +
                "then tap Allow. Come back here and we check for your watch automatically.",
            listOf(Rect(0.058f, 0.075f, 0.942f, 0.232f), Rect(0.758f, 0.861f, 0.922f, 0.934f)),
            ratio = 900f / 1042f
        )
    )
    WatchGuide.ALLOW_ACCESS -> listOf(
        GuideStep(
            R.drawable.guide_access_allow,
            "Turn on Allow all",
            "We open FitNutrition's page in Health Connect. Turn on Allow all, then come " +
                "back. We check again automatically.",
            listOf(Rect(0.06f, 0.403f, 0.94f, 0.484f)),
            ratio = 445f / 1000f
        )
    )
}

/** One target per menu row, in the same places [MenuPathScreen] draws the rows. */
private fun pathTargets(count: Int): List<Rect> = List(count) { row ->
    val top = PATH_FIRST_ROW + row * PATH_ROW_STEP
    Rect(0.06f, top, 0.94f, top + PATH_ROW_HEIGHT)
}

/**
 * A walkthrough with pictures of the other app and a spotlight on each place to tap.
 * [onAction] opens that app for the chosen watch; [onCheckAgain] is for when the user already
 * did it.
 */
@Composable
internal fun WatchGuideStep(
    guide: WatchGuide,
    onAction: (WatchBrand) -> Unit,
    onCheckAgain: () -> Unit
) {
    var brand by rememberSaveable { mutableStateOf(WatchBrand.FITBIT) }
    val steps = stepsFor(guide, brand)
    var index by rememberSaveable(guide) { mutableIntStateOf(0) }
    val step = steps[index.coerceIn(steps.indices)]

    Text(
        if (steps.size > 1) "STEP ${index + 1} OF ${steps.size}" else "ONE STEP IN HEALTH CONNECT",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    if (guide == WatchGuide.SHARE_WATCH) BrandPicker(brand) { brand = it }
    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "guideStep"
    ) { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                shown.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                shown.body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Spotlight(shown.targets, shown.ratio, Modifier.height(330.dp)) {
                    if (shown.image != null) {
                        Image(
                            painterResource(shown.image),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        MenuPathScreen(brand)
                    }
                }
            }
        }
    }
    if (steps.size > 1) StepNav(index, steps.size) { index = it }
    PrimaryAction(actionLabel(guide, brand)) { onAction(brand) }
    SecondaryAction("I've done it, check again", onCheckAgain)
}

private fun actionLabel(guide: WatchGuide, brand: WatchBrand): String = when {
    guide == WatchGuide.ALLOW_ACCESS || brand.packageName == null -> "Open Health Connect"
    else -> "Open ${brand.companionApp}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrandPicker(selected: WatchBrand, onSelect: (WatchBrand) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WatchBrand.entries.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(option.displayName) }
            )
        }
    }
}

/** A plain drawing of the watch app's menu: its name on top, one row per tap. */
@Composable
private fun MenuPathScreen(brand: WatchBrand) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Text(
            brand.companionApp,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth(0.88f).align(Alignment.TopCenter)
                .padding(top = 28.dp)
        )
        BoxWithConstraints(Modifier.fillMaxSize()) {
            brand.menuPath.forEachIndexed { row, label ->
                val top = maxHeight * (PATH_FIRST_ROW + row * PATH_ROW_STEP)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .padding(start = maxWidth * 0.06f, top = top)
                        .width(maxWidth * 0.88f)
                        .height(maxHeight * PATH_ROW_HEIGHT)
                ) {
                    Box(Modifier.padding(horizontal = 12.dp), Alignment.CenterStart) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepNav(index: Int, count: Int, onIndex: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onIndex(index - 1) }, enabled = index > 0) { Text("Back") }
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            repeat(count) { dot ->
                Box(
                    Modifier.size(if (dot == index) 10.dp else 8.dp).clip(CircleShape).background(
                        if (dot == index) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant
                    )
                )
            }
        }
        TextButton(onClick = { onIndex(index + 1) }, enabled = index < count - 1) { Text("Next") }
    }
}

/**
 * The picture in a phone frame, dimmed except for the place to tap, with a ring and a
 * tapping dot. With two targets it taps them in turn.
 */
@Composable
private fun Spotlight(
    targets: List<Rect>,
    ratio: Float,
    modifier: Modifier,
    picture: @Composable () -> Unit
) {
    val clock = rememberInfiniteTransition(label = "spotlight")
    val time by clock.animateFloat(
        initialValue = 0f,
        targetValue = targets.size.toFloat(),
        animationSpec = infiniteRepeatable(
            tween(TAP_MILLIS * targets.size, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "spotlightTime"
    )
    val ring = MaterialTheme.colorScheme.primary
    val frame = MaterialTheme.colorScheme.onSurface
    Box(
        modifier
            .aspectRatio(ratio)
            .border(6.dp, frame, RoundedCornerShape(30.dp))
            .padding(6.dp)
            .clip(RoundedCornerShape(24.dp))
    ) {
        picture()
        Canvas(
            Modifier.fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            val active = targets.getOrNull(time.toInt().coerceAtMost(targets.lastIndex))
                ?: return@Canvas
            val phase = time - time.toInt()
            val pad = 6.dp.toPx()
            val box = Rect(
                active.left * size.width - pad, active.top * size.height - pad,
                active.right * size.width + pad, active.bottom * size.height + pad
            )
            val corner = CornerRadius(12.dp.toPx())
            drawRect(Color.Black.copy(alpha = 0.55f))
            drawRoundRect(Color.Black, box.topLeft, box.size, corner, blendMode = BlendMode.Clear)
            val grow = 4.dp.toPx() * phase
            drawRoundRect(
                ring,
                Offset(box.left - grow, box.top - grow),
                Size(box.width + grow * 2, box.height + grow * 2),
                corner,
                style = Stroke(width = 3.dp.toPx()),
                alpha = 1f - phase * 0.6f
            )
            // the "finger": presses down in the first half of each beat
            val press = if (phase < 0.5f) 1f - phase else 0.5f + phase / 2
            // sits at the lower right of the target so the label stays readable
            val tip = Offset(box.right - box.width * 0.18f, box.bottom)
            val dot = 9.dp.toPx() * press
            drawCircle(Color.White, dot + 3.dp.toPx(), tip, alpha = 0.95f)
            drawCircle(ring, dot, tip)
        }
    }
}

private const val TAP_MILLIS = 1_600
private const val SCREENSHOT_RATIO = 1080f / 2400f
private const val MENU_RATIO = 0.62f
private const val PATH_FIRST_ROW = 0.2f
private const val PATH_ROW_STEP = 0.13f
private const val PATH_ROW_HEIGHT = 0.08f
