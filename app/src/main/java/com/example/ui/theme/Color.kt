package com.example.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Warm Japanese Stationery (Washi Paper) - Light Palette
val WashiBackground = Color(0xFFFAF7F2)
val WashiSurface = Color(0xFFFFFFFF)
val WashiSurfaceVariant = Color(0xFFF1ECE2)
val WashiOutline = Color(0xFFD6CFC2)
val CharcoalInk = Color(0xFF1A1F2B)
val MutedInk = Color(0xFF5A6273)
val CobaltPrimary = Color(0xFF234FB5)
val CobaltContainer = Color(0xFFDCE6FF)
val OnCobaltContainer = Color(0xFF0E296B)
val VermilionAccent = Color(0xFFC93B32)
val VermilionContainer = Color(0xFFFDE8E6)
val AntiqueGold = Color(0xFFB57B14)

// Sumi Slate - Dark Palette
val SumiBackground = Color(0xFF11141B)
val SumiSurface = Color(0xFF191E28)
val SumiSurfaceVariant = Color(0xFF232938)
val SumiOutline = Color(0xFF394154)
val AlabasterInk = Color(0xFFF1F4F9)
val SoftSlateInk = Color(0xFFA0A9BC)
val SkyCobaltPrimary = Color(0xFF7CA7FF)
val SkyCobaltContainer = Color(0xFF1F3462)
val OnSkyCobaltContainer = Color(0xFFDCE7FF)
val CoralAccent = Color(0xFFFF7A70)
val CoralContainer = Color(0xFF421E20)
val WarmGoldDark = Color(0xFFE6B555)

// Difficulty Semantic Colors
val EasyGreenLight = Color(0xFF216E4E)
val EasyContainerLight = Color(0xFFE4F4EC)
val EasyGreenDark = Color(0xFF6DD4A3)
val EasyContainerDark = Color(0xFF163528)

val MediumAmberLight = Color(0xFFA85D00)
val MediumContainerLight = Color(0xFFFFF1DB)
val MediumAmberDark = Color(0xFFF5B759)
val MediumContainerDark = Color(0xFF3C2910)

val HardCrimsonLight = Color(0xFFB8322A)
val HardContainerLight = Color(0xFFFCE9E7)
val HardCrimsonDark = Color(0xFFFF837A)
val HardContainerDark = Color(0xFF411B1A)

val LightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = OnCobaltContainer,
    secondary = VermilionAccent,
    onSecondary = Color.White,
    secondaryContainer = VermilionContainer,
    onSecondaryContainer = Color(0xFF61130E),
    tertiary = AntiqueGold,
    onTertiary = Color.White,
    background = WashiBackground,
    onBackground = CharcoalInk,
    surface = WashiSurface,
    onSurface = CharcoalInk,
    surfaceVariant = WashiSurfaceVariant,
    onSurfaceVariant = MutedInk,
    outline = WashiOutline,
    outlineVariant = Color(0xFFE5DFD3),
    error = VermilionAccent,
    onError = Color.White,
    errorContainer = VermilionContainer,
    onErrorContainer = Color(0xFF731914)
)

val DarkColorScheme = darkColorScheme(
    primary = SkyCobaltPrimary,
    onPrimary = Color(0xFF0A204E),
    primaryContainer = SkyCobaltContainer,
    onPrimaryContainer = OnSkyCobaltContainer,
    secondary = CoralAccent,
    onSecondary = Color(0xFF54100C),
    secondaryContainer = CoralContainer,
    onSecondaryContainer = Color(0xFFFFDAD6),
    tertiary = WarmGoldDark,
    onTertiary = Color(0xFF3E2900),
    background = SumiBackground,
    onBackground = AlabasterInk,
    surface = SumiSurface,
    onSurface = AlabasterInk,
    surfaceVariant = SumiSurfaceVariant,
    onSurfaceVariant = SoftSlateInk,
    outline = SumiOutline,
    outlineVariant = Color(0xFF2B3242),
    error = CoralAccent,
    onError = Color(0xFF56100C),
    errorContainer = CoralContainer,
    onErrorContainer = Color(0xFFFFDAD6)
)

@Immutable
data class SudokuBoardColors(
    val boardBackground: Color,
    val outerBorder: Color,
    val boxDivider: Color,
    val cellDivider: Color,
    val selectedCell: Color,
    val selectedRing: Color,
    val peerHighlight: Color,
    val sameValueHighlight: Color,
    val conflictBackground: Color,
    val hintBackground: Color,
    val givenText: Color,
    val userText: Color,
    val conflictText: Color,
    val notesText: Color,
    val easyAccent: Color,
    val easyContainer: Color,
    val mediumAccent: Color,
    val mediumContainer: Color,
    val hardAccent: Color,
    val hardContainer: Color
)

val LightSudokuBoardColors = SudokuBoardColors(
    boardBackground = WashiSurface,
    outerBorder = CharcoalInk,
    boxDivider = Color(0xFF2E3546),
    cellDivider = Color(0xFFDCD6C9),
    selectedCell = Color(0xFFD2E2FF),
    selectedRing = CobaltPrimary,
    peerHighlight = Color(0xFFF3EFE6),
    sameValueHighlight = Color(0xFFE1EBFF),
    conflictBackground = Color(0xFFFCE2E0),
    hintBackground = Color(0xFFFFF4D6),
    givenText = CharcoalInk,
    userText = CobaltPrimary,
    conflictText = VermilionAccent,
    notesText = Color(0xFF5E6678),
    easyAccent = EasyGreenLight,
    easyContainer = EasyContainerLight,
    mediumAccent = MediumAmberLight,
    mediumContainer = MediumContainerLight,
    hardAccent = HardCrimsonLight,
    hardContainer = HardContainerLight
)

val DarkSudokuBoardColors = SudokuBoardColors(
    boardBackground = SumiSurface,
    outerBorder = Color(0xFF8A95AE),
    boxDivider = Color(0xFF6B7690),
    cellDivider = Color(0xFF2E3547),
    selectedCell = Color(0xFF2A4273),
    selectedRing = SkyCobaltPrimary,
    peerHighlight = Color(0xFF222838),
    sameValueHighlight = Color(0xFF213358),
    conflictBackground = Color(0xFF472023),
    hintBackground = Color(0xFF3A311A),
    givenText = AlabasterInk,
    userText = SkyCobaltPrimary,
    conflictText = CoralAccent,
    notesText = Color(0xFF98A3B9),
    easyAccent = EasyGreenDark,
    easyContainer = EasyContainerDark,
    mediumAccent = MediumAmberDark,
    mediumContainer = MediumContainerDark,
    hardAccent = HardCrimsonDark,
    hardContainer = HardContainerDark
)

val LocalSudokuBoardColors = staticCompositionLocalOf { LightSudokuBoardColors }
