package com.viraplay.player

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.viraplay.shared.ContentType
import com.viraplay.shared.Http
import com.viraplay.shared.XtreamAccountInfo
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * BR PRO speaks only to the owner's existing HTTPS cPanel endpoints.
 * No Vplayo Worker, Supabase, device registration, reseller or credits API.
 * Interface aligned with the shipped Samsung/LG 1.3.0 config + JS contract.
 */
/** Painel em manutencao: a tela bonita assume e libera sozinha ao voltar. */
class BrProMaintenanceException(message: String) : IllegalStateException(message)

object BrProPanel {
    const val BASE = "https://brpro.pkdigital.shop"

    private fun maintenanceMessage(json: JSONObject?): String =
        json?.optString("maintenance_message").orEmpty().trim()
            .ifBlank { json?.optString("message").orEmpty().trim() }
            .ifBlank { "Estamos melhorando o sistema. Tente novamente em instantes." }
            .take(200)

    private fun throwIfMaintenance(status: Int, json: JSONObject?) {
        if (json != null && isMaintenanceFlag(json.opt("maintenance"))) {
            throw BrProMaintenanceException(maintenanceMessage(json))
        }
        if (status == 503 && json?.optString("message").orEmpty().contains("manuten", ignoreCase = true)) {
            throw BrProMaintenanceException(maintenanceMessage(json))
        }
    }

    /** Health do painel: true = em manutencao (com a mensagem do painel). */
    fun maintenanceState(): Pair<Boolean, String> {
        val response = Http.getJsonResponse("$BASE/api/health.php", maxChars = 16_000)
        val json = runCatching { JSONObject(response.body) }.getOrNull()
        val on = json != null && isMaintenanceFlag(json.opt("maintenance"))
        return on to if (on) maintenanceMessage(json) else ""
    }
    const val CATALOG_MARKER = "brpro-panel://catalog"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    data class Session(val token: String, val server: Int, val username: String, val user: JSONObject)

    fun signIn(username: String, password: String): Session {
        require(username.isNotBlank() && password.isNotBlank()) { "Informe usuário e senha." }
        val response = Http.postJsonResponse(
            "$BASE/api/login.php",
            JSONObject().put("username", username).put("password", password)
                .put("platform", "android").put("app_version", BuildConfig.VERSION_NAME)
        )
        val json = runCatching { JSONObject(response.body) }.getOrNull()
        throwIfMaintenance(response.status, json)
        val serverMessage = json?.optString("message").orEmpty().trim()
        if (response.status !in 200..299) {
            val detail = when {
                response.status == 401 && serverMessage.contains("Servidor retornou resposta inválida", ignoreCase = true) ->
                    "Não foi possível validar a conta no servidor de conteúdo (HTTP 401). Verifique os dados de acesso ou tente novamente mais tarde."
                response.status == 401 ->
                    "Acesso recusado pelo painel (HTTP 401). Confira a conta e se ela funciona na TV LG/Samsung."
                response.status == 403 -> "Acesso bloqueado pelo painel (HTTP 403). Consulte o administrador."
                response.status in 500..599 -> "O painel apresentou falha temporária (HTTP ${response.status})."
                else -> "Não foi possível autenticar no painel (HTTP ${response.status})."
            }
            throw IllegalStateException(detail)
        }
        check(json != null) { "Painel retornou uma resposta inválida. Consulte o administrador." }
        check(json.optBoolean("ok", false)) {
            serverMessage.ifBlank { "O painel não autorizou o acesso." }.take(140)
        }
        val token = json.optString("token")
        check(token.isNotBlank()) { "O painel não retornou token de acesso." }
        return Session(token, json.optInt("active_server", 1).coerceAtLeast(1), username, json.optJSONObject("user") ?: JSONObject())
    }

    private fun catalogJson(session: Session, action: String, extra: Map<String, String> = emptyMap()): JSONObject {
        val query = (mapOf("action" to action) + extra).entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        val response = Http.getJsonResponse(
            "$BASE/api/catalog.php?$query",
            headers = mapOf("Authorization" to "Bearer ${session.token}", "X-BRPRO-Server" to session.server.toString()),
            maxChars = 48_000_000
        )
        val json = runCatching { JSONObject(response.body) }.getOrNull()
        throwIfMaintenance(response.status, json)
        check(json != null) { "Painel retornou uma resposta inválida." }
        check(json.optBoolean("ok", false)) { json.optString("message", "Falha ao consultar catálogo") }
        return json
    }

    private fun catalog(session: Session, action: String, extra: Map<String, String> = emptyMap()): Any =
        catalogJson(session, action, extra).opt("data") ?: JSONArray()

