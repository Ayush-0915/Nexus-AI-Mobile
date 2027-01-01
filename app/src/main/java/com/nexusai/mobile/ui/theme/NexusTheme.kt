package com.nexusai.mobile.ui.theme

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
import com.nexusai.mobile.R
import com.nexusai.mobile.core.EyeTheme

/**
 * Exact official Nexus AI HUD palette taken directly from:
 * - `src/NexusAI.Spatial/Fx.hlsl` (ICE, CYAN, CRIM, GOLD, NAVY)
 * - `src/NexusAI.Spatial/Motion.cs` (Tone)
 * - `website/styles.css` (--bg, --bg-2, --surface, --volt, --crimson, --good, --amber)
 */
object NexusColors {
    val Bg = Color(0xFF070A0F)
    val BgDeep = Color(0xFF05070B)
    val Bg2 = Color(0xFF0B1018)
    val Surface = Color(0xFF0F1621)
    val Surface2 = Color(0xFF121B28)
    val Navy = Color(0xFF021226)

    val Ice = Color(0xFFF1F6F9)
    val InkDim = Color(0xFF98AEBC)
    val InkFaint = Color(0xFF6F8493)
    val Mist = InkDim

    // Exact Fx.hlsl & website accent tokens
    val Volt = Color(0xFF80DBED)       // --volt (Ice Cyan HUD highlight)
    val VoltStrong = Color(0xFF46CBFF) // --volt-strong
    val CyanCore = Color(0xFF2494FF)   // Fx.hlsl CYAN = float3(.14, .58, 1)
    val GoldCore = Color(0xFFFFA326)   // Fx.hlsl GOLD = float3(1, .64, .15)
    val Amber = Color(0xFFF5B85C)      // --amber
    val GoldPale = Color(0xFFFFE4A8)
    val CrimsonCore = Color(0xFFFF2126) // Fx.hlsl CRIM = float3(1, .13, .15)
    val Crimson = Color(0xFFFF3B3F)     // --crimson
    val CrimsonPale = Color(0xFFFFDBD6)
    val Green = Color(0xFF8CD6A8)       // --good

    val LineDim = Color(0x1CF1F6F9)

    // Back-compat aliases
    val Ground = Bg
    val Abyss = BgDeep
    val SurfaceElevated = Surface2
    val Hairline = Color(0x2E80DBED)
    val Cyan = Volt

    fun accentFor(theme: EyeTheme): Color = when (theme) {
        EyeTheme.ICE_BLUE -> Volt
        EyeTheme.DEEP_FOCUS -> Amber
        EyeTheme.SHARINGAN -> Crimson
    }

    fun coreFor(theme: EyeTheme): Color = when (theme) {
        EyeTheme.ICE_BLUE -> CyanCore
        EyeTheme.DEEP_FOCUS -> GoldCore
        EyeTheme.SHARINGAN -> CrimsonCore
    }

    fun paleFor(theme: EyeTheme): Color = when (theme) {
        EyeTheme.ICE_BLUE -> Ice
        EyeTheme.DEEP_FOCUS -> GoldPale
        EyeTheme.SHARINGAN -> CrimsonPale
    }

    fun glassTintFor(theme: EyeTheme): Color = when (theme) {
        EyeTheme.ICE_BLUE -> Color(0xFF04172C)
        EyeTheme.DEEP_FOCUS -> Color(0xFF211304)
        EyeTheme.SHARINGAN -> Color(0xFF240408)
    }

    fun borderFor(theme: EyeTheme): Color = when (theme) {
        EyeTheme.ICE_BLUE -> Color(0x4280DBED)
        EyeTheme.DEEP_FOCUS -> Color(0x4AF5B85C)
        EyeTheme.SHARINGAN -> Color(0x4DFF3B3F)
    }
}

val AnekFont = FontFamily(Font(R.font.anek))
val OxaniumFont = FontFamily(Font(R.font.oxanium))

private val NexusTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = AnekFont,
        fontWeight = FontWeight.Light,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        color = NexusColors.Ice
    ),
    titleLarge = TextStyle(
        fontFamily = OxaniumFont,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        letterSpacing = 1.2.sp,
        color = NexusColors.Ice
    ),
    titleMedium = TextStyle(
        fontFamily = AnekFont,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        color = NexusColors.Ice
    ),
    bodyLarge = TextStyle(
        fontFamily = AnekFont,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        color = NexusColors.Ice
    ),
    bodyMedium = TextStyle(
        fontFamily = AnekFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = NexusColors.InkDim
    ),
    labelMedium = TextStyle(
        fontFamily = OxaniumFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 1.1.sp,
        color = NexusColors.InkDim
    )
)

@Composable
fun NexusTheme(
    eyeTheme: EyeTheme = EyeTheme.ICE_BLUE,
    content: @Composable () -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = NexusColors.BgDeep,
        secondary = NexusColors.coreFor(eyeTheme),
        background = NexusColors.Bg,
        onBackground = NexusColors.Ice,
        surface = NexusColors.Surface,
        onSurface = NexusColors.Ice,
        surfaceVariant = NexusColors.Surface2,
        onSurfaceVariant = NexusColors.InkDim,
        outline = NexusColors.borderFor(eyeTheme),
        error = NexusColors.Crimson
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = NexusTypography,
        content = content
    )
}
