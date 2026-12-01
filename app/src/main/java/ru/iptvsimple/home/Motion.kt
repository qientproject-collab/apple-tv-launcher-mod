package ru.iptvsimple.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Движение элемента в фокусе — по образцу tvOS:
 * - [lift] — подъём: элемент плавно увеличивается, всплывает и отбрасывает мягкую тень;
 * - [press] — при нажатии ОК элемент «вдавливается» и возвращается;
 * - [tiltX]/[tiltY] — получив фокус, плитка слегка качается в сторону движения и успокаивается;
 * - [sheen] — по стеклу один раз медленно проходит блик.
 */
@Stable
class FocusMotion(
    val lift: State<Float>,
    val press: State<Float>,
    val tiltX: Animatable<Float, *>,
    val tiltY: Animatable<Float, *>,
    val sheen: Animatable<Float, *>,
    /** Масштаб-канал: «подпрыгивает» при фокусе (подпружинено), в отличие от [lift] с тенью. */
    val pop: State<Float> = lift,
)

/** Кривая «ease out» Apple: быстрый старт, долгое мягкое торможение. */
val AppleEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/** Пружина подъёма: без «перелёта», около 0,4 с — как фокус на Apple TV. */
fun <T> liftSpring() = spring<T>(dampingRatio = 0.9f, stiffness = 120f)

/** Жидкий подъём tvOS: overshoot-масштаб + усиленный наклон + тень. Ставится ДО clip. */
fun Modifier.liquidLift(motion: FocusMotion, shape: Shape, maxScale: Float = LiftSpec.Tile): Modifier = this
    .graphicsLayer {
        // Сырой lift (без clamp) — для overshoot-масштаба в liquidScale.
        val rawLift = motion.lift.value
        // Clamped lift — для подъёма и тени (не уходят в отрицательное).
        val lift = rawLift.coerceIn(0f, 1f)
        val press = motion.press.value.coerceIn(0f, 1f)
        val s = liquidScale(rawLift, press, maxScale)
        scaleX = s
        scaleY = s
        translationY = -LiftSpec.LiftDp.toPx() * lift + 1.5.dp.toPx() * press
        rotationY = motion.tiltX.value * 1.25f
        rotationX = motion.tiltY.value * 1.25f
        cameraDistance = 12f * density
        shadowElevation = LiftSpec.ShadowDp.toPx() * lift * (1f - 0.45f * press)
        this.shape = shape
        clip = false
        ambientShadowColor = Color.Black
        spotShadowColor = Color.Black
    }

/** Пружина «pop» при получении фокуса: ~9 % overshoot, оседает за ~0,38 с. */
fun <T> popInSpring() = spring<T>(dampingRatio = 0.62f, stiffness = 300f)

/** Пружина при снятии фокуса: без «провала», плитка не сжимается ниже 1.0. */
fun <T> popOutSpring() = spring<T>(dampingRatio = 1f, stiffness = 220f)

/** Токены «жидкого» подъёма tvOS: единый масштаб по классам поверхностей. */
object LiftSpec {
    const val Tile = 1.10f
    const val Cover = 1.06f
    const val Button = 1.08f
    const val Row = 1.03f
    const val PressDip = 0.05f
    val LiftDp = 6.dp
    val ShadowDp = 22.dp
}

/** Пружина «жидкого» подъёма tvOS: недодемпфирована — ~8 % overshoot, оседает за ~0,45 с. */
fun <T> liquidSpring() = spring<T>(dampingRatio = 0.62f, stiffness = 210f)

/**
 * Масштаб «жидкого» подъёма: рост с [lift], провал с [press], overshoot на входе.
 * Внутренний — доступен тесту; [maxScale] — пик в фокусе.
 * [LiftSpec.PressDip] — единый коэффициент провала при нажатии (0.05f).
 */
internal fun liquidScale(lift: Float, press: Float, maxScale: Float): Float =
    1f + (maxScale - 1f) * lift.coerceIn(-0.1f, 1.15f) - LiftSpec.PressDip * press.coerceIn(0f, 1f)

@Composable
fun rememberFocusMotion(
    focused: Boolean,
    pressed: Boolean,
    liftSpec: AnimationSpec<Float> = liftSpring(),
): FocusMotion {
    val lift = animateFloatAsState(if (focused) 1f else 0f, liftSpec, label = "lift")
    // «Поп» — подпрыгивающий масштаб. Только focusLift-режимы читают pop; liquidLift не влияет.
    val pop = animateFloatAsState(
        if (focused) 1f else 0f,
        if (focused) popInSpring() else popOutSpring(),
        label = "pop",
    )
    val down = focused && pressed
    val press = animateFloatAsState(
        if (down) 1f else 0f,
        if (down) spring(dampingRatio = 0.85f, stiffness = 600f) else spring(dampingRatio = 0.5f, stiffness = 380f),
        label = "press",
    )
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    val sheen = remember { Animatable(-1f) }
    LaunchedEffect(focused) {
        if (!focused) {
            // Наклон плавно гаснет, как раньше; блик снимаем сразу — он всё равно умножается на подъём.
            sheen.snapTo(-1f)
            launch { tiltX.animateTo(0f, spring(stiffness = 120f)) }
            launch { tiltY.animateTo(0f, spring(stiffness = 120f)) }
            return@LaunchedEffect
        }
        launch {
            tiltX.snapTo(NavDirection.dx * 4f)
            tiltX.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 70f))
        }
        launch {
            tiltY.snapTo(-NavDirection.dy * 3f)
            tiltY.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 70f))
        }
        launch {
            sheen.snapTo(-0.5f)
            sheen.animateTo(1.5f, tween(1700, delayMillis = 180, easing = AppleEase))
        }
    }
    return remember(lift, press, tiltX, tiltY, sheen, pop) { FocusMotion(lift, press, tiltX, tiltY, sheen, pop) }
}

