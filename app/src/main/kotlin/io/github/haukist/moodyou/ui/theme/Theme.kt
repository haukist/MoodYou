package io.github.haukist.moodyou.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import io.github.haukist.moodyou.data.preferences.DEFAULT_CUSTOM_PALETTE_HEXES
import io.github.haukist.moodyou.data.preferences.MoodPaletteId
import io.github.haukist.moodyou.data.preferences.ThemeMode

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoodYouTheme(
  themeMode: ThemeMode = ThemeMode.SYSTEM,
  paletteId: MoodPaletteId = MoodPaletteId.FRESH_MINT,
  useDynamicColor: Boolean = false,
  amoledDark: Boolean = false,
  customPaletteHexes: List<Long> = DEFAULT_CUSTOM_PALETTE_HEXES,
  content: @Composable () -> Unit,
) {
  val isDark = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
  }

  val context = LocalContext.current
  val colorScheme = when {
    useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      val base = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      if (isDark && amoledDark) {
        base.copy(
          background = androidx.compose.ui.graphics.Color.Black,
          surface = androidx.compose.ui.graphics.Color.Black,
        )
      } else {
        base
      }
    }
    isDark && amoledDark -> MoodYouAmoledColorScheme
    isDark -> MoodYouDarkColorScheme
    else -> MoodYouLightColorScheme
  }

  val paletteColors = moodPaletteFor(paletteId, customPaletteHexes)

  CompositionLocalProvider(LocalMoodPalette provides paletteColors) {
    MaterialExpressiveTheme(
      colorScheme = colorScheme,
      motionScheme = MotionScheme.expressive(),
      shapes = MoodYouShapes,
      typography = MoodYouTypography,
      content = content,
    )
  }
}
