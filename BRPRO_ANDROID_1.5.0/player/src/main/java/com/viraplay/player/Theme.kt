package com.viraplay.player

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

val VpBg = Color(0xFF02060E)
val VpPanel = Color(0xFF091221)
val VpPanelAlt = Color(0xFF101C30)
val VpCyan = Color(0xFFFF3045)
val VpPurple = Color(0xFF155BE5)
val VpGreen = Color(0xFF30C99B)
val VpDanger = Color(0xFFFF5263)
val VpMuted = Color(0xFFA9B7CC)
val VpBorder = Color(0xFF36547B)
val VpSoft = Color(0xFF0A1A31)
val VpGold = Color(0xFFFFD166)

val VPlayoColors = darkColorScheme(
    primary = VpCyan,
    secondary = VpPurple,
    background = VpBg,
    surface = VpPanel,
    surfaceVariant = VpPanelAlt,
    error = VpDanger
)
