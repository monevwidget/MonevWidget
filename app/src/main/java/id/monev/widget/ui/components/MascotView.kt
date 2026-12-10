package id.monev.widget.ui.components

import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.monev.widget.widget.WidgetMascotState
import id.monev.widget.widget.WidgetThemeAssets

private val LARGE_MASCOT_MIN_SIZE = 96.dp

/** How the mascot moves while it waits, per state. A state without motion simply stays still. */
internal data class MascotMotion(
    val bobDp: Float,
    val bobMillis: Int,
    val tiltDegrees: Float,
    val tiltMillis: Int,
    val squash: Float,
)

internal fun mascotMotionFor(state: WidgetMascotState): MascotMotion? = when (state) {
    WidgetMascotState.HAPPY_GREEN -> MascotMotion(bobDp = 6f, bobMillis = 1100, tiltDegrees = 0f, tiltMillis = 1, squash = 0.04f)
    WidgetMascotState.ALERT_RED -> MascotMotion(bobDp = 0f, bobMillis = 1, tiltDegrees = 5f, tiltMillis = 650, squash = 0f)
    WidgetMascotState.CHILL_HOLIDAY -> MascotMotion(bobDp = 3f, bobMillis = 2800, tiltDegrees = 0f, tiltMillis = 1, squash = 0f)
    WidgetMascotState.FIX_REVISION -> MascotMotion(bobDp = 0f, bobMillis = 1, tiltDegrees = 2.5f, tiltMillis = 1800, squash = 0f)
    WidgetMascotState.EXPIRED_GRAY -> null
}

/** True when the user switched animations off in system settings (or developer options), so nothing should loop. */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            .getOrDefault(false)
    }
}

/**
 * The cat for one attendance state. It breathes, wiggles or floats depending on the state, and stays still when
 * [animate] is false or the system has animations turned off. One door for every screen that shows the mascot.
 */
@Composable
fun MascotView(
    themeId: String,
    state: WidgetMascotState,
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    animate: Boolean = true,
    contentDescription: String? = null,
) {
    // A theme with layers moves its tail and head on its own, but only where there is room to see it.
    val layered = if (size >= LARGE_MASCOT_MIN_SIZE) LayeredMascots.forTheme(WidgetThemeAssets.resolveThemeId(themeId)) else null
    if (layered != null) {
        LayeredMascot(layered, state, size, animate, modifier, contentDescription)
        return
    }
    // Roomy spots (the dashboard hero) get the large art; small tiles keep the light 256 px one.
    @DrawableRes val resId = if (size >= LARGE_MASCOT_MIN_SIZE) {
        WidgetThemeAssets.getLargeMascotDrawable(themeId, state)
    } else {
        WidgetThemeAssets.getMascotDrawable(themeId, state)
    }
    val motion = if (animate && !rememberReduceMotion()) mascotMotionFor(state) else null
    if (motion == null) {
        Image(
            painter = painterResource(resId),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
        )
    } else {
        AnimatedMascotImage(resId, motion, size, modifier, contentDescription)
    }
}

@Composable
private fun AnimatedMascotImage(
    @DrawableRes resId: Int,
    motion: MascotMotion,
    size: Dp,
    modifier: Modifier,
    contentDescription: String?,
) {
    val transition = rememberInfiniteTransition(label = "mascot-motion")
    val bob = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.bobMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "mascot-bob",
    )
    val tilt = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.tiltMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "mascot-tilt",
    )
    Image(
        painter = painterResource(resId),
        contentDescription = contentDescription,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                translationY = -bob.value * motion.bobDp * density
                rotationZ = tilt.value * motion.tiltDegrees
                scaleY = 1f - bob.value * motion.squash * 0.5f + motion.squash * 0.5f
                scaleX = 1f + bob.value * motion.squash * 0.25f
            },
    )
}
