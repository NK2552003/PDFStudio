package com.pdftools.core.ui.motion

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Global reduce-motion state (user preference OR Android system animator duration scale == 0).
 * When true: movement becomes short cross-fades; overshoot, magnification, shimmer, and parallax disable.
 */
val LocalReduceMotion = compositionLocalOf { false }

/**
 * Single source of truth for all durations, easings, springs, stagger rules,
 * rubber-band physics, labor-illusion timing, and Doherty latency thresholds.
 * Screens MUST reference [MotionSpec] instead of creating ad-hoc animation specs.
 */
@Immutable
object MotionSpec {
  object Duration {
    const val INSTANT: Int = 90
    const val FAST: Int = 160
    const val BASE: Int = 260
    const val SLOW: Int = 420
    const val HERO: Int = 600
    const val SHIMMER_CYCLE: Int = 1400
    const val CHANGE_HIGHLIGHT: Int = 600
    const val PRE_PULSE: Int = 120
    const val CONFETTI_MAX: Int = 950
  }

  object Easings {
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val Standard: Easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
  }

  object Springs {
    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.75f, stiffness = 700f)
    fun <T> playful(): SpringSpec<T> = spring(dampingRatio = 0.55f, stiffness = 400f)
    fun <T> gentle(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 200f)
  }

  object Stagger {
    const val STEP_MS: Int = 35
    const val MAX_ITEMS: Int = 8
    val TRANSLATE_Y: Dp = 12.dp
    const val DIGIT_STEP_MS: Int = 30
  }

  object Exaggeration {
    const val CHECKMARK_OVERSHOOT: Float = 1.15f
    const val FAVORITE_STAR_POP: Float = 1.35f
    val WRONG_PASSWORD_SHAKE_DP: Dp = 6.dp
    const val RESULT_HERO_START_SCALE: Float = 0.80f
    const val PRESS_SCALE: Float = 0.96f
    const val DRAG_LIFT_SCALE: Float = 1.05f
    val SWIPE_NUDGE_DP: Dp = 8.dp
  }

  object LaborIllusion {
    const val FAST_OP_THRESHOLD_MS: Long = 1200L
    const val MIN_HOLD_MS: Long = 700L

    /**
     * If a real operation finishes faster than [FAST_OP_THRESHOLD_MS] (1.2s),
     * returns the remaining delay needed to hold at least [MIN_HOLD_MS] (700ms),
     * never delaying beyond 700ms total.
     */
    fun requiredHoldMs(elapsedMs: Long, reduceMotion: Boolean = false): Long {
      if (reduceMotion) return 0L
      if (elapsedMs >= FAST_OP_THRESHOLD_MS) return 0L
      return (MIN_HOLD_MS - elapsedMs).coerceAtLeast(0L)
    }
  }

  object Skeleton {
    const val MIN_DISPLAY_MS: Long = 250L
    const val CROSSFADE_MS: Int = Duration.FAST
  }

  object Doherty {
    const val VISUAL_FEEDBACK_MS: Long = 100L
    const val STATE_CHANGE_BUDGET_MS: Long = 400L
  }

  /**
   * Rubber-banding resistance formula:
   * `offset = distance * 0.55 ^ (|distance| / viewport)`
   */
  fun rubberBandOffset(distancePx: Float, viewportPx: Float, reduceMotion: Boolean = false): Float {
    if (reduceMotion || viewportPx <= 0f || distancePx == 0f) return 0f
    val ratio = (abs(distancePx) / viewportPx).coerceAtMost(4f)
    val resistance = 0.55f.pow(ratio)
    return sign(distancePx) * abs(distancePx) * resistance
  }

  fun <T> enterSpec(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.INSTANT, easing = Easings.Standard)
    else tween(Duration.BASE, easing = Easings.EmphasizedDecelerate)

  fun <T> exitSpec(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.INSTANT, easing = Easings.Standard)
    else tween(Duration.FAST, easing = Easings.EmphasizedAccelerate)

  fun <T> moveSpec(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.INSTANT, easing = Easings.Standard)
    else tween(Duration.BASE, easing = Easings.Standard)

  fun <T> springSnappy(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.INSTANT, easing = Easings.Standard)
    else Springs.snappy()

  fun <T> springPlayful(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.FAST, easing = Easings.Standard)
    else Springs.playful()

  fun <T> springGentle(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.FAST, easing = Easings.Standard)
    else Springs.gentle()

  fun <T> heroSpec(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    if (reduceMotion) tween(Duration.FAST, easing = Easings.Standard)
    else tween(Duration.HERO, easing = Easings.EmphasizedDecelerate)

  fun <T> colorSpec(reduceMotion: Boolean): AnimationSpec<T> =
    tween(
      durationMillis = if (reduceMotion) Duration.INSTANT else Duration.BASE,
      easing = Easings.Standard,
    )

  fun <T> celebrationSpec(reduceMotion: Boolean): FiniteAnimationSpec<T> =
    tween(
      durationMillis = if (reduceMotion) Duration.INSTANT else Duration.CONFETTI_MAX,
      easing = Easings.EmphasizedDecelerate,
    )

  fun staggerDelayMs(index: Int, reduceMotion: Boolean): Int {
    if (reduceMotion) return 0
    return index.coerceIn(0, Stagger.MAX_ITEMS) * Stagger.STEP_MS
  }

  fun isSystemAnimatorDisabled(context: Context): Boolean {
    return runCatching {
      val scale =
        Settings.Global.getFloat(
          context.contentResolver,
          Settings.Global.ANIMATOR_DURATION_SCALE,
          1f,
        )
      scale == 0f
    }.getOrDefault(false)
  }
}

