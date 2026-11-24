package io.github.haukist.moodyou.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.haukist.moodyou.data.preferences.DEFAULT_CUSTOM_PALETTE_HEXES
import io.github.haukist.moodyou.data.preferences.MoodPaletteId

@Immutable
data class MoodPaletteColors(
  val level5: Color, // 最高
  val level4: Color, // 良い
  val level3: Color, // 普通
  val level2: Color, // 悪い
  val level1: Color, // 最悪
) {
  fun colorForLevel(level: Int): Color = when (level) {
    5 -> level5
    4 -> level4
    3 -> level3
    2 -> level2
    else -> level1
  }

  fun containerForLevel(level: Int, isDark: Boolean): Color {
    val base = colorForLevel(level)
    return base.copy(alpha = if (isDark) 0.24f else 0.16f)
  }

  fun onColorForLevel(level: Int): Color = Color.White
}

fun moodPaletteFor(
  id: MoodPaletteId,
  customHexes: List<Long> = DEFAULT_CUSTOM_PALETTE_HEXES,
): MoodPaletteColors = when (id) {
  MoodPaletteId.FRESH_MINT -> MoodPaletteColors(
    level5 = Color(0xFF00B894),
    level4 = Color(0xFF6CC24A),
    level3 = Color(0xFF3F9BF2),
    level2 = Color(0xFFFF9F43),
    level1 = Color(0xFFEE5253),
  )
  MoodPaletteId.WARM_SUNSET -> MoodPaletteColors(
    level5 = Color(0xFFFF6B35),
    level4 = Color(0xFFF7B801),
    level3 = Color(0xFF5D8AA8),
    level2 = Color(0xFFEC407A),
    level1 = Color(0xFF7E57C2),
  )
  MoodPaletteId.OCEAN_CALM -> MoodPaletteColors(
    level5 = Color(0xFF00897B),
    level4 = Color(0xFF26A69A),
    level3 = Color(0xFF5C6BC0),
    level2 = Color(0xFF7986CB),
    level1 = Color(0xFF546E7A),
  )
  MoodPaletteId.PASTEL_BERRY -> MoodPaletteColors(
    level5 = Color(0xFF2EC4B6),
    level4 = Color(0xFF6BCB77),
    level3 = Color(0xFF64B5F6),
    level2 = Color(0xFFF4A261),
    level1 = Color(0xFFE76F51),
  )
  MoodPaletteId.CUSTOM -> {
    val safe = if (customHexes.size == 5) customHexes else DEFAULT_CUSTOM_PALETTE_HEXES
    MoodPaletteColors(
      level5 = Color(safe[0]),
      level4 = Color(safe[1]),
      level3 = Color(safe[2]),
      level2 = Color(safe[3]),
      level1 = Color(safe[4]),
    )
  }
}

val LocalMoodPalette = staticCompositionLocalOf { moodPaletteFor(MoodPaletteId.FRESH_MINT) }

val MoodYouLightColorScheme = lightColorScheme(
  primary = Color(0xFF0D7A5F),
  onPrimary = Color(0xFFFFFFFF),
  primaryContainer = Color(0xFFB5F2D9),
  onPrimaryContainer = Color(0xFF002117),
  secondary = Color(0xFF43685B),
  onSecondary = Color(0xFFFFFFFF),
  secondaryContainer = Color(0xFFC5EEDE),
  onSecondaryContainer = Color(0xFF022018),
  tertiary = Color(0xFF3E6375),
  onTertiary = Color(0xFFFFFFFF),
  tertiaryContainer = Color(0xFFC1E8FD),
  onTertiaryContainer = Color(0xFF001F2A),
  error = Color(0xFFBA1A1A),
  onError = Color(0xFFFFFFFF),
  errorContainer = Color(0xFFFFDAD6),
  onErrorContainer = Color(0xFF410002),
  background = Color(0xFFF5FAF6),
  onBackground = Color(0xFF171D1A),
  surface = Color(0xFFF5FAF6),
  onSurface = Color(0xFF171D1A),
  surfaceVariant = Color(0xFFDCE5DF),
  onSurfaceVariant = Color(0xFF3F4944),
  outline = Color(0xFF6F7973),
  outlineVariant = Color(0xFFBEC9C2),
  surfaceContainerLowest = Color(0xFFFFFFFF),
  surfaceContainerLow = Color(0xFFEFF5F0),
  surfaceContainer = Color(0xFFE9EFEB),
  surfaceContainerHigh = Color(0xFFE3EAE5),
  surfaceContainerHighest = Color(0xFFDDE4DF),
)

val MoodYouDarkColorScheme = darkColorScheme(
  primary = Color(0xFF7FD9B8),
  onPrimary = Color(0xFF00382A),
  primaryContainer = Color(0xFF00513E),
  onPrimaryContainer = Color(0xFFB5F2D9),
  secondary = Color(0xFFAAD2C2),
  onSecondary = Color(0xFF13372C),
  secondaryContainer = Color(0xFF2B4E42),
  onSecondaryContainer = Color(0xFFC5EEDE),
  tertiary = Color(0xFFA5CCE0),
  onTertiary = Color(0xFF093445),
  tertiaryContainer = Color(0xFF254B5D),
  onTertiaryContainer = Color(0xFFC1E8FD),
  error = Color(0xFFFFB4AB),
  onError = Color(0xFF690005),
  errorContainer = Color(0xFF93000A),
  onErrorContainer = Color(0xFFFFDAD6),
  background = Color(0xFF0F1512),
  onBackground = Color(0xFFDFE4E0),
  surface = Color(0xFF0F1512),
  onSurface = Color(0xFFDFE4E0),
  surfaceVariant = Color(0xFF3F4944),
  onSurfaceVariant = Color(0xFFBEC9C2),
  outline = Color(0xFF89938D),
  outlineVariant = Color(0xFF3F4944),
  surfaceContainerLowest = Color(0xFF0A100D),
  surfaceContainerLow = Color(0xFF171D1A),
  surfaceContainer = Color(0xFF1B211E),
  surfaceContainerHigh = Color(0xFF252B28),
  surfaceContainerHighest = Color(0xFF303633),
)

val MoodYouAmoledColorScheme = MoodYouDarkColorScheme.copy(
  background = Color(0xFF000000),
  surface = Color(0xFF000000),
  outlineVariant = Color(0xFF2C3430),
  surfaceContainerLowest = Color(0xFF080A09),
  surfaceContainerLow = Color(0xFF101311),
  surfaceContainer = Color(0xFF151917),
  surfaceContainerHigh = Color(0xFF1E2320),
  surfaceContainerHighest = Color(0xFF272D2A),
)
