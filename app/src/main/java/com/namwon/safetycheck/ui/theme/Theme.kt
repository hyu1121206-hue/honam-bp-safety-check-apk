package com.namwon.safetycheck.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ===== ADT캡스 공식 브랜드 컬러 =====
val BrandNavy = Color(0xFF092049)      // 딥 네이비
val BrandRoyal = Color(0xFF003594)     // 로열 블루
val BrandLightBlue = Color(0xFF99CBFA) // 라이트 블루

private val LightColors = lightColorScheme(
    primary = BrandNavy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6F7),
    onPrimaryContainer = BrandNavy,
    secondary = BrandRoyal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE7FF),
    onSecondaryContainer = Color(0xFF001B4D),
    tertiary = Color(0xFF2F6FD6),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6E7FF),
    onTertiaryContainer = BrandNavy,
    background = Color(0xFFF4F7FB),
    onBackground = Color(0xFF101828),
    surface = Color.White,
    onSurface = Color(0xFF101828),
    surfaceVariant = Color(0xFFEAF0F8),
    onSurfaceVariant = Color(0xFF475467),
    outline = Color(0xFFC3CEDD),
    outlineVariant = Color(0xFFDDE5EF),
    error = Color(0xFFD92D20),
    onError = Color.White,
    errorContainer = Color(0xFFFDE7E7),
    onErrorContainer = Color(0xFF8A1C13),
)

private val DarkColors = darkColorScheme(
    primary = BrandLightBlue,
    onPrimary = BrandNavy,
    primaryContainer = Color(0xFF13315C),
    onPrimaryContainer = Color(0xFFDCE6F7),
    secondary = Color(0xFF8FB8FF),
    onSecondary = BrandNavy,
    secondaryContainer = Color(0xFF0C2A61),
    onSecondaryContainer = Color(0xFFDCE7FF),
    tertiary = BrandLightBlue,
    onTertiary = BrandNavy,
    tertiaryContainer = Color(0xFF0C2A61),
    onTertiaryContainer = Color(0xFFD6E7FF),
    background = Color(0xFF07162B),
    onBackground = Color(0xFFE6EAF2),
    surface = Color(0xFF0B1E3A),
    onSurface = Color(0xFFE6EAF2),
    surfaceVariant = Color(0xFF13294A),
    onSurfaceVariant = Color(0xFFB6C2D6),
    outline = Color(0xFF3A4E6E),
    outlineVariant = Color(0xFF1C3355),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF5C1A14),
    onErrorContainer = Color(0xFFFFDAD6),
)

// 기본 system sans (Pretendard 등 별도 폰트 파일 없이도 깔끔한 대기업 톤 유지)
private val AppTypography = Typography()

@Composable
fun SafetyCheckTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content,
    )
}
