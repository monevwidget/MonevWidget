package id.monev.widget.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.monev.widget.R
import id.monev.widget.widget.WidgetMascotState
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A cat made of layers that move on their own, from tools/mascot-pipeline (layers_build.py writes the numbers).
 * Every layer is a square image of the same size; the pivots are fractions of that square. Back to front:
 * tail, body, then the head with its face on top.
 * Angles are counter-clockwise degrees, the same as layers_preview.py, which is the reference for this renderer.
 */
internal class LayeredMascotSpec(
    @param:DrawableRes val tail: Int,
    @param:DrawableRes val body: Int,
    @param:DrawableRes val head: Int,
    val faces: Map<WidgetMascotState, Int>,
    @param:DrawableRes val blinkFace: Int,
    val tailPivot: Offset,
    val headPivot: Offset,
)

internal object LayeredMascots {
    /** Themes that have layers; the others keep their still poses. */
    fun forTheme(themeId: String): LayeredMascotSpec? = when (themeId) {
        "chlowie" -> CHLOWIE
        else -> null
    }

    private val CHLOWIE = LayeredMascotSpec(
        tail = R.drawable.chlowie_layer_tail,
        body = R.drawable.chlowie_layer_body,
        head = R.drawable.chlowie_layer_head,
        faces = mapOf(
            WidgetMascotState.ALERT_RED to R.drawable.chlowie_face_alert,
            WidgetMascotState.HAPPY_GREEN to R.drawable.chlowie_face_happy,
            WidgetMascotState.CHILL_HOLIDAY to R.drawable.chlowie_face_sleep,
            WidgetMascotState.FIX_REVISION to R.drawable.chlowie_face_revision,
            WidgetMascotState.EXPIRED_GRAY to R.drawable.chlowie_face_expired,
        ),
        blinkFace = R.drawable.chlowie_face_sleep,
        tailPivot = Offset(0.5229f, 0.9192f),
        headPivot = Offset(0.3643f, 0.5631f),
    )
}

/** How a state moves: swing sizes in degrees, durations of one swing in milliseconds, a hop in dp, and whether it blinks. */
internal data class LayeredMotion(
    val tailDegrees: Float,
    val tailMillis: Int,
    val headDegrees: Float,
    val headMillis: Int,
    val hopDp: Float,
    val hopMillis: Int,
    val blinks: Boolean,
)

internal fun layeredMotionFor(state: WidgetMascotState): LayeredMotion = when (state) {
    WidgetMascotState.ALERT_RED -> LayeredMotion(14f, 1300, 3f, 2600, 0f, 1, blinks = true)
    WidgetMascotState.HAPPY_GREEN -> LayeredMotion(22f, 650, 5f, 900, 5f, 700, blinks = true)
    WidgetMascotState.CHILL_HOLIDAY -> LayeredMotion(6f, 3200, 2f, 3600, 0f, 1, blinks = false)
    WidgetMascotState.FIX_REVISION -> LayeredMotion(8f, 2200, 4f, 2800, 0f, 1, blinks = true)
    WidgetMascotState.EXPIRED_GRAY -> LayeredMotion(3f, 4000, 1.5f, 4500, 0f, 1, blinks = false)
}

/** The layers at the given angles. Stateless on purpose, so tests can freeze any pose; the angles are read inside the draw phase. */
@Composable
internal fun LayeredMascotCanvas(
    spec: LayeredMascotSpec,
    @DrawableRes face: Int,
    tailDegrees: () -> Float,
    headDegrees: () -> Float,
    hopDp: () -> Float,
    desaturate: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val filter = remember(desaturate) {
        if (desaturate) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.15f) }) else null
    }
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .then(semanticsModifier)
            .graphicsLayer { translationY = -hopDp() * density },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = -tailDegrees() // layers_preview.py rotates counter-clockwise, Compose clockwise
                    transformOrigin = TransformOrigin(spec.tailPivot.x, spec.tailPivot.y)
                },
        ) { Layer(spec.tail, filter) }
        Layer(spec.body, filter)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = -headDegrees()
                    transformOrigin = TransformOrigin(spec.headPivot.x, spec.headPivot.y)
                },
        ) {
            Layer(spec.head, filter)
            Layer(face, null)
        }
    }
}

@Composable
private fun Layer(@DrawableRes id: Int, filter: ColorFilter?) {
    Image(
        painter = painterResource(id),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        colorFilter = filter,
    )
}

/**
 * The layered cat for one attendance state: the tail swings, the head sways, it blinks every few seconds, and a tap makes
 * it flick its tail and tilt its head. Still when [animate] is false or the system has animations off.
 */
@Composable
internal fun LayeredMascot(
    spec: LayeredMascotSpec,
    state: WidgetMascotState,
    size: Dp,
    animate: Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val motion = if (animate && !rememberReduceMotion()) layeredMotionFor(state) else null
    val desaturate = state == WidgetMascotState.EXPIRED_GRAY
    if (motion == null) {
        LayeredMascotCanvas(
            spec = spec,
            face = spec.faces.getValue(state),
            tailDegrees = { 0f },
            headDegrees = { 0f },
            hopDp = { 0f },
            desaturate = desaturate,
            size = size,
            modifier = modifier,
            contentDescription = contentDescription,
        )
    } else {
        AnimatedLayeredMascot(spec, state, motion, desaturate, size, modifier, contentDescription)
    }
}

@Composable
private fun AnimatedLayeredMascot(
    spec: LayeredMascotSpec,
    state: WidgetMascotState,
    motion: LayeredMotion,
    desaturate: Boolean,
    size: Dp,
    modifier: Modifier,
    contentDescription: String?,
) {
    val transition = rememberInfiniteTransition(label = "layered-mascot")
    val tail = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.tailMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "tail",
    )
    val head = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.headMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "head",
    )
    val hop = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.hopMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "hop",
    )
    val kick = remember { Animatable(0f) }
    var blinking by remember { mutableStateOf(false) }
    LaunchedEffect(state, motion.blinks) {
        while (motion.blinks) {
            delay(Random.nextLong(2800L, 5200L))
            blinking = true
            delay(130L)
            blinking = false
        }
    }
    val scope = rememberCoroutineScope()
    LayeredMascotCanvas(
        spec = spec,
        face = if (blinking) spec.blinkFace else spec.faces.getValue(state),
        tailDegrees = { tail.value * motion.tailDegrees + kick.value * 24f },
        headDegrees = { head.value * motion.headDegrees + kick.value * 8f },
        hopDp = { hop.value * motion.hopDp },
        desaturate = desaturate,
        size = size,
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures {
                scope.launch {
                    kick.animateTo(1f, tween(110))
                    kick.animateTo(0f, spring(dampingRatio = 0.4f))
                }
            }
        },
        contentDescription = contentDescription,
    )
}
