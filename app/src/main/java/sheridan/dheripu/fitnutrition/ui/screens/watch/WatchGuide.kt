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

/** The walkthrough's three screens, in order. */
enum class WalkthroughStep { WATCH_APP, ALLOW_ACCESS, CHECKING }

/**
 * One screen and where on it to tap. [image] is a real screenshot of Health Connect; null means
 * the watch's own app, drawn from [WatchBrand.menuPath] because every brand's app differs.
 * Targets are fractions of the picture, so they hold at any size.
 */
private data class GuideScreen(
    @DrawableRes val image: Int?,
    val title: String,
    val caption: String,
    val targets: List<Rect>,
    val ratio: Float
)

private fun screenFor(
    step: WalkthroughStep,
    brand: WatchBrand,
    deniedBefore: Boolean
): GuideScreen? = when (step) {
    WalkthroughStep.WATCH_APP -> GuideScreen(
        null,
        "Open your watch's app and turn on Health Connect sharing.",
        "In ${brand.companionApp}: ${brand.pathText}",
        pathTargets(brand.menuPath.size),
        MENU_RATIO
    )
    // after a refusal Android stops showing the request, so we open FitNutrition's own page
    WalkthroughStep.ALLOW_ACCESS -> if (deniedBefore) {
        GuideScreen(
            R.drawable.guide_access_allow,
            "Allow FitNutrition to read your data.",
            "In Health Connect: turn on Allow all, then come back",
            listOf(Rect(0.06f, 0.403f, 0.94f, 0.484f)),
            445f / 1000f
        )
    } else GuideScreen(
        // Health Connect's own sheet asking for FitNutrition's read access
        R.drawable.guide_hc_read_allow,
        "Allow FitNutrition to read your data.",
        "In Health Connect: Allow all, then Allow",
        listOf(Rect(0.058f, 0.514f, 0.942f, 0.602f), Rect(0.757f, 0.940f, 0.921f, 0.981f)),
        1080f / 2220f
    )
    WalkthroughStep.CHECKING -> null
}

/** One target per menu row, in the same places [MenuPathScreen] draws the rows. */
private fun pathTargets(count: Int): List<Rect> = List(count) { row ->
    val top = PATH_FIRST_ROW + row * PATH_ROW_STEP
    Rect(0.06f, top, 0.94f, top + PATH_ROW_HEIGHT)
}

/** What the walkthrough asks the screen to do. */
class WalkthroughActions(
    val onBrand: (WatchBrand) -> Unit,
    /** The step's one button: open the watch app, open Health Connect, or check now. */
    val onAction: () -> Unit,
    val onBack: () -> Unit,
    val onSkip: () -> Unit
)

/**
 * Three screens, one sentence and one button each, with pictures of the other app and a
 * spotlight on each place to tap. Spotlights stay on our own pictures: Android doesn't let an
 * app draw over another app without an accessibility permission.
 */
@Composable
internal fun Walkthrough(
    step: WalkthroughStep,
    brand: WatchBrand,
    deniedBefore: Boolean,
    actions: WalkthroughActions
) {
    Text(
        "STEP ${step.ordinal + 1} OF ${WalkthroughStep.entries.size}",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    if (step == WalkthroughStep.WATCH_APP) BrandPicker(brand, actions.onBrand)
    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "walkthroughStep"
    ) { shown ->
        val screen = screenFor(shown, brand, deniedBefore)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (screen == null) {
                CheckingScreen()
            } else {
                Text(
                    screen.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    screen.caption,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val height = if (screen.image == null) 260.dp else 400.dp
                    Spotlight(screen.targets, screen.ratio, Modifier.height(height)) {
                        if (screen.image != null) {
                            Image(
                                painterResource(screen.image),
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
    }
    PrimaryAction(actionLabel(step, brand), actions.onAction)
    StepNav(step, actions)
}

private fun actionLabel(step: WalkthroughStep, brand: WatchBrand): String = when {
    step == WalkthroughStep.CHECKING -> "Check now"
    step == WalkthroughStep.ALLOW_ACCESS || brand.packageName == null -> "Open Health Connect"
    else -> "Open ${brand.companionApp}"
}

/** Step 3 needs no picture: the user is back, and the check starts on its own. */
@Composable
private fun CheckingScreen() {
    Text(
        "You're back. Let's check for data.",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold
    )
    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp)) {
        PairingAnimation(active = true)
    }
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
                .padding(top = 16.dp)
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
                    Row(
                        Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        // the last row is the sharing switch itself
                        if (row == brand.menuPath.lastIndex) MiniSwitch()
                    }
                }
            }
        }
    }
}

/** A small switch in the off position, drawn so it fits a row of the picture. */
@Composable
private fun MiniSwitch() {
    Box(
        Modifier.size(width = 34.dp, height = 20.dp)
            .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
    }
}

@Composable
private fun StepNav(step: WalkthroughStep, actions: WalkthroughActions) {
    val index = step.ordinal
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = actions.onBack) { Text("Back") }
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            repeat(WalkthroughStep.entries.size) { dot ->
                Box(
                    Modifier.size(if (dot == index) 10.dp else 8.dp).clip(CircleShape).background(
                        if (dot <= index) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant
                    )
                )
            }
        }
        // step 3 moves on by itself, so there is nothing left to skip
        TextButton(onClick = actions.onSkip, enabled = step != WalkthroughStep.CHECKING) {
            Text("Skip, I've done this")
        }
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
private const val MENU_RATIO = 1f
private const val PATH_FIRST_ROW = 0.24f
private const val PATH_ROW_STEP = 0.2f
private const val PATH_ROW_HEIGHT = 0.15f
