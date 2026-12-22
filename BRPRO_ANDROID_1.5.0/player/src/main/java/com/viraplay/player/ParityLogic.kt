package com.viraplay.player

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Regras de paridade com o Samsung final (R9 refinado), isoladas em
 * funcoes puras para poderem ser testadas sem aparelho/emulador.
 * Nada aqui conhece rede, painel ou credenciais.
 */

/** Formato do Ao Vivo em Configuracoes > Reproducao. */
enum class LiveFormat(val storageValue: String, val extension: String?) {
    AUTO("auto", null),
    TS("ts", "ts"),
    MPEG("mpeg", "mpeg"),
    M3U8("m3u8", "m3u8");

    companion object {
        fun fromStorage(value: String?): LiveFormat =
            entries.firstOrNull { it.storageValue == value?.trim()?.lowercase(Locale.ROOT) } ?: AUTO
    }
}

/**
 * Extensao que manda no Ao Vivo: a escolhida pelo cliente, ou a que veio
 * na lista quando esta em Automatico (comportamento ja aprovado).
 */
fun liveExtension(format: LiveFormat, itemExtension: String?): String =
    format.extension
        ?: itemExtension?.filter { it.isLetterOrDigit() }?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() }
        ?: "ts"

/** Idiomas da interface: pt/en/es. Fora disso, ingles (loja dos EUA). */
fun resolveAppLanguage(saved: String?, deviceLanguages: List<String>): String {
    val stored = saved?.trim()?.lowercase(Locale.ROOT)?.take(2)
    if (stored in listOf("pt", "en", "es")) return stored!!
    for (candidate in deviceLanguages) {
        val code = candidate.trim().lowercase(Locale.ROOT).replace('_', '-').take(2)
        if (code in listOf("pt", "en", "es")) return code
    }
    return "en"
}

data class ExpiryInfo(
    /** Data completa do vencimento, exibida junto do aviso. */
    val fixedText: String,
    /** Aviso quando faltam 3 dias ou menos, no dia ou ja vencido. */
    val warningText: String?,
    val warn: Boolean,
    val daysRemaining: Long?,
    /** Ja vencido: aviso em vermelho (amarelo nos demais casos). */
    val expired: Boolean = false
)

/**
 * Nova regra do Bruno (18/12/2026): o vencimento NAO fica fixo na home.
 * So aparece faltando 3 dias ou menos, no dia e vencido (vermelho);
 * faltando mais de 3 dias ou sem data informada, retorna null e nada
 * aparece (sem caixa vazia). Vale TV/celular, demo e login real.
 */
fun expiryInfo(
    expiresAtEpochSeconds: Long?,
    nowMs: Long,
    language: String,
    timeZone: TimeZone = TimeZone.getDefault()
): ExpiryInfo? {
    fun tr(pt: String, en: String, es: String): String = when (language) {
        "en" -> en
        "es" -> es
        else -> pt
    }
    val epoch = expiresAtEpochSeconds?.takeIf { it > 1_000_000_000L }
        ?: return null
    val expiryMs = epoch * 1000L
    val dateText = SimpleDateFormat("dd/MM/yyyy", Locale.ROOT)
        .apply { this.timeZone = timeZone }
        .format(Date(expiryMs))
    val days = calendarDaysBetween(nowMs, expiryMs, timeZone)
    val fixed = tr(
        "Sua lista vence em $dateText",
        "Your list expires on $dateText",
        "Tu lista vence el $dateText"
    )
    val warning = when {
        days < 0L -> tr("⚠ Sua lista venceu", "⚠ Your list has expired", "⚠ Tu lista venció")
        days == 0L -> tr("⚠ Sua lista vence hoje", "⚠ Your list expires today", "⚠ Tu lista vence hoy")
        days == 1L -> tr("⚠ Sua lista vence em 1 dia", "⚠ Your list expires in 1 day", "⚠ Tu lista vence en 1 día")
        days in 2L..3L -> tr(
            "⚠ Sua lista vence em $days dias",
            "⚠ Your list expires in $days days",
            "⚠ Tu lista vence en $days días"
        )
        else -> null
    }
    if (days > 3L) return null
    return ExpiryInfo(fixed, warning, warning != null, days, expired = days < 0L)
}

/** Data dd/MM/yyyy do vencimento confirmado, ou null sem data. */
fun expiryDateText(
    expiresAtEpochSeconds: Long?,
    timeZone: TimeZone = TimeZone.getDefault()
): String? {
    val epoch = expiresAtEpochSeconds?.takeIf { it > 1_000_000_000L } ?: return null
    return SimpleDateFormat("dd/MM/yyyy", Locale.ROOT)
        .apply { this.timeZone = timeZone }
        .format(Date(epoch * 1000L))
}

fun calendarDaysBetween(fromMs: Long, toMs: Long, timeZone: TimeZone): Long {
    fun startOfDay(ms: Long): Long = Calendar.getInstance(timeZone).apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return Math.round((startOfDay(toMs) - startOfDay(fromMs)) / 86_400_000.0)
}

