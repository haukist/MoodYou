package io.github.haukist.moodyou.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.ui.theme.springPressScale
import java.time.YearMonth

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MonthHeader(
  yearMonth: YearMonth,
  onPreviousMonth: () -> Unit,
  onNextMonth: () -> Unit,
  onSearchClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .statusBarsPadding()
      .padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      FilledTonalIconButton(
        onClick = onPreviousMonth,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.springPressScale(),
      ) {
        Icon(Icons.Rounded.ChevronLeft, contentDescription = "前月")
      }

      Spacer(Modifier.width(8.dp))

      val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.IntOffset>()
      val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
      AnimatedContent(
        targetState = yearMonth,
        transitionSpec = {
          val direction = if (targetState.isAfter(initialState)) 1 else -1
          (slideInHorizontally(animationSpec = spatialSpec) { it * direction / 3 } +
            fadeIn(effectsSpec)) togetherWith
            (slideOutHorizontally(animationSpec = spatialSpec) { -it * direction / 3 } +
              fadeOut(effectsSpec))
        },
        label = "monthTitle",
      ) { targetYm ->
        Text(
          text = LogicalDateHelper.formatYearMonthJa(targetYm),
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }

      Spacer(Modifier.width(8.dp))

      FilledTonalIconButton(
        onClick = onNextMonth,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.springPressScale(),
      ) {
        Icon(Icons.Rounded.ChevronRight, contentDescription = "翌月")
      }
    }

    FilledTonalIconButton(
      onClick = onSearchClick,
      colors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
      ),
      modifier = Modifier.springPressScale(),
    ) {
      Icon(Icons.Rounded.Search, contentDescription = "検索")
    }
  }
}
