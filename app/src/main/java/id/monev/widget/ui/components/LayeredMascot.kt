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
 * tail, the arm if the cat has one, body, then the head with its face on top.
 * Angles are counter-clockwise degrees, the same as layers_preview.py, which is the reference for this renderer.
 *
 * A cat without a [head] layer (Moci, a ball with ears) carries its face on the body and breathes instead: the body and face
 * squash a little about the base ([breath] is the squash at full swing, as a fraction).
 * [tailScale], [headScale] and [armScale] shrink the swings of a cat whose joint only held up to smaller angles.
 */
internal class LayeredMascotSpec(
    @param:DrawableRes val tail: Int,
    @param:DrawableRes val body: Int,
    @param:DrawableRes val head: Int?,
    val faces: Map<WidgetMascotState, Int>,
    @param:DrawableRes val blinkFace: Int,
    val tailPivot: Offset,
    val headPivot: Offset = Offset.Zero,
    @param:DrawableRes val arm: Int? = null,
    val armPivot: Offset = Offset.Zero,
    val tailScale: Float = 1f,
    val headScale: Float = 1f,
    val armScale: Float = 1f,
    val breath: Float = 0f,
)

internal object LayeredMascots {
    /** Themes that have layers; the others keep their still poses. */
    fun forTheme(themeId: String): LayeredMascotSpec? = when (themeId) {
        "chlowie" -> CHLOWIE
        "moci" -> MOCI
        "mbul" -> MBUL
        "cimol" -> CIMOL
        "supri" -> SUPRI
        "bejo" -> BEJO
        "bleki" -> BLEKI
        else -> null
    }

    private fun catFaces(alert: Int, happy: Int, sleep: Int, revision: Int, expired: Int) = mapOf(
        WidgetMascotState.ALERT_RED to alert,
        WidgetMascotState.HAPPY_GREEN to happy,
        WidgetMascotState.CHILL_HOLIDAY to sleep,
        WidgetMascotState.FIX_REVISION to revision,
        WidgetMascotState.EXPIRED_GRAY to expired,
    )

    private val CHLOWIE = LayeredMascotSpec(
        tail = R.drawable.chlowie_layer_tail,
        body = R.drawable.chlowie_layer_body,
        head = R.drawable.chlowie_layer_head,
        faces = catFaces(R.drawable.chlowie_face_alert, R.drawable.chlowie_face_happy, R.drawable.chlowie_face_sleep, R.drawable.chlowie_face_revision, R.drawable.chlowie_face_expired),
        blinkFace = R.drawable.chlowie_face_sleep,
        tailPivot = Offset(0.5229f, 0.9192f),
        headPivot = Offset(0.3643f, 0.5631f),
    )

    private val MOCI = LayeredMascotSpec(
        tail = R.drawable.moci_layer_tail,
        body = R.drawable.moci_layer_body,
        head = null,
        faces = catFaces(R.drawable.moci_face_alert, R.drawable.moci_face_happy, R.drawable.moci_face_sleep, R.drawable.moci_face_revision, R.drawable.moci_face_expired),
        blinkFace = R.drawable.moci_face_sleep,
        tailPivot = Offset(0.7785f, 0.5902f),
        breath = 0.03f,
    )

    private val MBUL = LayeredMascotSpec(
        tail = R.drawable.mbul_layer_tail,
        body = R.drawable.mbul_layer_body,
        head = R.drawable.mbul_layer_head,
        faces = catFaces(R.drawable.mbul_face_alert, R.drawable.mbul_face_happy, R.drawable.mbul_face_sleep, R.drawable.mbul_face_revision, R.drawable.mbul_face_expired),
        blinkFace = R.drawable.mbul_face_sleep,
        tailPivot = Offset(0.8311f, 0.8198f),
        headPivot = Offset(0.4540f, 0.5904f),
        tailScale = 0.5f,
        headScale = 0.7f,
    )

    private val CIMOL = LayeredMascotSpec(
        tail = R.drawable.cimol_layer_tail,
        body = R.drawable.cimol_layer_body,
        head = R.drawable.cimol_layer_head,
        faces = catFaces(R.drawable.cimol_face_alert, R.drawable.cimol_face_happy, R.drawable.cimol_face_sleep, R.drawable.cimol_face_revision, R.drawable.cimol_face_expired),
        blinkFace = R.drawable.cimol_face_sleep,
        tailPivot = Offset(0.5699f, 0.8000f),
        headPivot = Offset(0.4342f, 0.6145f),
    )

    private val SUPRI = LayeredMascotSpec(
        tail = R.drawable.supri_layer_tail,
        body = R.drawable.supri_layer_body,
        head = R.drawable.supri_layer_head,
        faces = catFaces(R.drawable.supri_face_alert, R.drawable.supri_face_happy, R.drawable.supri_face_sleep, R.drawable.supri_face_revision, R.drawable.supri_face_expired),
        blinkFace = R.drawable.supri_face_sleep,
        tailPivot = Offset(0.5640f, 0.8016f),
        headPivot = Offset(0.4531f, 0.5328f),
    )

