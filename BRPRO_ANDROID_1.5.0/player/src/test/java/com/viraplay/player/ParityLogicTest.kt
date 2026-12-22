package com.viraplay.player

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Paridade Samsung final: regras puras, sem aparelho nem rede. */
class ParityLogicTest {

    @Test fun formatoAutomaticoMantemExtensaoDaLista() {
        assertEquals("ts", liveExtension(LiveFormat.AUTO, "ts"))
        assertEquals("m3u8", liveExtension(LiveFormat.AUTO, "m3u8"))
        assertEquals("ts", liveExtension(LiveFormat.AUTO, null))
        assertEquals("ts", liveExtension(LiveFormat.AUTO, ""))
    }

    @Test fun formatoEscolhidoMandaNoAoVivo() {
        assertEquals("ts", liveExtension(LiveFormat.TS, "m3u8"))
        assertEquals("mpeg", liveExtension(LiveFormat.MPEG, "ts"))
        assertEquals("m3u8", liveExtension(LiveFormat.M3U8, "ts"))
        assertEquals(LiveFormat.AUTO, LiveFormat.fromStorage("lixo"))
        assertEquals(LiveFormat.M3U8, LiveFormat.fromStorage("m3u8"))
    }

    @Test fun idiomaSalvoMandaDepoisAparelhoDepoisIngles() {
        assertEquals("es", resolveAppLanguage("es", listOf("pt-BR")))
        assertEquals("pt", resolveAppLanguage(null, listOf("pt-BR", "en")))
        assertEquals("es", resolveAppLanguage(null, listOf("es-ES")))
        assertEquals("en", resolveAppLanguage(null, listOf("fr-FR", "de")))
        assertEquals("en", resolveAppLanguage(null, emptyList()))
    }

    @Test fun vencimentoSoApareceFaltandoTresDiasOuMenos() {
        val zone = TimeZone.getTimeZone("America/Sao_Paulo")
        // 2026-12-20 12:00 em Sao Paulo = 15:00 UTC
        val expiry = java.time.Instant.parse("2026-12-20T15:00:00Z").epochSecond
        val tenDaysBefore = java.time.Instant.parse("2026-12-10T15:00:00Z").toEpochMilli()
        // Faltando mais de 3 dias: nada aparece na home.
        assertNull(expiryInfo(expiry, tenDaysBefore, "pt", zone))
        val fourDaysBefore = java.time.Instant.parse("2026-12-16T15:00:00Z").toEpochMilli()
        assertNull(expiryInfo(expiry, fourDaysBefore, "pt", zone))

        val threeDaysBefore = java.time.Instant.parse("2026-12-17T15:00:00Z").toEpochMilli()
        val warn = expiryInfo(expiry, threeDaysBefore, "pt", zone)!!
        assertTrue(warn.warn)
        assertFalse(warn.expired)
        assertEquals("⚠ Sua lista vence em 3 dias", warn.warningText)
        assertEquals("Sua lista vence em 20/12/2026", warn.fixedText)

        val sameDay = java.time.Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()
        assertEquals("⚠ Sua lista vence hoje", expiryInfo(expiry, sameDay, "pt", zone)!!.warningText)

        val after = java.time.Instant.parse("2026-12-21T15:00:00Z").toEpochMilli()
        val expired = expiryInfo(expiry, after, "pt", zone)!!
        assertTrue(expired.warn)
        assertTrue(expired.expired)
    }

    @Test fun renovacaoSomeAvisoEVenceHojeContinua() {
        val zone = TimeZone.getTimeZone("America/Sao_Paulo")
        val now = java.time.Instant.parse("2026-12-21T15:00:00Z").toEpochMilli()
        // Teste de 4h vencendo hoje: aviso aparece.
        val trial = java.time.Instant.parse("2026-12-21T18:00:00Z").epochSecond
        assertEquals("⚠ Sua lista vence hoje", expiryInfo(trial, now, "pt", zone)!!.warningText)
        // Renovado para 30 dias: revalidacao troca o vencimento e o
        // aviso some na hora, sem fechar o app.
        val renewed = java.time.Instant.parse("2027-01-20T15:00:00Z").epochSecond
        assertNull(expiryInfo(renewed, now, "pt", zone))
        assertEquals("20/01/2027", expiryDateText(renewed, zone))
        // Painel sem vencimento informado: limpa, nao mantem o antigo.
        assertNull(expiryInfo(null, now, "pt", zone))
        assertNull(expiryDateText(null, zone))
    }

