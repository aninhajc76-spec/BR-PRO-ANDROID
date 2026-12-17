package com.viraplay.player

import java.text.Normalizer
import java.util.Locale

/** Works on the metadata of an AUDIO track, not the movie title or its subtitle language. */
internal fun portugueseTrackScore(language: String?, label: String?): Int {
    val lang = language.orEmpty().trim().lowercase(Locale.ROOT).replace('_', '-')
    if (lang == "pt-br" || lang == "pob" || lang == "ptb") return 100
    if (lang == "pt" || lang == "por" || lang == "pt-pt" || lang.startsWith("pt-")) return 95
    val source = Normalizer.normalize(label.orEmpty(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
    val text = " " + source.replace(Regex("[^a-z0-9]+"), " ").trim() + " "
    if (listOf(" portugues ", " portuguese ", " brasileiro ", " brazilian ", " brasil ", " brazil ", " dublado ", " dublagem ", " ptbr ", " pob ").any { text.contains(it) }) return 80
    if (text.contains(" pt br ") || text.contains(" audio pt ") || text.contains(" por ")) return 70
    return 0
}

internal fun readableAudioLanguage(language: String?, label: String?): String {
    val original = label?.trim().orEmpty()
    val code = language?.trim().orEmpty()
    return when {
        portugueseTrackScore(language, label) > 0 -> if (original.isBlank()) "Português" else "Português • $original"
        original.isNotBlank() -> original
        code.equals("en", true) || code.startsWith("en-", true) || code.equals("eng", true) -> "Inglês"
        code.isNotBlank() -> code.uppercase(Locale.ROOT)
        else -> "Idioma não identificado"
    }
}