/**
 * Aceita o vencimento como o painel/servidor entrega: epoch em segundos,
 * epoch em milissegundos, "yyyy-MM-dd HH:mm:ss" ou "dd/MM/yyyy".
 */
fun parseExpiryEpochSeconds(raw: String?): Long? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: return null
    value.toLongOrNull()?.let { number ->
        return when {
            number > 100_000_000_000L -> number / 1000L
            number > 1_000_000_000L -> number
            else -> null
        }
    }
    val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd", "dd/MM/yyyy HH:mm", "dd/MM/yyyy")
    for (pattern in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }
                .parse(value.take(pattern.length.coerceAtMost(value.length)))
        }.getOrNull()
        if (parsed != null) return parsed.time / 1000L
    }
    return null
}

/** Indice do programa "agora" na lista de EPG (passou/agora/proximos). */
fun epgNowIndex(startsEpochSeconds: List<Long?>, endsEpochSeconds: List<Long?>, nowEpochSeconds: Long): Int {
    if (startsEpochSeconds.isEmpty()) return -1
    for (index in startsEpochSeconds.indices) {
        val start = startsEpochSeconds[index] ?: continue
        val end = endsEpochSeconds.getOrNull(index)
        if (nowEpochSeconds >= start && (end == null || nowEpochSeconds < end)) return index
    }
    // Sem programa cobrindo o agora: o proximo que ainda vai comecar,
    // ou o ultimo da lista se todos ja passaram.
    val next = startsEpochSeconds.indexOfFirst { it != null && it > nowEpochSeconds }
    return if (next >= 0) next else startsEpochSeconds.lastIndex
}

/** Cartao de proximo episodio: aparece faltando ~60s, sem repetir no fim. */
fun shouldShowNextEpisodeCard(positionMs: Long, durationMs: Long, hasNext: Boolean, dismissed: Boolean): Boolean {
    if (!hasNext || dismissed || durationMs <= 0L) return false
    val remaining = durationMs - positionMs
    return remaining in 1L..60_000L
}

/**
 * Contador real do filme: usa a posicao do player; se o aparelho devolver
 * posicao zerada/parada tocando (visto no emulador Samsung), avanca por
 * relogio e volta a seguir o player assim que ele responder de novo.
 */
class PlaybackClock {
    private var lastRealMs: Long = -1L
    private var lastDisplayMs: Long = 0L
    private var lastTickMs: Long = 0L
    private var stagnantTicks: Int = 0

    fun reset() {
        lastRealMs = -1L
        lastDisplayMs = 0L
        lastTickMs = 0L
        stagnantTicks = 0
    }

    fun displayPosition(realPositionMs: Long, isPlaying: Boolean, nowMs: Long): Long {
        val real = realPositionMs.coerceAtLeast(0L)
        if (lastRealMs < 0L) {
            lastRealMs = real
            lastDisplayMs = real
            lastTickMs = nowMs
            return real
        }
        val elapsed = (nowMs - lastTickMs).coerceIn(0L, 5_000L)
        lastTickMs = nowMs
        val realMoved = real != lastRealMs
        // Salto grande = seek/troca de conteudo: o player manda.
        val jumped = kotlin.math.abs(real - lastDisplayMs) > 3_000L
        lastRealMs = real
        lastDisplayMs = when {
            jumped -> real
            realMoved -> maxOf(real, lastDisplayMs)
            !isPlaying -> lastDisplayMs
            else -> {
                stagnantTicks++
                // Duas leituras paradas tocando: relogio assume sem andar
                // sozinho quando pausado (isPlaying falso cai acima).
                if (stagnantTicks >= 2) lastDisplayMs + elapsed else lastDisplayMs
            }
        }
        if (realMoved || jumped) stagnantTicks = 0
        return lastDisplayMs
    }
}

/** Segurar seta/REW/FF: cada repeticao anda 10s; soltar confirma. */
fun scrubTargetMs(startPositionMs: Long, direction: Int, repeatSteps: Int, durationMs: Long): Long {
    val target = startPositionMs + direction.coerceIn(-1, 1) * 10_000L * repeatSteps.coerceAtLeast(1)
    val upper = if (durationMs > 0L) durationMs else Long.MAX_VALUE
    return target.coerceIn(0L, upper)
}

/** Login demo nunca fica salvo nem volta preenchido. */
fun isDemoCredential(username: String, password: String): Boolean =
    username.trim() == "0000" && password == "00000"

/** Manutencao do painel: maintenance=true/1/"1" em health/login/catalogo. */
fun isMaintenanceFlag(value: Any?): Boolean = when (value) {
    is Boolean -> value
    is Number -> value.toInt() == 1
    is String -> value.trim() == "1" || value.trim().equals("true", true)
    else -> false
}