    /**
     * Lista completa paginando no painel (page/per_page): paginas menores
     * abrem mais rapido, gastam menos memoria e mostram progresso. Painel
     * antigo sem paginacao devolve tudo de uma vez sem "pagination" e o
     * app aceita como pagina unica. Episodios nunca passam por aqui.
     */
    private fun catalogPaged(
        session: Session,
        action: String,
        onPage: (JSONArray, Int, Int) -> Unit
    ) {
        var page = 1
        while (true) {
            val json = catalogJson(session, action, mapOf("page" to page.toString(), "per_page" to "1000"))
            val rows = arr(json.opt("data") ?: JSONArray())
            val pagination = json.optJSONObject("pagination")
            val total = pagination?.optInt("total", rows.length()) ?: rows.length()
            onPage(rows, page, total)
            val hasNext = pagination?.optBoolean("has_next", false) == true
            if (!hasNext || rows.length() == 0) break
            page++
            check(page <= 500) { "Catálogo maior que o esperado." }
        }
    }

    fun info(s: Session): XtreamAccountInfo {
        val u = s.user
        val expiryRaw = listOf("exp_date", "expires_at", "expiration_date", "expire_date", "expiry_date", "valid_until", "vencimento")
            .firstNotNullOfOrNull { key -> u.optString(key).takeIf { it.isNotBlank() && !it.equals("null", true) } }
        return XtreamAccountInfo(
            status = u.optString("status", "Active"),
            expiresAtEpochSeconds = parseExpiryEpochSeconds(expiryRaw),
            activeConnections = u.optString("active_cons").toIntOrNull(),
            maxConnections = u.optString("max_connections").toIntOrNull()
        )
    }

    private fun arr(data: Any): JSONArray = when (data) {
        is JSONArray -> data
        is JSONObject -> data.optJSONArray("streams") ?: data.optJSONArray("items") ?: JSONArray()
        else -> JSONArray()
    }

