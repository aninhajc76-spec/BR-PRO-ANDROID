package com.viraplay.player

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

// Paleta do Samsung final aprovado (css/app.css do BRPRO_SAMSUNG_FINAL.zip):
// fundo #020711, paineis #071321/#101c30, vermelho #ff3045, azul #155be5,
// texto secundario #a9b7cc, bordas #26384f/#36547b, amarelo #ffd166.
val VpBg = Color(0xFF020711)
val VpPanel = Color(0xFF091221)
val VpPanelAlt = Color(0xFF101C30)
val VpCyan = Color(0xFFFF3045)   // vermelho da marca (nome antigo mantido)
val VpPurple = Color(0xFF155BE5) // azul da marca (nome antigo mantido)
val VpGreen = Color(0xFF30C99B)
val VpDanger = Color(0xFFFF5263)
val VpMuted = Color(0xFFA9B7CC)
val VpBorder = Color(0xFF36547B)
val VpBorderSoft = Color(0xFF26384F)
val VpSoft = Color(0xFF071320)
val VpGold = Color(0xFFFFD166)

// Todos os papeis especificados: sem isso o Material3 preenche os papeis
// que faltam (surfaceContainer*, onSurface...) com o padrao dele e o
// dialogo de configuracoes aparecia claro/lavado na TV (teste 18/12/2026).
val VPlayoColors = darkColorScheme(
    primary = VpCyan,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF7A0015),
    onPrimaryContainer = Color(0xFFFFD9DE),
    secondary = Color(0xFF5B8DEF),
    onSecondary = Color(0xFF020711),
    secondaryContainer = Color(0xFF0B2F73),
    onSecondaryContainer = Color(0xFFDCE9F7),
    tertiary = VpGold,
    onTertiary = Color(0xFF020711),
    tertiaryContainer = Color(0xFF4A3800),
    onTertiaryContainer = Color(0xFFFFE9B0),
    background = VpBg,
    onBackground = Color.White,
    surface = Color(0xFF071321),
    onSurface = Color.White,
    surfaceVariant = VpPanelAlt,
    onSurfaceVariant = VpMuted,
    surfaceTint = Color(0xFF071321),
    inverseSurface = Color.White,
    inverseOnSurface = Color(0xFF020711),
    inversePrimary = Color(0xFFB50921),
    error = VpDanger,
    onError = Color.White,
    errorContainer = Color(0xFF5C0A14),
    onErrorContainer = Color(0xFFFFD9DE),
    outline = VpBorder,
    outlineVariant = VpBorderSoft,
    scrim = Color.Black,
    surfaceBright = Color(0xFF16263C),
    surfaceDim = VpBg,
    surfaceContainerLowest = Color(0xFF02060E),
    surfaceContainerLow = Color(0xFF050B14),
    surfaceContainer = VpPanel,
    surfaceContainerHigh = Color(0xFF0D1B2E),
    surfaceContainerHighest = Color(0xFF12263F)
)
