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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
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

/** One real screenshot and where on it to tap. Targets are fractions of the picture. */
private data class GuideFrame(
    @DrawableRes val image: Int,
    /** What to tap here, in the app's own words. */
    val tap: String,
    val targets: List<Rect>
)

/**
 * One walkthrough screen. [frames] are real screenshots, played in order.
 */
private data class GuideScreen(
    val title: String,
    val caption: String,
    val frames: List<GuideFrame>
)

/**
 * The Google Health (Fitbit) app turning on Health Connect sharing, screenshotted on a phone
 * in December 2026. Pixel Watch data goes through the same app.
 */
private val GOOGLE_HEALTH_FRAMES = listOf(
    GuideFrame(
        R.drawable.guide_fitbit_1,
        "Devices and apps",
        listOf(Rect(0.028f, 0.018f, 0.117f, 0.059f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_2,
        "Partner apps",
        listOf(Rect(0.039f, 0.438f, 0.961f, 0.554f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_3,
        "Sync your favorite health apps",
        listOf(Rect(0.042f, 0.466f, 0.958f, 0.579f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_4,
        "Set up",
        listOf(Rect(0.039f, 0.915f, 0.961f, 0.981f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_5,
        "Accept",
        listOf(Rect(0.511f, 0.917f, 0.961f, 0.982f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_6,
        "Select all, then Continue",
        listOf(Rect(0.761f, 0.358f, 0.949f, 0.383f), Rect(0.039f, 0.917f, 0.961f, 0.982f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_7,
        "Allow all, then Allow",
        listOf(Rect(0.058f, 0.514f, 0.942f, 0.602f), Rect(0.757f, 0.940f, 0.921f, 0.981f))
    ),
    GuideFrame(
        R.drawable.guide_fitbit_8,
        "Done",
        listOf(Rect(0.039f, 0.917f, 0.961f, 0.982f))
    )
)

/**
 * Health Connect's own App permissions pages, the same on every phone. Any watch app that has
 * asked for access is listed there, so this route works for watches we have no pictures of.
 * The example app on the screenshots is Google Health.
 */
private val HEALTH_CONNECT_APP_FRAMES = listOf(
    GuideFrame(R.drawable.guide_hc_app_1, "App permissions", listOf(Rect(0.019f, 0.637f, 0.981f, 0.698f))),
    GuideFrame(
        R.drawable.guide_hc_app_2,
        "your watch's app (here, Health)",
        listOf(Rect(0.023f, 0.523f, 0.981f, 0.573f))
    ),
    GuideFrame(R.drawable.guide_hc_app_3, "Fitness and wellness", listOf(Rect(0.037f, 0.438f, 0.981f, 0.500f))),
    GuideFrame(R.drawable.guide_hc_app_4, "Allow all", listOf(Rect(0.060f, 0.378f, 0.940f, 0.466f)))
)

private fun framesFor(brand: WatchBrand): List<GuideFrame> = when (brand) {
    WatchBrand.FITBIT, WatchBrand.PIXEL_WATCH -> GOOGLE_HEALTH_FRAMES
    WatchBrand.SAMSUNG, WatchBrand.GARMIN, WatchBrand.OTHER -> HEALTH_CONNECT_APP_FRAMES
}

private fun watchAppCaption(brand: WatchBrand): String = when (brand) {
    WatchBrand.FITBIT, WatchBrand.PIXEL_WATCH ->
        "In ${brand.companionApp}: ${brand.pathText}"
    WatchBrand.SAMSUNG, WatchBrand.GARMIN, WatchBrand.OTHER ->
        "In ${brand.companionApp}: ${brand.pathText}. Or in Health Connect, as shown: " +
            "App permissions → ${brand.companionApp} → Allow all"
}

private fun screenFor(
    step: WalkthroughStep,
    brand: WatchBrand,
    deniedBefore: Boolean
): GuideScreen? = when (step) {
    WalkthroughStep.WATCH_APP -> GuideScreen(
        "Open your watch's app and turn on Health Connect sharing.",
        watchAppCaption(brand),
        framesFor(brand)
    )
    // after a refusal Android stops showing the request, so we open FitNutrition's own page
    WalkthroughStep.ALLOW_ACCESS -> if (deniedBefore) {
        GuideScreen(
            "Allow FitNutrition to read your data.",
            "In Health Connect: turn on Allow all, then come back",
            listOf(
                GuideFrame(
                    R.drawable.guide_access_allow,
                    "Allow all",
                    listOf(Rect(0.06f, 0.403f, 0.94f, 0.484f))
                )
            )
        )
    } else GuideScreen(
        "Allow FitNutrition to read your data.",
        "In Health Connect: Allow all, then Allow",
        listOf(
            // Health Connect's own sheet asking for FitNutrition's read access
            GuideFrame(
                R.drawable.guide_hc_read_allow,
                "Allow all, then Allow",
                listOf(Rect(0.058f, 0.514f, 0.942f, 0.602f), Rect(0.757f, 0.940f, 0.921f, 0.981f))
            )
        )
    )
    WalkthroughStep.CHECKING -> null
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
    // Back, progress and Skip sit on top so they stay on screen next to the pictures
    StepNav(step, actions)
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
                if (screen.frames.isNotEmpty()) FramePlayer(screen.frames)
            }
        }
    }
    PrimaryAction(actionLabel(step, brand), actions.onAction)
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

/**
 * Plays the screenshots in order, one tap at a time, then starts over. A line under the
 * picture names the tap and counts the screens.
 */
@Composable
private fun FramePlayer(frames: List<GuideFrame>) {
    var index by remember(frames) { mutableIntStateOf(0) }
    LaunchedEffect(frames) {
        while (true) {
            delay(TAP_MILLIS.toLong() * frames[index].targets.size + FRAME_PAUSE_MILLIS)
            index = (index + 1) % frames.size
        }
    }
    val frame = frames[index]
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // keyed so the spotlight starts on the first target of each new screenshot
        key(index) {
            Spotlight(frame.targets, SCREENSHOT_RATIO, Modifier.height(250.dp)) {
                Image(
                    painterResource(frame.image),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (frames.size > 1) {
            Text(
                "${index + 1} of ${frames.size}: tap ${frame.tap}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StepNav(step: WalkthroughStep, actions: WalkthroughActions) {
    val index = step.ordinal
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = actions.onBack) { Text("Back") }
        Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(WalkthroughStep.entries.size) { dot ->
                    Box(
                        Modifier.size(if (dot == index) 10.dp else 8.dp).clip(CircleShape)
                            .background(
                                if (dot <= index) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            )
                    )
                }
            }
            Text(
                "Step ${index + 1} of ${WalkthroughStep.entries.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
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
private const val FRAME_PAUSE_MILLIS = 400L

// every screenshot is a phone screen without its status and navigation bars
private const val SCREENSHOT_RATIO = 1080f / 2220f