/**
 * Debug-only Doherty threshold (< 400ms) latency monitor.
 * Logs any interaction-to-feedback latency over 400ms and exposes it to the optional debug HUD.
 */
object DohertyLatencyMonitor {
  data class LatencyEvent(
    val action: String,
    val elapsedMs: Long,
    val timestampMs: Long = System.currentTimeMillis(),
  )

  private val _slowEvent = MutableStateFlow<LatencyEvent?>(null)
  val slowEvent: StateFlow<LatencyEvent?> = _slowEvent.asStateFlow()

  private var pendingStartMs: Long = 0L
  private var pendingAction: String = ""

  fun markInteractionStart(action: String) {
    pendingAction = action
    pendingStartMs = System.nanoTime() / 1_000_000L
  }

  fun markFeedbackRendered(action: String = pendingAction) {
    if (pendingStartMs <= 0L) return
    val elapsed = (System.nanoTime() / 1_000_000L) - pendingStartMs
    pendingStartMs = 0L
    if (elapsed > MotionSpec.Doherty.STATE_CHANGE_BUDGET_MS) {
      Log.w("DohertyMonitor", "Slow interaction feedback: $action took ${elapsed}ms (>400ms)")
      _slowEvent.value = LatencyEvent(action = action, elapsedMs = elapsed)
    }
  }

  fun dismissOverlay() {
    _slowEvent.value = null
  }
}

/**
 * First-composition-only staggered entrance:
 * Fade + 12dp translate-up via graphicsLayer (zero relayout), 35ms stagger capped at 8 items.
 * Never re-triggers on scroll or recomposition. Degrades to short cross-fade under Reduce Motion.
 */
fun Modifier.staggeredEntrance(
  index: Int,
  enabled: Boolean = true,
): Modifier = composed {
  val reduceMotion = LocalReduceMotion.current
  val density = LocalDensity.current
  val translatePx = with(density) { MotionSpec.Stagger.TRANSLATE_Y.toPx() }
  val alphaAnim = remember { Animatable(if (!enabled) 1f else 0f) }
  val offsetAnim = remember { Animatable(if (!enabled || reduceMotion) 0f else translatePx) }
  var hasAnimated by remember { mutableStateOf(!enabled) }

  LaunchedEffect(Unit) {
    if (!hasAnimated) {
      hasAnimated = true
      val delayMs = MotionSpec.staggerDelayMs(index, reduceMotion)
      if (delayMs > 0) delay(delayMs.toLong())
      if (reduceMotion) {
        alphaAnim.animateTo(1f, tween(MotionSpec.Duration.INSTANT, easing = MotionSpec.Easings.Standard))
      } else {
        alphaAnim.animateTo(1f, tween(MotionSpec.Duration.BASE, easing = MotionSpec.Easings.EmphasizedDecelerate))
      }
    }
  }

  LaunchedEffect(Unit) {
    if (enabled && !reduceMotion) {
      val delayMs = MotionSpec.staggerDelayMs(index, reduceMotion = false)
      if (delayMs > 0) delay(delayMs.toLong())
      offsetAnim.animateTo(0f, MotionSpec.Springs.gentle())
    }
  }

  this.graphicsLayer {
    alpha = alphaAnim.value
    translationY = if (reduceMotion) 0f else offsetAnim.value
  }
}

