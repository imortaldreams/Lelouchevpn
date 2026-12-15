package com.archivpn.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val MarioRed = Color(0xFFE52521)
val MarioRedDark = Color(0xFFC81915)
val SkyBlue = Color(0xFF5C94FC)
val SkyLight = Color(0xFF8EC5FC)
val CoinYellow = Color(0xFFFBD000)
val CoinGold = Color(0xFFFFB703)
val PipeGreen = Color(0xFF43B047)
val PipeGreenDark = Color(0xFF2E8B57)
val BrickOrange = Color(0xFFE56B1F)
val SuperOrange = Color(0xFFFF7A00)
val CardWhite = Color(0xFFFFFFFF)
val InkDark = Color(0xFF2B2B3A)

private val Scheme = lightColorScheme(
    primary = MarioRed, onPrimary = Color.White,
    secondary = CoinYellow, onSecondary = InkDark,
    tertiary = PipeGreen, onTertiary = Color.White,
    background = SkyLight, onBackground = InkDark,
    surface = CardWhite, onSurface = InkDark,
    surfaceVariant = Color(0xFFFFF3C4), error = MarioRedDark,
)

private val Type = Typography(
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp),
)

@Composable
fun LelouchTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
