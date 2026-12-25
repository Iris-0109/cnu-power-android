package com.cnu.dormpower.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.cnu.dormpower.data.ThemeMode

private val LightColorScheme = lightColorScheme(
  primary = Color(0xFF1A73E8),
  onPrimary = Color(0xFFFFFFFF),
  primaryContainer = Color(0xFFD3E3FD),
  onPrimaryContainer = Color(0xFF041E49),
  secondary = Color(0xFF006A6A),
  onSecondary = Color(0xFFFFFFFF),
  secondaryContainer = Color(0xFFCCE8E7),
  onSecondaryContainer = Color(0xFF002020),
  tertiary = Color(0xFF0B57D0),
  background = Color(0xFFF8F9FA),
  onBackground = Color(0xFF1F1F1F),
  surface = Color(0xFFF8F9FA),
  onSurface = Color(0xFF1F1F1F),
  surfaceVariant = Color(0xFFE8EAED),
  onSurfaceVariant = Color(0xFF5F6368),
  surfaceContainerLowest = Color(0xFFFFFFFF),
  surfaceContainerLow = Color(0xFFFFFFFF),
  surfaceContainer = Color(0xFFF1F3F4),
  surfaceContainerHigh = Color(0xFFE8EAED),
  outlineVariant = Color(0xFFDADCE0),
  error = Color(0xFFD93025),
  errorContainer = Color(0xFFFCE8E6),
  onErrorContainer = Color(0xFF410E0B),
)

private val DarkColorScheme = darkColorScheme(
  primary = Color(0xFFA8C7FA),
  onPrimary = Color(0xFF062E6F),
  primaryContainer = Color(0xFF0842A0),
  onPrimaryContainer = Color(0xFFD3E3FD),
  secondary = Color(0xFF4FD8D8),
  onSecondary = Color(0xFF003737),
  secondaryContainer = Color(0xFF004F4F),
  onSecondaryContainer = Color(0xFFCCE8E7),
  tertiary = Color(0xFF7FCFFF),
  background = Color(0xFF111318),
  onBackground = Color(0xFFE3E3E3),
  surface = Color(0xFF111318),
  onSurface = Color(0xFFE3E3E3),
  surfaceVariant = Color(0xFF282A2F),
  onSurfaceVariant = Color(0xFF9AA0A6),
  surfaceContainerLowest = Color(0xFF0C0E13),
  surfaceContainerLow = Color(0xFF1A1C22),
  surfaceContainer = Color(0xFF202228),
  surfaceContainerHigh = Color(0xFF2A2D35),
  outlineVariant = Color(0xFF3C4043),
  error = Color(0xFFF28B82),
  errorContainer = Color(0xFF5C1916),
  onErrorContainer = Color(0xFFFAD2CF),
)

object StatusColors {
  val WarningLight = Color(0xFFD97706)
  val WarningDark = Color(0xFFFBBF24)
  val WarningContainerLight = Color(0xFFFEF3C7)
  val WarningContainerDark = Color(0xFF451A03)
  val AcChartLight = Color(0xFF00897B)
  val AcChartDark = Color(0xFF4DB6AC)
}

@Composable
fun DormPowerTheme(
  themeMode: ThemeMode = ThemeMode.SYSTEM,
  content: @Composable () -> Unit,
) {
  val darkTheme = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
  }

  val colorScheme = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      val context = LocalContext.current
      if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    darkTheme -> DarkColorScheme
    else -> LightColorScheme
  }

  MaterialTheme(
    colorScheme = colorScheme,
    content = content,
  )
}
