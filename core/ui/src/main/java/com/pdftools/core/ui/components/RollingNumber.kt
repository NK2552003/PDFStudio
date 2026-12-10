package com.pdftools.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.theme.tabular

/**
 * Odometer-style rolling number display using OpenType tabular numerals ("tnum")
 * with 30ms stagger per digit position.
 *
 * Supports integers, decimals, percentages ("-62%", "84%"), and formatted file sizes ("4.2 MB").
 * Respects [LocalReduceMotion]: falls back to a crisp short cross-fade with zero vertical motion.
 */
@Composable
fun RollingNumber(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = LocalTextStyle.current,
  color: Color = LocalContentColor.current,
  contentDescriptionOverride: String? = null,
) {
  val reduceMotion = LocalReduceMotion.current
  val tabularStyle = remember(style) { style.tabular() }
  var previousText by remember { mutableStateOf(text) }
  val isIncreasing = remember(text, previousText) {
    val curNum = extractLeadingNumericValue(text)
    val prevNum = extractLeadingNumericValue(previousText)
    if (curNum != null && prevNum != null) curNum >= prevNum else true
  }

  SideEffect {
    previousText = text
  }

  Row(
    modifier =
      modifier.semantics(mergeDescendants = true) {
        if (contentDescriptionOverride != null) {
          contentDescription = contentDescriptionOverride
        } else {
          contentDescription = text
        }
      },
    verticalAlignment = Alignment.CenterVertically,
  ) {
    text.forEachIndexed { index, ch ->
      val digitDelay =
        if (reduceMotion) 0
        else (index.coerceAtMost(MotionSpec.Stagger.MAX_ITEMS) * MotionSpec.Stagger.DIGIT_STEP_MS)

      if (ch.isDigit()) {
        AnimatedContent(
          targetState = ch,
          transitionSpec = {
            if (reduceMotion) {
              fadeIn(tween(MotionSpec.Duration.INSTANT, easing = MotionSpec.Easings.Standard)) togetherWith
                fadeOut(tween(MotionSpec.Duration.INSTANT, easing = MotionSpec.Easings.Standard))
            } else {
              val enter =
                slideInVertically(
                  animationSpec = tween(
                    durationMillis = MotionSpec.Duration.BASE,
                    delayMillis = digitDelay,
                    easing = MotionSpec.Easings.EmphasizedDecelerate,
                  ),
                ) { fullHeight -> if (isIncreasing) fullHeight else -fullHeight } +
                  fadeIn(
                    tween(
                      durationMillis = MotionSpec.Duration.FAST,
                      delayMillis = digitDelay,
                      easing = MotionSpec.Easings.EmphasizedDecelerate,
                    )
                  )
              val exit =
                slideOutVertically(
                  animationSpec = tween(
                    durationMillis = MotionSpec.Duration.FAST,
                    delayMillis = digitDelay,
                    easing = MotionSpec.Easings.EmphasizedAccelerate,
                  ),
                ) { fullHeight -> if (isIncreasing) -fullHeight else fullHeight } +
                  fadeOut(
                    tween(
                      durationMillis = MotionSpec.Duration.INSTANT,
                      delayMillis = digitDelay,
                      easing = MotionSpec.Easings.EmphasizedAccelerate,
                    )
                  )
              enter togetherWith exit
            }
          },
          label = "rollingDigit_$index",
        ) { digit ->
          Text(
            text = digit.toString(),
            style = tabularStyle,
            color = color,
            maxLines = 1,
            softWrap = false,
          )
        }
      } else {
        Text(
          text = ch.toString(),
          style = tabularStyle,
          color = color,
          maxLines = 1,
          softWrap = false,
        )
      }
    }
  }
}

@Composable
fun RollingNumber(
  value: Int,
  modifier: Modifier = Modifier,
  prefix: String = "",
  suffix: String = "",
  style: TextStyle = LocalTextStyle.current,
  color: Color = LocalContentColor.current,
) {
  RollingNumber(
    text = "$prefix$value$suffix",
    modifier = modifier,
    style = style,
    color = color,
  )
}

internal fun extractLeadingNumericValue(input: String): Double? {
  val match = Regex("-?\\d+(\\.\\d+)?").find(input) ?: return null
  return match.value.toDoubleOrNull()
}