    private fun nonNull(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
    private fun categoryMap(session: Session, type: ContentType, action: String, gen: String, db: CatalogDb): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val a = arr(catalog(session, action))
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("category_id", "0"); val name = o.optString("category_name", "Outros")
            result[id] = name
            db.putCategory(gen, type, id, name, i)
        }
        return result
    }

    fun sync(session: Session, db: CatalogDb, onProgress: (String) -> Unit = {}): SyncResult {
        val gen = db.newGeneration()
        try {
            var total = 0
            val specs = listOf(
                Triple(ContentType.LIVE, "get_live_categories", "get_live_streams"),
                Triple(ContentType.MOVIE, "get_vod_categories", "get_vod_streams"),
                Triple(ContentType.SERIES, "get_series_categories", "get_series")
            )
            for ((type, categoriesAction, streamsAction) in specs) {
                onProgress("Carregando ${type.name.lowercase()}...")
                val categories = categoryMap(session, type, categoriesAction, gen, db)
                var loadedForType = 0
                catalogPaged(session, streamsAction) { a, _, typeTotal ->
                val pageBase = loadedForType
                db.inTransaction {
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val sid = o.optString(if (type == ContentType.SERIES) "series_id" else "stream_id")
                    if (sid.isBlank() || sid == "0") continue
                    val ext = nonNull(o.optString("container_extension")) ?: if (type == ContentType.LIVE) "ts" else "mp4"
                    val category = o.optString("category_id", "0")
                    val categoryName = categories[category] ?: "Outros"
                    if (category !in categories) db.putCategory(gen, type, category, categoryName, 9999)
                    val title = o.optString("name", "Sem título")
                    val image = nonNull(o.optString(if (type == ContentType.SERIES) "cover" else "stream_icon"))
                    val direct = nonNull(o.optString("direct_source"))
                    val preview = if (type == ContentType.LIVE && direct?.startsWith("http") == true) direct else null
                    db.putItem(gen, CatalogSeed(
                        itemKey = "BR:${type.name}:$sid",
                        sourceId = sid,
                        name = title,
                        url = if (type == ContentType.SERIES) null else (preview ?: streamUrl(session, type, sid, ext)),
                        image = image,
                        backdrop = nonNull(o.optString("backdrop_path")),
                        categoryId = category,
                        categoryName = categoryName,
                        type = type,
                        seriesId = if (type == ContentType.SERIES) sid else null,
                        seriesKey = if (type == ContentType.SERIES) title else null,
                        plot = nonNull(o.optString("plot")),
                        rating = nonNull(o.optString("rating")),
                        containerExtension = ext,
                        sortIndex = o.optInt("num", pageBase + i)
                    ))
                    total++
                    loadedForType++
                }
                }
                if (typeTotal > 0) onProgress("${type.name}: $loadedForType de $typeTotal")
                }
            }
            check(total > 0) { "O servidor não retornou conteúdo." }
            db.completeGeneration(gen, CATALOG_MARKER, "BRPRO", "BR PRO")
            return SyncResult(total, "BRPRO", "BR PRO")
        } catch (e: Exception) {
            db.cancelGeneration(gen)
            throw e
        }
    }

    fun streamUrl(session: Session, type: ContentType, id: String, extension: String): String {
        val kind = when(type) { ContentType.LIVE -> "live"; ContentType.MOVIE -> "movie"; else -> "series" }
        val ext = extension.filter { it.isLetterOrDigit() }.ifBlank { if (type == ContentType.LIVE) "ts" else "mp4" }
        return "$BASE/api/stream.php?token=${enc(session.token)}&type=$kind&id=${enc(id)}&ext=${enc(ext)}&server=${session.server}"
    }

    /**
     * Resolve for TV live, where the panel may supply a direct redirect URL.
     * O formato de Configuracoes > Reproducao manda na extensao do Ao Vivo
     * (previa e tela cheia); Automatico mantem a extensao que veio na lista.
     */
    fun playbackUrl(session: Session, item: CatalogItem, liveFormat: LiveFormat = LiveFormat.AUTO): String {
        val id = item.sourceId ?: return item.url.orEmpty()
        val ext = if (item.type == ContentType.LIVE) liveExtension(liveFormat, item.containerExtension)
            else item.containerExtension ?: "mp4"
        val url = streamUrl(session, item.type, id, ext)
        if (item.type != ContentType.LIVE) return url
        return runCatching {
            val obj = JSONObject(Http.getText("$url&resolve=1", maxChars = 100_000))
            obj.optString("url").takeIf { obj.optBoolean("ok", false) && (it.startsWith("http://") || it.startsWith("https://")) }
        }.getOrNull() ?: url
    }

    /** EPG is optional: requires the current BR PRO panel to expose get_short_epg. */
    fun shortEpg(session: Session, streamId: String): List<EpgProgram> {
        val data = runCatching {
            catalog(session, "get_short_epg", mapOf("stream_id" to streamId, "limit" to "10"))
        }.getOrNull() ?: return emptyList()
        val rows = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("epg_listings") ?: data.optJSONArray("listings") ?: JSONArray()
            else -> JSONArray()
        }
        return buildList {
            for (index in 0 until minOf(rows.length(), 15)) {
                val row = rows.optJSONObject(index) ?: continue
                val title = decodeEpgField(row.optString("title").ifBlank { row.optString("name") })
                add(EpgProgram(
                    title = title.ifBlank { "Programação" },
                    description = decodeEpgField(row.optString("description")),
                    start = row.optString("start").ifBlank { row.optString("start_timestamp") },
                    end = row.optString("end").ifBlank { row.optString("stop") }.ifBlank { row.optString("end_timestamp") }
                ))
            }
        }
    }

    private fun decodeEpgField(value: String): String {
        if (value.isBlank()) return value
        return runCatching {
            val decoded = String(Base64.decode(value, Base64.DEFAULT), Charsets.UTF_8)
            if (decoded.all { !it.isISOControl() || it == '\n' }) decoded else value
        }.getOrDefault(value)
    }

    fun episodes(session: Session, parent: CatalogItem, db: CatalogDb, force: Boolean = false): List<CatalogItem> {
        val cached = db.episodes(parent)
        if (!force && cached.isNotEmpty() && System.currentTimeMillis() - db.seriesLoadedAt(parent) < 12L * 60L * 60L * 1000L) return cached
        val id = parent.seriesId ?: return cached
        val raw = catalog(session, "get_series_info", mapOf("series_id" to id))
        val root = raw as? JSONObject ?: return cached
        val seasons = root.optJSONObject("episodes") ?: return cached
        val seeds = mutableListOf<CatalogSeed>()
        val keys = seasons.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }
        var sort = 0
        for (seasonKey in keys) {
            val episodes = seasons.optJSONArray(seasonKey) ?: continue
            for (i in 0 until episodes.length()) {
                val e = episodes.optJSONObject(i) ?: continue
                val epId = e.optString("id"); if (epId.isBlank()) continue
                val n = e.optInt("episode_num", i+1)
                val ext = nonNull(e.optString("container_extension")) ?: "mp4"
                val info = e.optJSONObject("info")
                seeds += CatalogSeed(
                    itemKey = "BR:EP:$epId", sourceId = epId,
                    name = e.optString("title").ifBlank { "Episódio $n" },
                    url = streamUrl(session, ContentType.EPISODE, epId, ext),
                    image = nonNull(info?.optString("movie_image")) ?: parent.image,
                    backdrop = parent.backdrop, categoryId = parent.categoryId,
                    categoryName = parent.categoryName, type = ContentType.EPISODE,
                    seriesId = id, seriesKey = parent.name,
                    season = seasonKey.toIntOrNull() ?: 1, episode = n,
                    plot = nonNull(info?.optString("plot")), rating = nonNull(info?.optString("rating")),
                    containerExtension = ext, sortIndex = sort++
                )
            }
        }
        db.replaceEpisodes(parent, seeds)
        return db.episodes(parent)
    }
}