/**
 * Anticipation press compression (4% scale-down on press, interruptible spring release).
 */
fun Modifier.pressScale(pressed: Boolean): Modifier = composed {
  val reduceMotion = LocalReduceMotion.current
  val scale by animateFloatAsState(
    targetValue = if (pressed && !reduceMotion) MotionSpec.Exaggeration.PRESS_SCALE else 1f,
    animationSpec = MotionSpec.springSnappy(reduceMotion),
    label = "pressScale",
  )
  this.graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}

/**
 * Change-blindness 600ms highlight flash whenever [triggerKey] changes (ignoring initial composition).
 */
fun Modifier.changeHighlight(
  triggerKey: Any?,
  highlightColor: Color,
): Modifier = composed {
  val reduceMotion = LocalReduceMotion.current
  val flashAlpha = remember { Animatable(0f) }
  var initialized by remember { mutableStateOf(false) }

  LaunchedEffect(triggerKey) {
    if (!initialized) {
      initialized = true
      return@LaunchedEffect
    }
    flashAlpha.snapTo(if (reduceMotion) 0.18f else 0.30f)
    flashAlpha.animateTo(
      targetValue = 0f,
      animationSpec = tween(
        durationMillis = if (reduceMotion) MotionSpec.Duration.FAST else MotionSpec.Duration.CHANGE_HIGHLIGHT,
        easing = MotionSpec.Easings.Standard,
      ),
    )
  }

  this.drawWithContent {
    drawContent()
    if (flashAlpha.value > 0.005f) {
      drawRect(color = highlightColor.copy(alpha = flashAlpha.value))
    }
  }
}

/**
 * Controlled exaggeration: horizontal 6dp damped shake on error (e.g., wrong PDF password).
 * Disabled under Reduce Motion (color/text feedback remains).
 */
fun Modifier.shakeOnError(errorTrigger: Any?): Modifier = composed {
  val reduceMotion = LocalReduceMotion.current
  val density = LocalDensity.current
  val shakePx = with(density) { MotionSpec.Exaggeration.WRONG_PASSWORD_SHAKE_DP.toPx() }
  val offsetX = remember { Animatable(0f) }

  LaunchedEffect(errorTrigger) {
    if (errorTrigger != null && !reduceMotion) {
      val sequence = listOf(-shakePx, shakePx, -shakePx * 0.65f, shakePx * 0.65f, -shakePx * 0.3f, 0f)
      for (target in sequence) {
        offsetX.animateTo(target, tween(45, easing = MotionSpec.Easings.Standard))
      }
    } else {
      offsetX.snapTo(0f)
    }
  }

  this.graphicsLayer {
    translationX = offsetX.value
  }
}

/**
 * Rubber-band overscroll translation applied via graphicsLayer (no relayout).
 */
fun Modifier.rubberBand(
  overscrollPx: Float,
  viewportPx: Float,
  vertical: Boolean = true,
): Modifier = composed {
  val reduceMotion = LocalReduceMotion.current
  val damped = MotionSpec.rubberBandOffset(overscrollPx, viewportPx, reduceMotion)
  this.graphicsLayer {
    if (vertical) translationY = damped else translationX = damped
  }
}

/**
 * Tuned fling physics using [splineBasedDecay]:
 * - [lowFriction] = false (default for vertical lists): stops cleanly with slightly higher friction.
 * - [lowFriction] = true (for long horizontal Convert-to-PDF rows and viewer thumbnail strips): glides further.
 */
@Composable
fun rememberTunedFlingBehavior(lowFriction: Boolean = false): FlingBehavior {
  val density = LocalDensity.current
  return remember(density, lowFriction) {
    val decay = splineBasedDecay<Float>(density)
    val velocityMultiplier = if (lowFriction) 1.18f else 0.88f
    object : FlingBehavior {
      override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) < 50f) return initialVelocity
        var velocityLeft = initialVelocity * velocityMultiplier
        var lastValue = 0f
        androidx.compose.animation.core.AnimationState(
          initialValue = 0f,
          initialVelocity = velocityLeft,
        ).animateDecay(decay) {
          val delta = value - lastValue
          val consumed = scrollBy(delta)
          lastValue = value
          velocityLeft = this.velocity
          if (abs(delta - consumed) > 0.5f) cancelAnimation()
        }
        return velocityLeft
      }
    }
  }
}
