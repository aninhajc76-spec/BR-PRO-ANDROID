package com.viraplay.player

import android.content.Context
import com.viraplay.shared.XtreamAccountClient
import com.viraplay.shared.XtreamAccountInfo

class ContentRepository(
    private val context: Context,
    private val db: CatalogDb
) {
    private val xtream = XtreamSync()
    private val m3u = M3uSync()

    fun accountInfo(playlistUrl: String): XtreamAccountInfo? =
        if (playlistUrl == BrProPanel.CATALOG_MARKER) BrProRuntime.session?.let { BrProPanel.info(it) }
        else runCatching { XtreamAccountClient.fetchFromPlaylist(playlistUrl) }.getOrNull()

    fun syncCatalog(
        playlistUrl: String,
        onProgress: (String) -> Unit = {}
    ): SyncResult {
        if (playlistUrl == BrProPanel.CATALOG_MARKER) {
            val session = BrProRuntime.session ?: error("Entre com usuário e senha BR PRO.")
            return BrProPanel.sync(session, db, onProgress)
        }
        val credentials = SourceResolver.xtreamFromPlaylist(playlistUrl)
        if (credentials != null) {
            val xtreamResult = runCatching {
                xtream.sync(playlistUrl, db) { section, count ->
                    onProgress("$section: $count")
                }
            }
            if (xtreamResult.isSuccess) return xtreamResult.getOrThrow()
        }

        return m3u.sync(playlistUrl, db) { count ->
            onProgress("Organizando $count itens")
        }
    }

    fun episodes(parent: CatalogItem, force: Boolean = false): List<CatalogItem> {
        val sourceUrl = db.getMeta("playlist_url").orEmpty()
        if (sourceUrl == BrProPanel.CATALOG_MARKER) {
            val session = BrProRuntime.session ?: return db.episodes(parent)
            return BrProPanel.episodes(session, parent, db, force)
        }
        return if (!parent.seriesId.isNullOrBlank() && SourceResolver.xtreamFromPlaylist(sourceUrl) != null) {
            xtream.loadEpisodes(sourceUrl, parent, db, force)
        } else {
            db.episodes(parent)
        }
    }

    fun epg(item: CatalogItem): List<EpgProgram> {
        val sourceUrl = db.getMeta("playlist_url").orEmpty()
        if (sourceUrl.startsWith("brpro-demo://")) {
            // Programacao de demonstracao (passou/agora/proximos), sem servidor.
            val now = System.currentTimeMillis() / 1000L
            val hour = 3600L
            fun program(title: String, startOffsetHours: Long) = EpgProgram(
                title = title,
                description = "",
                start = (now + startOffsetHours * hour).toString(),
                end = (now + (startOffsetHours + 1) * hour).toString()
            )
            return listOf(
                program("Programação de demonstração", -1),
                program("Agora: demonstração BR PRO", 0),
                program("A seguir: demonstração BR PRO", 1),
                program("Depois: demonstração BR PRO", 2)
            )
        }
        if (sourceUrl == BrProPanel.CATALOG_MARKER) {
            val session = BrProRuntime.session ?: return emptyList()
            val id = item.sourceId ?: return emptyList()
            return BrProPanel.shortEpg(session, id)
        }
        if (sourceUrl.isBlank()) return emptyList()

        val candidateIds = buildList {
            item.sourceId?.takeIf { it.isNotBlank() }?.let(::add)
            db.liveVariants(item)
                .mapNotNull { it.sourceId?.takeIf(String::isNotBlank) }
                .forEach { if (it !in this) add(it) }
        }

        for (streamId in candidateIds) {
            val programs = xtream.shortEpg(sourceUrl, streamId)
            if (programs.isNotEmpty()) return programs
        }

        return emptyList()
    }
}
