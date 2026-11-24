package io.github.haukist.moodyou.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val MoodYouShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(14.dp),
  medium = RoundedCornerShape(22.dp),
  large = RoundedCornerShape(28.dp),
  extraLarge = RoundedCornerShape(36.dp),
)

/** Returns M3 Expressive segmented list item corners (large outer radius, tight inner radius). */
fun groupedCardShape(
  index: Int,
  count: Int,
  outerRadius: Dp = 28.dp,
  innerRadius: Dp = 6.dp,
): RoundedCornerShape {
  if (count <= 1) return RoundedCornerShape(outerRadius)
  return when (index) {
    0 -> RoundedCornerShape(
      topStart = outerRadius,
      topEnd = outerRadius,
      bottomStart = innerRadius,
      bottomEnd = innerRadius,
    )
    count - 1 -> RoundedCornerShape(
      topStart = innerRadius,
      topEnd = innerRadius,
      bottomStart = outerRadius,
      bottomEnd = outerRadius,
    )
    else -> RoundedCornerShape(innerRadius)
  }
}

/** Computes a concentric inner corner radius matching an outer card's padding. */
fun concentricCornerShape(
  outerRadius: Dp,
  padding: Dp,
  minRadius: Dp = 8.dp,
): RoundedCornerShape = RoundedCornerShape((outerRadius - padding).coerceAtLeast(minRadius))