/**
 * Login salvo cifrado AES/GCM. Aparelho normal: chave no AndroidKeyStore.
 * Projetor/caixa barata com Keystore quebrado (ex.: HY300, "Keystore
 * operation failed"): cai para chave aleatoria de software guardada em
 * arquivo privado separado do app. Salvar credencial NUNCA derruba um
 * login ja aprovado pelo painel. Credencial nunca vai para terceiros.
 */
object BrProRuntime {
    @Volatile var session: BrProPanel.Session? = null
}

class BrProLoginStore(context: Context) {
    private val prefs = context.getSharedPreferences("brpro_secure_login_v1", Context.MODE_PRIVATE)
    private val fallbackPrefs =
        context.getSharedPreferences("brpro_login_fallback_v1", Context.MODE_PRIVATE)
    private val alias = "brpro_login_aes_v1"

    private fun keyStoreKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    /** Chave de software do fallback: aleatoria, arquivo privado separado. */
    private fun softwareKey(): SecretKey {
        fallbackPrefs.getString("key", null)?.let { encoded ->
            val raw = runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull()
            if (raw != null && raw.size == 32) return SecretKeySpec(raw, "AES")
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        check(fallbackPrefs.edit()
            .putString("key", Base64.encodeToString(raw, Base64.NO_WRAP)).commit()) {
            "fallback key not stored"
        }
        return SecretKeySpec(raw, "AES")
    }

    private fun encWith(key: SecretKey, s: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return Base64.encodeToString(cipher.iv + cipher.doFinal(s.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decWith(key: SecretKey, s: String): String {
        val raw = Base64.decode(s, Base64.DEFAULT)
        require(raw.size > 12) { "saved login too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        return String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
    }

    fun credentials(): Pair<String, String>? {
        val raw = prefs.getString("login", null) ?: return null
        val parsed = runCatching {
            val plain = when {
                raw.startsWith("sw1:") -> decWith(softwareKey(), raw.removePrefix("sw1:"))
                raw.startsWith("ks1:") -> decWith(keyStoreKey(), raw.removePrefix("ks1:"))
                // Formato antigo (sem prefixo): sempre AndroidKeyStore.
                else -> decWith(keyStoreKey(), raw)
            }
            val obj = JSONObject(plain)
            obj.getString("username") to obj.getString("password")
        }.getOrNull()
        if (parsed == null) {
            // Salvo antigo ilegivel (chave invalidada/Keystore quebrado):
            // limpa e pede login manual uma vez, sem travar a abertura.
            // Se era Keystore, marca quebrado para o proximo save ja ir
            // direto ao fallback em vez de repetir o ciclo.
            if (!raw.startsWith("sw1:")) {
                fallbackPrefs.edit().putBoolean("keystore_broken", true).apply()
            }
            prefs.edit().remove("login").apply()
        }
        return parsed
    }

    /** Retorna true se salvou. Nunca lanca: login aprovado nao cai por isto. */
    fun save(username: String, password: String): Boolean {
        val plain = JSONObject().put("username", username).put("password", password).toString()
        val stored = if (fallbackPrefs.getBoolean("keystore_broken", false)) {
            runCatching { "sw1:" + encWith(softwareKey(), plain) }.getOrNull()
        } else {
            runCatching { "ks1:" + encWith(keyStoreKey(), plain) }
                .recoverCatching {
                    fallbackPrefs.edit().putBoolean("keystore_broken", true).apply()
                    "sw1:" + encWith(softwareKey(), plain)
                }.getOrNull()
        } ?: return false
        return runCatching {
            prefs.edit().putString("login", stored).commit()
        }.getOrDefault(false)
    }

    fun clear() {
        prefs.edit().clear().apply()
        fallbackPrefs.edit().clear().apply()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        }
    }
}