    @Test fun vencimentoSemDataNaoMostraCaixa() {
        assertNull(expiryInfo(null, 0L, "pt"))
    }

    @Test fun vencimentoAceitaFormatosDoServidor() {
        assertEquals(1_800_000_000L, parseExpiryEpochSeconds("1800000000"))
        assertEquals(1_800_000_000L, parseExpiryEpochSeconds("1800000000000"))
        assertNull(parseExpiryEpochSeconds("0"))
        assertNull(parseExpiryEpochSeconds("null"))
        assertNull(parseExpiryEpochSeconds(null))
        assertTrue(parseExpiryEpochSeconds("20/12/2026") != null)
        assertTrue(parseExpiryEpochSeconds("2026-12-20 12:00:00") != null)
    }

    @Test fun epgAgoraEmDestaque() {
        val starts = listOf(100L, 200L, 300L)
        val ends = listOf(200L, 300L, 400L)
        assertEquals(0, epgNowIndex(starts, ends, 150L))
        assertEquals(1, epgNowIndex(starts, ends, 200L))
        assertEquals(2, epgNowIndex(starts, ends, 999L))
        assertEquals(0, epgNowIndex(starts, ends, 50L))
        assertEquals(-1, epgNowIndex(emptyList(), emptyList(), 50L))
    }

    @Test fun proximoEpisodioSoPertoDoFim() {
        assertTrue(shouldShowNextEpisodeCard(540_000L, 600_000L, true, false))
        assertFalse(shouldShowNextEpisodeCard(500_000L, 600_000L, true, false))
        assertFalse(shouldShowNextEpisodeCard(540_000L, 600_000L, false, false))
        assertFalse(shouldShowNextEpisodeCard(540_000L, 600_000L, true, true))
        assertFalse(shouldShowNextEpisodeCard(600_000L, 600_000L, true, false))
    }

    @Test fun contadorSeguePlayerENaoAndaSozinhoPausado() {
        val clock = PlaybackClock()
        assertEquals(10_000L, clock.displayPosition(10_000L, true, 0L))
        assertEquals(10_500L, clock.displayPosition(10_500L, true, 500L))
        // Pausado com posicao parada: nao avanca.
        assertEquals(10_500L, clock.displayPosition(10_500L, false, 1_500L))
        assertEquals(10_500L, clock.displayPosition(10_500L, false, 2_500L))
    }

    @Test fun contadorAssumePorRelogioSeAparelhoTravarTempo() {
        val clock = PlaybackClock()
        clock.displayPosition(0L, true, 0L)
        clock.displayPosition(0L, true, 500L)
        val shown = clock.displayPosition(0L, true, 1_500L)
        assertTrue(shown >= 1_000L)
        // Player volta a responder: contador segue ele de novo.
        assertEquals(30_000L, clock.displayPosition(30_000L, true, 2_000L))
    }

    @Test fun seekSegurandoAndaDezSegundosPorRepeticao() {
        assertEquals(70_000L, scrubTargetMs(60_000L, 1, 1, 600_000L))
        assertEquals(90_000L, scrubTargetMs(60_000L, 1, 3, 600_000L))
        assertEquals(30_000L, scrubTargetMs(60_000L, -1, 3, 600_000L))
        assertEquals(0L, scrubTargetMs(10_000L, -1, 5, 600_000L))
        assertEquals(600_000L, scrubTargetMs(590_000L, 1, 5, 600_000L))
    }

    @Test fun demoEManutencao() {
        assertTrue(isDemoCredential("0000", "00000"))
        assertFalse(isDemoCredential("cliente", "senha"))
        assertTrue(isMaintenanceFlag(true))
        assertTrue(isMaintenanceFlag(1))
        assertTrue(isMaintenanceFlag("1"))
        assertFalse(isMaintenanceFlag(false))
        assertFalse(isMaintenanceFlag(null))
    }
}
