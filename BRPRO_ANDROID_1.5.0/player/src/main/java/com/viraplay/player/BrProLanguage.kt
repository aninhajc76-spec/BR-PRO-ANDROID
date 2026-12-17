package com.viraplay.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * Idioma dos textos do aplicativo (BR/EN no login e na home, PT/EN/ES em
 * Configuracoes), igual ao Samsung final. Titulos vindos do servidor nunca
 * sao traduzidos. Sem idioma salvo, segue o aparelho; fora de PT/ES abre
 * em ingles.
 */
object AppLanguage {
    var code by mutableStateOf("pt")
        private set

    fun init(saved: String?) {
        val device = buildList {
            runCatching {
                val locales = android.content.res.Resources.getSystem().configuration.locales
                for (index in 0 until locales.size()) add(locales[index].toLanguageTag())
            }
            add(Locale.getDefault().toLanguageTag())
        }
        code = resolveAppLanguage(saved, device)
    }

    fun set(value: String, prefs: PlaybackPreferences) {
        code = resolveAppLanguage(value, emptyList())
        prefs.appLanguage = code
    }
}

/** Texto da interface no idioma atual. Le o estado: troca e a tela refaz. */
fun tr(pt: String, en: String, es: String = en): String = when (AppLanguage.code) {
    "en" -> en
    "es" -> es
    else -> pt
}

@Composable
fun LanguageToggle(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { PlaybackPreferences(context) }
    Surface(
        color = Color.Black.copy(alpha = .35f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, VpBorder.copy(alpha = .7f)),
        modifier = modifier
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
            listOf("pt" to "BR", "en" to "EN").forEach { (code, label) ->
                val selected = AppLanguage.code == code
                TextButton(onClick = { AppLanguage.set(code, prefs) }) {
                    Text(
                        label,
                        color = if (selected) VpCyan else VpMuted,
                        fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