    private val BEJO = LayeredMascotSpec(
        tail = R.drawable.bejo_layer_tail,
        body = R.drawable.bejo_layer_body,
        head = R.drawable.bejo_layer_head,
        faces = catFaces(R.drawable.bejo_face_alert, R.drawable.bejo_face_happy, R.drawable.bejo_face_sleep, R.drawable.bejo_face_revision, R.drawable.bejo_face_expired),
        blinkFace = R.drawable.bejo_face_sleep,
        tailPivot = Offset(0.3090f, 0.7857f),
        headPivot = Offset(0.4939f, 0.5016f),
        arm = R.drawable.bejo_layer_arm,
        armPivot = Offset(0.7170f, 0.6388f),
    )

    private val BLEKI = LayeredMascotSpec(
        tail = R.drawable.bleki_layer_tail,
        body = R.drawable.bleki_layer_body,
        head = R.drawable.bleki_layer_head,
        faces = catFaces(R.drawable.bleki_face_alert, R.drawable.bleki_face_happy, R.drawable.bleki_face_sleep, R.drawable.bleki_face_revision, R.drawable.bleki_face_expired),
        blinkFace = R.drawable.bleki_face_sleep,
        tailPivot = Offset(0.5228f, 0.7968f),
        headPivot = Offset(0.4196f, 0.5300f),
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
    /** A waving arm (only for a cat that has one) and the breathing of a cat without a head, as a share of its [LayeredMascotSpec.breath]. */
    val armDegrees: Float = 0f,
    val armMillis: Int = 1000,
    val breath: Float = 1f,
    val breathMillis: Int = 2400,
)

/** The most a tap adds on top of the swing, in degrees: tail, head and arm. The layers were checked for the swing plus this. */
internal const val KICK_TAIL_DEGREES = 24f
internal const val KICK_HEAD_DEGREES = 8f
internal const val KICK_ARM_DEGREES = 4f

internal fun layeredMotionFor(state: WidgetMascotState): LayeredMotion = when (state) {
    WidgetMascotState.ALERT_RED -> LayeredMotion(14f, 1300, 3f, 2600, 0f, 1, blinks = true, armDegrees = 10f, armMillis = 900, breath = 1f, breathMillis = 2200)
    WidgetMascotState.HAPPY_GREEN -> LayeredMotion(22f, 650, 5f, 900, 5f, 700, blinks = true, armDegrees = 16f, armMillis = 520, breath = 1.6f, breathMillis = 800)
    WidgetMascotState.CHILL_HOLIDAY -> LayeredMotion(6f, 3200, 2f, 3600, 0f, 1, blinks = false, armDegrees = 3f, armMillis = 3000, breath = 1f, breathMillis = 2800)
    WidgetMascotState.FIX_REVISION -> LayeredMotion(8f, 2200, 4f, 2800, 0f, 1, blinks = true, armDegrees = 5f, armMillis = 1800, breath = 0.8f, breathMillis = 2000)
    WidgetMascotState.EXPIRED_GRAY -> LayeredMotion(3f, 4000, 1.5f, 4500, 0f, 1, blinks = false, armDegrees = 2f, armMillis = 3600, breath = 0.3f, breathMillis = 4200)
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
    armDegrees: () -> Float = { 0f },
    breath: () -> Float = { 0f },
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
        if (spec.arm != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationZ = -armDegrees()
                        transformOrigin = TransformOrigin(spec.armPivot.x, spec.armPivot.y)
                    },
            ) { Layer(spec.arm, filter) }
        }
        if (spec.head == null) {
            // No head layer: the face rides on the body, which breathes about its base.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val squash = breath() * spec.breath
                        scaleY = 1f + squash
                        scaleX = 1f - squash * 0.5f
                        transformOrigin = TransformOrigin(0.5f, BREATH_BASE)
                    },
            ) {
                Layer(spec.body, filter)
                Layer(face, null)
            }
        } else {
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
}

/** Where a head-less cat's breathing squash is anchored: just above the paws, as a fraction of the sprite square. */
private const val BREATH_BASE = 0.95f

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
 * The layered cat for one attendance state: the tail swings, the head sways (an arm waves, a head-less cat breathes), it blinks
 * every few seconds, and a tap makes it flick its tail and tilt its head. Still when [animate] is false or the system has
 * animations off.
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
    val arm = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.armMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "arm",
    )
    val breath = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.breathMillis, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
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
        tailDegrees = { (tail.value * motion.tailDegrees + kick.value * KICK_TAIL_DEGREES) * spec.tailScale },
        headDegrees = { (head.value * motion.headDegrees + kick.value * KICK_HEAD_DEGREES) * spec.headScale },
        armDegrees = { (arm.value * motion.armDegrees + kick.value * KICK_ARM_DEGREES) * spec.armScale },
        breath = { breath.value * motion.breath },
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
