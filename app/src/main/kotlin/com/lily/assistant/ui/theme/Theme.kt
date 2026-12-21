package com.lily.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lily.assistant.R

val SpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

object CyberColors {
    val DeepVoid = Color(0xFF030A16)
    val NavyPanel = Color(0xCC07162E)
    val CardSurface = Color(0xD90A1E3D)
    val CardSurfaceElevated = Color(0xE60F2952)
    val NeonCyan = Color(0xFF00E5FF)
    val ElectricBlue = Color(0xFF38BDF8)
    val NeonMint = Color(0xFF22D3EE)
    val NeonGreen = Color(0xFF4ADE80)
    val NeonAmber = Color(0xFFFBBF24)
    val NeonPink = Color(0xFFF472B6)
    val NeonBorder = Color(0x8800E5FF)
    val NeonBorderBright = Color(0xCC00E5FF)
    val MutedText = Color(0xB3CBD5E1)
    val PureWhite = Color(0xFFF8FAFC)
}

private val CyberDarkScheme = darkColorScheme(
    primary = CyberColors.NeonCyan,
    secondary = CyberColors.ElectricBlue,
    tertiary = CyberColors.NeonAmber,
    background = CyberColors.DeepVoid,
    surface = CyberColors.NavyPanel,
    surfaceVariant = CyberColors.CardSurface,
    onPrimary = CyberColors.DeepVoid,
    onSecondary = CyberColors.DeepVoid,
    onBackground = CyberColors.PureWhite,
    onSurface = CyberColors.PureWhite,
    outline = CyberColors.NeonBorder
)

val CyberTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun LilySuperAssistantTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CyberDarkScheme,
        typography = CyberTypography,
        content = content
    )
}