/**
 * Применяет [FocusMotion]: масштаб [maxScale] в фокусе, подъём, тень и наклон.
 * Ставится до clip/background элемента.
 */
fun Modifier.focusLift(motion: FocusMotion, shape: Shape, maxScale: Float = LiftSpec.Tile, shadow: Boolean = true): Modifier = this
    .graphicsLayer {
        val lift = motion.lift.value.coerceIn(0f, 1f)
        // scale идёт через «pop» (подпрыгивает), тень/подъём — через «lift» (оседает без колебаний).
        val s = 1f + (maxScale - 1f) * motion.pop.value - LiftSpec.PressDip * motion.press.value
        scaleX = s
        scaleY = s
        translationY = -LiftSpec.LiftDp.toPx() * lift + 1.5.dp.toPx() * motion.press.value
        rotationY = motion.tiltX.value
        rotationX = motion.tiltY.value
        cameraDistance = 12f * density
        if (shadow) shadowElevation = LiftSpec.ShadowDp.toPx() * lift * (1f - 0.45f * motion.press.value.coerceIn(0f, 1f))
        this.shape = shape
        clip = false
        ambientShadowColor = Color.Black
        spotShadowColor = Color.Black
    }

/** Жидкий глянец: верхнее свечение + блик-пятно (растёт с подъёмом, съезжает против наклона) + ободок + однократный sweep. Ставится после clip. */
fun Modifier.focusGloss(motion: FocusMotion, shape: Shape? = null): Modifier = drawWithCache {
    // Кисти строятся один раз в начале и двигаются translate() — без новых Brush каждый кадр.
    val w = size.width
    val h = size.height
    val top = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.12f), 0.55f to Color.Transparent)
    val sheenSize = Size(w * 1.4f, h)
    val sheen = Brush.linearGradient(
        0f to Color.Transparent, 0.4f to Color.White.copy(alpha = 0f),
        0.5f to Color.White.copy(alpha = 0.20f),
        0.6f to Color.White.copy(alpha = 0f), 1f to Color.Transparent,
        start = Offset(-w * 0.7f, 0f), end = Offset(w * 0.7f, h),
    )
    val spotR = maxOf(w, h) * 0.75f
    val spot = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.22f), 0.45f to Color.White.copy(alpha = 0.06f), 1f to Color.Transparent,
        center = Offset.Zero, radius = spotR,
    )
    val rimOutline = shape?.createOutline(size, layoutDirection, this)
    val rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.38f), 0.5f to Color.White.copy(alpha = 0.05f), 1f to Color.Transparent)
    val rimStroke = Stroke(width = 1.5.dp.toPx())
    onDrawWithContent {
        drawContent()
        val lift = motion.lift.value.coerceIn(0f, 1f)
        if (lift <= 0.01f) return@onDrawWithContent
        drawRect(top, alpha = lift)
        val cx = w * (0.5f - 0.04f * motion.tiltX.value)
        val cy = h * (0.45f - 0.40f * lift) + h * 0.05f * motion.tiltY.value
        translate(cx, cy) { drawCircle(spot, radius = spotR, center = Offset.Zero, alpha = lift) }
        if (rimOutline != null) drawOutline(rimOutline, rim, alpha = lift, style = rimStroke)
        val p = motion.sheen.value
        if (p > -0.5f && p < 1.5f) {
            withTransform({ translate(left = w * p) }) {
                drawRect(sheen, topLeft = Offset(-w * 0.7f, 0f), size = sheenSize, alpha = lift)
            }
        }
        val pr = motion.press.value.coerceIn(0f, 1f)
        if (pr > 0.01f) drawRect(Color.Black, alpha = 0.08f * pr)
    }
}

/** Покачивание при перестановке — как значки на Apple TV в режиме «Переместить». */
@Composable
fun Modifier.wiggle(active: Boolean): Modifier {
    if (!active) return this
    val t = rememberInfiniteTransition(label = "wiggle")
    val angle = t.animateFloat(
        initialValue = -1.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(130, easing = LinearEasing), RepeatMode.Reverse),
        label = "wiggleAngle",
    )
    return graphicsLayer { rotationZ = angle.value }
}
