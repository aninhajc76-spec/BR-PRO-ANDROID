package com.viraplay.player

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.viraplay.shared.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Same player/catalog UIs as Vplayo 3.3.22, but only BR PRO cPanel login.
 * No partner, device code, admin, Vplayo Worker, Cloudflare or Supabase.
 */
enum class MainSection(val label: String) {
    HOME("Início"), LIVE("Ao vivo"), MOVIES("Filmes"), SERIES("Séries"), FAVORITES("Favoritos")
}

private sealed interface BrProOverlay {
    data class Player(
        val item: CatalogItem,
        val startPosition: Long,
        /** Player da previa promovido: mesma reproducao, sem recarregar. */
        val promotedPlayer: androidx.media3.exoplayer.ExoPlayer? = null
    ) : BrProOverlay
    data class Series(val item: CatalogItem) : BrProOverlay
    data object Settings : BrProOverlay
}

@Composable
fun BrProApp() {
    val context = LocalContext.current
    // Some AOSP / TV emulators report "normal" instead of TV in uiMode.
    // Never assume every emulator is a TV: use reliable device signals and
    // allow the user to choose their layout for unusual emulators/TV boxes.
    val configuration = LocalConfiguration.current
    val layoutStore = remember(context) { BrProLayoutPreferences(context) }
    var layoutChoice by remember { mutableStateOf(layoutStore.mode) }
    val detectedTv = detectBrProTv(context, configuration)
    // Celular deitado (AUTO): visual tipo TV adaptado a tela do
    // celular. Retrato continua celular; seletor manual manda:
    // TV forca TV, Celular forca celular mesmo deitado.
    val phoneLandscape = !detectedTv &&
        configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
        configuration.smallestScreenWidthDp < 600
    val isTv = when (layoutChoice) {
        BrProLayoutMode.TV -> true
        BrProLayoutMode.MOBILE -> false
        BrProLayoutMode.AUTO -> detectedTv || phoneLandscape
    }
    fun updateLayout(choice: BrProLayoutMode) {
        layoutStore.mode = choice
        layoutChoice = choice
    }
    val db = remember { CatalogDb(context) }
    val repository = remember { ContentRepository(context, db) }
    val loginStore = remember { BrProLoginStore(context) }
    val uiStore = remember { UiStateStore(context) }
    val prefs = remember { PlaybackPreferences(context).also { it.parentalEnabled = true } }
    val scope = rememberCoroutineScope()

    var section by remember { mutableStateOf(if (isTv) MainSection.HOME else runCatching { MainSection.valueOf(uiStore.section()) }.getOrDefault(MainSection.HOME)) }
    var session by remember { mutableStateOf<BrProPanel.Session?>(null) }
    var demoMode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var busyMessage by remember { mutableStateOf(tr("Conectando ao painel BR PRO...", "Connecting to the BR PRO panel...", "Conectando al panel BR PRO...")) }
    var error by remember { mutableStateOf<String?>(null) }
    var catalogVersion by remember { mutableIntStateOf(0) }
    var playbackVersion by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf<BrProOverlay?>(null) }
    var activeSeries by remember { mutableStateOf<CatalogItem?>(null) }
    var protectionRevision by remember { mutableIntStateOf(0) }
    var resumeItem by remember { mutableStateOf<CatalogItem?>(null) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var protectedItem by remember { mutableStateOf<CatalogItem?>(null) }
    // The pending navigation runs only after a valid PIN. Nothing is selected beforehand.
    var protectedCategoryAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var adultUnlocked by remember { mutableStateOf(false) }
    // Keep inputs in the parent: the busy screen may replace the login screen.
    var loginUsername by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var maintenanceMessage by remember { mutableStateOf<String?>(null) }
    var hasSavedAccount by remember { mutableStateOf(false) }
    var catalogRefreshing by remember { mutableStateOf(false) }
    // Vencimento como estado proprio: revalidacao com o painel troca o
    // valor na hora (renovacao some com o aviso sem fechar o app).
    var sessionExpiryEpoch by remember { mutableStateOf<Long?>(null) }
    var refreshManual by remember { mutableStateOf(false) }
    var refreshMessage by remember { mutableStateOf("") }
    var refreshResult by remember { mutableStateOf<String?>(null) }
    var refreshFailed by remember { mutableStateOf(false) }
    var lastSessionCheckMs by remember { mutableLongStateOf(0L) }
    // Idioma: salvo neste aparelho ou o do aparelho (ingles fora de PT/ES).
    remember { AppLanguage.init(prefs.appLanguage); true }

    /**
     * Reconsulta o painel com a credencial salva e troca sessao +
     * vencimento pelos valores atuais. E o que faz a renovacao da
     * lista (ex.: teste 4h renovado para 1 mes) sumir com o aviso
     * "vence hoje" sem precisar fechar o app de verdade: antes, o
     * atualizar catalogo so sincronizava o catalogo e o vencimento
     * ficava preso na sessao antiga em memoria (relato 21/12/2026,
     * celular; na TV sumia porque o app tinha fechado mesmo).
     * Offline/falha: mantem sessao e ultimo vencimento conhecido,
     * nunca apaga. Retorna true se o painel confirmou.
     */
    suspend fun revalidateSession(retryOnce: Boolean = false): Boolean {
        if (demoMode || session == null || session?.token == "BRPRO_LOCAL_DEMO") return true
        val credentials = if (loginUsername.isNotBlank() && loginPassword.isNotBlank()) {
            loginUsername.trim() to loginPassword
        } else withContext(Dispatchers.IO) { loginStore.credentials() } ?: return false
        // O painel limita logins por minuto (429): abertura + voltar ao
        // app + atualizar manual em sequencia pode esbarrar no limite e
        // a revalidacao falhava em silencio, mantendo o vencimento
        // antigo na tela (relato 21/12/2026, aviso preso apos renovar).
        // Manual tenta de novo uma vez; sucesso substitui TODAS as
        // fontes (sessao, runtime e estado do vencimento). Painel sem
        // vencimento informado limpa o aviso, nao mantem o antigo.
        val attempts = if (retryOnce) 2 else 1
        for (attempt in 1..attempts) {
            try {
                val fresh = withContext(Dispatchers.IO) {
                    BrProPanel.signIn(credentials.first, credentials.second)
                }
                session = fresh
                BrProRuntime.session = fresh
                sessionExpiryEpoch = BrProPanel.info(fresh).expiresAtEpochSeconds
                lastSessionCheckMs = System.currentTimeMillis()
                return true
            } catch (e: BrProMaintenanceException) {
                throw e
            } catch (e: Exception) {
                if (attempt == attempts) {
                    // Sem rede/painel fora: fica o ultimo vencimento conhecido.
                    return false
                }
                kotlinx.coroutines.delay(4_000)
            }
        }
        return false
    }

    suspend fun refreshCatalog(force: Boolean = false, manual: Boolean = false) {
        val active = session ?: return
        if (catalogRefreshing) return
        if (demoMode || active.token == "BRPRO_LOCAL_DEMO") {
            catalogVersion++
            error = null
            if (manual) {
                refreshFailed = false
                refreshResult = tr("Catálogo atualizado.", "Catalog updated.", "Catálogo actualizado.")
            }
            return
        }
        catalogRefreshing = true
        refreshManual = manual
        refreshResult = null
        refreshMessage = tr(
            "Confirmando sua conta no painel...",
            "Confirming your account with the panel...",
            "Confirmando tu cuenta en el panel..."
        )
        try {
            // Primeiro a conta/vencimento, depois o catalogo: renovacao
            // feita no painel aparece na hora, mesmo sem sincronizar.
            // Login recem-confirmado nao repete: cada abertura ja
            // autentica, e repetir empurra o limite de logins do painel.
            val revalidated = if (!manual &&
                System.currentTimeMillis() - lastSessionCheckMs < 90_000L
            ) true else revalidateSession(retryOnce = manual)
            busyMessage = tr("Organizando seus canais, filmes e séries...", "Organizing your channels, movies and series...", "Organizando tus canales, películas y series...")
            refreshMessage = busyMessage
            val old = withContext(Dispatchers.IO) { db.hasCatalog() }
            val marker = withContext(Dispatchers.IO) { db.getMeta("playlist_url") }
            val lastSync = withContext(Dispatchers.IO) { db.getMetaLong("last_sync") }
            if (force || !old || marker != BrProPanel.CATALOG_MARKER ||
                System.currentTimeMillis() - lastSync > 12L * 60L * 60L * 1000L) {
                withContext(Dispatchers.IO) {
                    repository.syncCatalog(BrProPanel.CATALOG_MARKER) { progress ->
                        busyMessage = progress
                        refreshMessage = progress
                    }
                }
            }
            catalogVersion++
            error = null
            if (manual) {
                refreshFailed = !revalidated
                refreshResult = if (revalidated) {
                    // Mostra a data que o painel confirmou: se renovou,
                    // a data nova aparece aqui e o aviso some da home.
                    val confirmed = expiryDateText(sessionExpiryEpoch)
                    if (confirmed != null) tr(
                        "Catálogo atualizado. Lista vence em $confirmed.",
                        "Catalog updated. List expires on $confirmed.",
                        "Catálogo actualizado. La lista vence el $confirmed."
                    ) else tr(
                        "Catálogo atualizado.",
                        "Catalog updated.",
                        "Catálogo actualizado."
                    )
                } else tr(
                    "Não foi possível confirmar com o painel agora. Mantive o catálogo e o vencimento conhecidos.",
                    "Could not confirm with the panel right now. Kept the known catalog and expiry.",
                    "No se pudo confirmar con el panel ahora. Mantuve el catálogo y el vencimiento conocidos."
                )
            }
        } catch (e: BrProMaintenanceException) {
            maintenanceMessage = e.message
        } catch (e: Exception) {
            error = "Catálogo: ${e.message.orEmpty().take(100)}"
            if (manual) {
                refreshFailed = true
                refreshResult = tr(
                    "Não foi possível atualizar. Confira a conexão e tente novamente.",
                    "Could not update. Check your connection and try again.",
                    "No se pudo actualizar. Revisa la conexión e inténtalo de nuevo."
                )
            }
        } finally {
            catalogRefreshing = false
            refreshManual = false
        }
    }

    suspend fun enterLocalDemo() {
        busy = true
        busyMessage = tr("Entrando no catálogo...", "Loading catalog...", "Cargando catálogo...")
        error = null
        try {
            withContext(Dispatchers.IO) {
                db.clearBrProAccountData()
                val generation = db.newGeneration()
                val liveCategory = "demo-live"
                val movieCategory = "demo-movies"
                val seriesCategory = "demo-series"
                db.putCategory(generation, ContentType.LIVE, liveCategory, "Canais de demonstração", 0)
                db.putCategory(generation, ContentType.MOVIE, movieCategory, "Filmes de demonstração", 0)
                db.putCategory(generation, ContentType.SERIES, seriesCategory, "Séries de demonstração", 0)
                val neutralNames = listOf("Demonstração 01", "Demonstração 02", "Demonstração 03", "Demonstração 04")
                neutralNames.forEachIndexed { index, title ->
                    db.putItem(generation, CatalogSeed(
                        itemKey = "demo-live-$index", sourceId = "demo-$index", name = "Canal ${"%02d".format(index + 1)}",
                        url = null, image = null, backdrop = null, categoryId = liveCategory,
                        categoryName = "Canais de demonstração", type = ContentType.LIVE, sortIndex = index
                    ))
                    db.putItem(generation, CatalogSeed(
                        itemKey = "demo-movie-$index", sourceId = "demo-movie-$index", name = title,
                        url = null, image = null, backdrop = null, categoryId = movieCategory,
                        categoryName = "Filmes de demonstração", type = ContentType.MOVIE,
                        plot = "Conteúdo de demonstração local.", containerExtension = "mp4", sortIndex = index
                    ))
                }
                repeat(2) { index ->
                    val seriesId = "demo-series-$index"
                    val seriesKey = "demo-series-key-$index"
                    db.putItem(generation, CatalogSeed(
                        itemKey = seriesId, sourceId = seriesId, name = "Série ${"%02d".format(index + 1)}",
                        url = null, image = null, backdrop = null, categoryId = seriesCategory,
                        categoryName = "Séries de demonstração", type = ContentType.SERIES,
                        seriesId = seriesId, seriesKey = seriesKey, sortIndex = index
                    ))
                    repeat(2) { ep ->
                        db.putItem(generation, CatalogSeed(
                            itemKey = "$seriesId-ep-$ep", sourceId = "$seriesId-ep-$ep",
                            name = "Episódio ${ep + 1}", url = null, image = null, backdrop = null,
                            categoryId = seriesCategory, categoryName = "Séries de demonstração",
                            type = ContentType.EPISODE, seriesId = seriesId, seriesKey = seriesKey,
                            season = 1, episode = ep + 1, containerExtension = "mp4", sortIndex = ep
                        ))
                    }
                }
                db.completeGeneration(generation, "brpro-demo://local", "DEMO", "Demonstração local")
            }
            demoMode = true
            sessionExpiryEpoch = null
            val demoSession = BrProPanel.Session("BRPRO_LOCAL_DEMO", 1, "DEMO", org.json.JSONObject())
            BrProRuntime.session = demoSession
            session = demoSession
            loginPassword = ""
            section = MainSection.HOME
            catalogVersion++
            playbackVersion++
        } catch (e: Exception) {
            session = null
            demoMode = false
            error = "Não foi possível abrir a demonstração local. Tente novamente."
        } finally { busy = false }
    }

    suspend fun signIn(username: String, password: String) {
        if (isDemoCredential(username, password)) {
            // Demo nunca fica salvo nem volta preenchido.
            enterLocalDemo()
            return
        }
        demoMode = false
        busy = true
        busyMessage = tr("Entrando no catálogo...", "Loading catalog...", "Cargando catálogo...")
        error = null
        try {
            val newSession = withContext(Dispatchers.IO) { BrProPanel.signIn(username, password) }
            val accountChanged = withContext(Dispatchers.IO) {
                val last = db.getMeta("brpro_account_name")
                val changed = last != null && last != username
                if (changed) db.clearBrProAccountData()
                db.putMeta("brpro_account_name", username)
                changed
            }
            BrProRuntime.session = newSession
            // Salvar credencial nunca derruba login aprovado (projetor
            // com Keystore quebrado usa fallback dentro do store).
            hasSavedAccount = withContext(Dispatchers.IO) {
                runCatching { loginStore.save(username, password) }.getOrDefault(false)
            }
            session = newSession
            sessionExpiryEpoch = BrProPanel.info(newSession).expiresAtEpochSeconds
            lastSessionCheckMs = System.currentTimeMillis()
            // Desempenho de abertura: com catalogo guardado desta conta, a
            // home abre na hora e a atualizacao roda em segundo plano.
            val hasCatalog = !accountChanged && withContext(Dispatchers.IO) {
                db.hasCatalog() && db.getMeta("playlist_url") == BrProPanel.CATALOG_MARKER
            }
            if (hasCatalog) {
                busy = false
                catalogVersion++
                scope.launch { refreshCatalog() }
            } else {
                refreshCatalog()
            }
        } catch (e: BrProMaintenanceException) {
            session = null
            BrProRuntime.session = null
            maintenanceMessage = e.message
        } catch (e: Exception) {
            session = null
            BrProRuntime.session = null
            // Erro tecnico em ingles nunca aparece: so mensagem clara
            // no idioma do app quando o login de verdade falha.
            val raw = e.message.orEmpty()
            val knownPortuguese = listOf(
                "usuário", "senha", "painel", "conta", "Acesso", "servidor",
                "conexão", "Não", "Confira", "Tente", "Informe", "Falha"
            ).any { raw.contains(it, ignoreCase = true) }
            error = if (raw.isNotBlank() && knownPortuguese &&
                !raw.contains("keystore", ignoreCase = true) &&
                !raw.contains("operation failed", ignoreCase = true)
            ) raw.take(140) else tr(
                "Não foi possível entrar. Confira usuário e senha e tente novamente.",
                "Could not sign in. Check your username and password and try again.",
                "No se pudo entrar. Revisa tu usuario y contraseña e inténtalo de nuevo."
            )
        } finally { busy = false }
    }

    fun openItem(item: CatalogItem) {
        // Store-distributed builds do not expose explicit adult content, even with a PIN.
        if (BuildConfig.PLAY_STORE_BUILD && isAdultContent(item)) return
        if (prefs.parentalEnabled && isAdultContent(item) && !adultUnlocked) {
            protectedItem = item
            pinInput = ""
            pinError = null
            return
        }
        if (item.type == ContentType.SERIES) { activeSeries = item; overlay = BrProOverlay.Series(item); return }
        // Segundo OK no canal da previa: promove a MESMA reproducao (com
        // som) para tela cheia, sem resolver URL nem recarregar.
        if (item.type == ContentType.LIVE) {
            LivePreviewSession.promote(item.itemKey)?.let { (promoted, promotedUrl) ->
                playerError = null
                val ready = item.copy(
                    url = promotedUrl.ifBlank { item.url },
                    sourceId = if (demoMode) "local-demo" else item.sourceId
                )
                overlay = BrProOverlay.Player(ready, 0L, promoted)
                return
            }
        }
        if (demoMode) {
            playerError = null
            val localVideo = "android.resource://${context.packageName}/${R.raw.nature_demo}"
            overlay = BrProOverlay.Player(item.copy(url = localVideo, sourceId = "local-demo"), 0L)
            return
        }
        if (item.sourceId == null) return
        playerError = null
        scope.launch {
            try {
                val active = session ?: kotlin.error("Sessão expirada. Entre novamente.")
                val resolvedUrl = withContext(Dispatchers.IO) {
                    BrProPanel.playbackUrl(active, item, prefs.liveFormat)
                }
                check(resolvedUrl.startsWith("http://") || resolvedUrl.startsWith("https://")) { "Link de vídeo inválido." }
                val ready = item.copy(url = resolvedUrl)
                val (position, duration) = if (item.type == ContentType.LIVE) 0L to 0L
                    else withContext(Dispatchers.IO) { db.progress(item.itemKey) }
                if (position > 30_000L && (duration <= 0L || position < (duration * .95).toLong())) {
                    resumeItem = ready.copy(progressMs = position, durationMs = duration)
                } else overlay = BrProOverlay.Player(ready, 0)
            } catch (e: Exception) { playerError = "Reprodução: ${e.message.orEmpty().take(90)}" }
        }
    }

    fun openRestrictedCategory(action: () -> Unit) {
        if (BuildConfig.PLAY_STORE_BUILD) return
        // PIN ja acertado nesta sessao: nao pede de novo. Fechar e
        // reabrir o app zera adultUnlocked (estado em memoria).
        if (adultUnlocked || !prefs.parentalEnabled) { action(); return }
        protectedCategoryAction = action
        pinInput = ""
        pinError = null
    }

    LaunchedEffect(Unit) {
        // Login AUTOMATICO (igual Roku aprovado pelo Bruno): depois do
        // primeiro login, com usuario/senha salvos, reabrir autentica
        // sozinho mostrando o carregamento novo. Uma tentativa so: se
        // falhar, volta a tela manual preenchida, com Trocar conta.
        // Demo nunca vira login automatico salvo.
        val saved = withContext(Dispatchers.IO) { loginStore.credentials() }
        if (saved != null && isDemoCredential(saved.first, saved.second)) {
            withContext(Dispatchers.IO) { loginStore.clear() }
            busy = false
        } else if (saved != null) {
            loginUsername = saved.first
            loginPassword = saved.second
            hasSavedAccount = true
            signIn(saved.first, saved.second)
        } else {
            busy = false
        }
        // Manutencao do painel em segundo plano, sem travar a abertura.
        scope.launch(Dispatchers.IO) {
            runCatching { BrProPanel.maintenanceState() }.getOrNull()?.let { (on, message) ->
                if (on) maintenanceMessage = message
            }
        }
    }

    // Com a tela de manutencao aberta, confere de tempos em tempos e
    // libera sozinho quando o painel voltar.
    LaunchedEffect(maintenanceMessage != null) {
        while (maintenanceMessage != null) {
            kotlinx.coroutines.delay(30_000)
            val state = withContext(Dispatchers.IO) {
                runCatching { BrProPanel.maintenanceState() }.getOrNull()
            }
            if (state != null && !state.first) maintenanceMessage = null
            else if (state != null && state.second.isNotBlank()) maintenanceMessage = state.second
        }
    }

    // Voltar para o app (segundo plano/recents) revalida o vencimento
    // com o painel sem travar a entrada: renovacao feita enquanto o
    // app estava aberto aparece ao voltar. Intervalo minimo evita
    // martelar o painel a cada troca de tela do sistema.
    val lifecycleOwner = (context as? androidx.activity.ComponentActivity)
    DisposableEffect(lifecycleOwner, session != null, demoMode) {
        val owner = lifecycleOwner
        if (owner == null || session == null || demoMode) {
            onDispose { }
        } else {
            val observer = object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
                    if (!catalogRefreshing &&
                        System.currentTimeMillis() - lastSessionCheckMs > 15_000L
                    ) {
                        scope.launch { runCatching { revalidateSession() } }
                    }
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    // Resultado do atualizar some sozinho depois de alguns segundos.
    LaunchedEffect(refreshResult) {
        if (refreshResult != null) {
            kotlinx.coroutines.delay(4_500)
            refreshResult = null
        }
    }

    // A settings change increments this revision so catalog filters are recomposed.
    // Categoria adulta so aparece com PIN definido; itens so depois
    // do PIN na sessao. Sem PIN, adulto fica oculto.
    val adultCategoriesVisible = remember(protectionRevision) {
        !BuildConfig.PLAY_STORE_BUILD && prefs.hasPin()
    }

    MaterialTheme(colorScheme = VPlayoColors) {
        Box(Modifier.fillMaxSize().background(VpBg)) {
            when {
                busy -> BrProBusy(busyMessage)
                session == null -> BrProLogin(
                    isTv, error, busy, loginUsername, loginPassword,
                    onUsernameChange = { loginUsername = it },
                    onPasswordChange = { loginPassword = it },
                    layoutMode = layoutChoice,
                    onLayoutModeChange = ::updateLayout,
                    hasSavedAccount = hasSavedAccount,
                    onSwitchAccount = {
                        loginStore.clear()
                        hasSavedAccount = false
                        loginUsername = ""
                        loginPassword = ""
                        error = null
                    },
                    onLogin = { username, password ->
                        // App-level coroutine lives through login/busy screen transitions.
                        scope.launch { signIn(username, password) }
                    }
                )
                session != null && !busy && runCatching { db.hasCatalog() }.getOrDefault(false) == false -> {
                    BrProCatalogError(error ?: "Ainda não foi possível carregar o catálogo.",
                        onRetry = { scope.launch { refreshCatalog(true) } },
                        onLogout = {
                            loginStore.clear(); session = null; demoMode = false; BrProRuntime.session = null; sessionExpiryEpoch = null; error = null
                            scope.launch(Dispatchers.IO) { db.clearBrProAccountData() }
                        })
                }
                overlay == null || !isTv -> {
                    // Contagem real uma vez so, no topo da home.
                    val counts = remember(catalogVersion) {
                        runCatching {
                            Triple(db.count(ContentType.LIVE), db.count(ContentType.MOVIE), db.count(ContentType.SERIES))
                        }.getOrDefault(Triple(0, 0, 0))
                    }
                    val status = when {
                        catalogRefreshing -> tr("Atualizando catálogo...", "Updating catalog...", "Actualizando catálogo...")
                        counts.first + counts.second + counts.third > 0 ->
                            "${counts.first} ${tr("canais", "channels", "canales")} • " +
                                "${counts.second} ${tr("filmes", "movies", "películas")} • " +
                                "${counts.third} ${tr("séries", "series", "series")}"
                        else -> error ?: tr("Atualize o catálogo", "Refresh the catalog", "Actualiza el catálogo")
                    }
                    // Vencimento so faltando 3 dias ou menos/no dia/vencido (regra Bruno).
                    val expiry = remember(sessionExpiryEpoch, demoMode, AppLanguage.code) {
                        expiryInfo(
                            if (demoMode) null else sessionExpiryEpoch,
                            System.currentTimeMillis(), AppLanguage.code
                        )
                    }
                    if (isTv) TvShell(
                        db, repository, section, catalogVersion, playbackVersion, status,
                        expiry, adultUnlocked, adultCategoriesVisible,
                        onRestrictedCategory = ::openRestrictedCategory,
                        onSection = { section = it; uiStore.setSection(it.name) },
                        onOpen = ::openItem, onSupport = { overlay = BrProOverlay.Settings },
                        onSettings = { overlay = BrProOverlay.Settings },
                        onRefresh = { scope.launch { refreshCatalog(true, manual = true) } }, onChanged = { catalogVersion++ },
                        refreshing = catalogRefreshing
                    ) else MobileShell(
                        db, repository, section, catalogVersion + playbackVersion, status,
                        expiry, adultUnlocked, adultCategoriesVisible,
                        onRestrictedCategory = ::openRestrictedCategory,
                        onSection = { section = it; uiStore.setSection(it.name) },
                        onOpen = ::openItem, onSupport = { overlay = BrProOverlay.Settings },
                        onSettings = { overlay = BrProOverlay.Settings },
                        onRefresh = { scope.launch { refreshCatalog(true, manual = true) } }, onChanged = { catalogVersion++ },
                        refreshing = catalogRefreshing
                    )
                }
            }

            // Keep the episode list COMPOSED while the player is on top. This preserves
            // season choice and LazyColumn scroll position across episode playback.
            activeSeries?.let { parent ->
                if (overlay is BrProOverlay.Series || overlay is BrProOverlay.Player) {
                    SeriesDetailScreen(
                        parent, db, repository, isTv,
                        onBack = { activeSeries = null; overlay = null },
                        onPlay = ::openItem,
                        onChanged = { playbackVersion++ }
                    )
                }
            }

            when (val current = overlay) {
                is BrProOverlay.Player -> {
                    val nextEpisode = if (current.item.type == ContentType.EPISODE) {
                        activeSeries?.let { parent ->
                            val order = runCatching { db.episodes(parent) }.getOrDefault(emptyList())
                                .sortedWith(compareBy<CatalogItem>({ it.season ?: 1 }, { it.episode ?: 1 }))
                            val index = order.indexOfFirst { it.itemKey == current.item.itemKey }
                            if (index >= 0) order.getOrNull(index + 1) else null
                        }
                    } else null
                    PlayerScreen(
                        current.item, db, isTv, current.startPosition,
                        promotedPlayer = current.promotedPlayer,
                        adultUnlocked = adultUnlocked,
                        onBack = {
                            overlay = activeSeries?.let { BrProOverlay.Series(it) }
                            playbackVersion++
                        },
                        nextEpisode = nextEpisode,
                        onNextEpisode = ::openItem,
                        onCatalogChanged = { catalogVersion++ }
                    )
                }
                is BrProOverlay.Series -> Unit // detail is mounted above
                BrProOverlay.Settings -> BrProSettings(
                    db, isTv, status = tr("Servidor online", "Server online", "Servidor en línea"),
                    layoutMode = layoutChoice,
                    onLayoutModeChange = ::updateLayout,
                    onClose = { overlay = null },
                    onRefresh = { scope.launch { refreshCatalog(true, manual = true) } },
                    expiryText = expiryDateText(if (demoMode) null else sessionExpiryEpoch),
                    refreshing = catalogRefreshing,
                    refreshResult = refreshResult,
                    refreshFailed = refreshFailed,
                    onProtectionChanged = { enabled ->
                        if (!enabled) adultUnlocked = true
                        else adultUnlocked = false
                        protectionRevision++
                        catalogVersion++
                    },
                    onAdultUnlocked = {
                        adultUnlocked = true
                        protectionRevision++
                        catalogVersion++
                    },
                    onLogout = {
                        loginStore.clear(); session = null; demoMode = false; BrProRuntime.session = null; sessionExpiryEpoch = null
                        scope.launch(Dispatchers.IO) { db.clearBrProAccountData() }
                        activeSeries = null
                        overlay = null; error = null; catalogVersion++
                    }
                )
                null -> Unit
            }
            resumeItem?.let { item ->
                AlertDialog(containerColor = Color(0xFF07111E), titleContentColor = Color.White, textContentColor = Color(0xFFDCE9F7), onDismissRequest = { resumeItem = null },
                    title = { Text(tr("Continuar assistindo?", "Continue watching?", "¿Seguir viendo?")) },
                    text = {
                        val where = if (item.type == ContentType.EPISODE) {
                            "T${item.season ?: 1} E${item.episode ?: 1} • ${formatProgress(item.progressMs)}"
                        } else formatProgress(item.progressMs)
                        Text(
                            tr(
                                "Você parou em $where. Quer continuar de onde parou ou assistir do começo?",
                                "You stopped at $where. Continue where you left off or watch from the start?",
                                "Te detuviste en $where. ¿Seguir donde estabas o ver desde el principio?"
                            )
                        )
                    },
                    confirmButton = { TextButton(onClick = {
                        resumeItem = null; overlay = BrProOverlay.Player(item, item.progressMs)
                    }) { Text(tr("Continuar", "Continue", "Continuar")) } },
                    dismissButton = { TextButton(onClick = {
                        resumeItem = null; db.clearProgress(item.itemKey)
                        overlay = BrProOverlay.Player(item, 0L)
                    }) { Text(tr("Do início", "From the start", "Desde el principio")) } })
            }
            if (protectedItem != null || protectedCategoryAction != null) {
                val targetItem = protectedItem
                val targetAction = protectedCategoryAction
                val configured = prefs.hasPin()
                AlertDialog(containerColor = Color(0xFF07111E), titleContentColor = Color.White, textContentColor = Color(0xFFDCE9F7), onDismissRequest = {
                    protectedItem = null; protectedCategoryAction = null; pinInput = ""
                },
                    title = { Text(tr("Categoria protegida", "Protected category", "Categoría protegida")) },
                    text = { Column {
                        Text(if (configured) tr("Informe o PIN parental para acessar esta categoria.", "Enter the parental PIN to open this category.", "Ingresa el PIN parental para abrir esta categoría.")
                             else tr("Configure um PIN em Configurações antes de abrir esta categoria.", "Set a PIN in Settings before opening this category.", "Configura un PIN en Configuración antes de abrir esta categoría."))
                        if (configured) OutlinedTextField(value = pinInput,
                            onValueChange = { pinInput = it.filter(Char::isDigit).take(4); pinError = null },
                            label = { Text(tr("PIN de 4 números", "4-digit PIN", "PIN de 4 números")) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation())
                        pinError?.let { Text(it, color = VpDanger) }
                    } },
                    confirmButton = { TextButton(onClick = {
                        if (configured && prefs.verifyPin(pinInput)) {
                            protectedItem = null; protectedCategoryAction = null; pinInput = ""
                            adultUnlocked = true
                            protectionRevision++; catalogVersion++
                            if (targetItem != null) openItem(targetItem) else targetAction?.invoke()
                        } else pinError = if (configured) tr("PIN incorreto.", "Wrong PIN.", "PIN incorrecto.") else tr("Crie o PIN em Configurações.", "Create the PIN in Settings.", "Crea el PIN en Configuración.")
                    }, enabled = configured) { Text(tr("Desbloquear", "Unlock", "Desbloquear")) } },
                    dismissButton = { TextButton(onClick = {
                        protectedItem = null; protectedCategoryAction = null; pinInput = ""
                    }) { Text(tr("Cancelar", "Cancel", "Cancelar")) } }
                )
            }
            playerError?.let { message ->
                AlertDialog(containerColor = Color(0xFF07111E), titleContentColor = Color.White, textContentColor = Color(0xFFDCE9F7), onDismissRequest = { playerError = null },
                    title = { Text(tr("Não foi possível reproduzir", "Could not play", "No se pudo reproducir")) }, text = { Text(message) },
                    confirmButton = { TextButton(onClick = { playerError = null }) { Text("OK") } })
            }
            if (busy && session != null && runCatching { db.countAll() }.getOrDefault(0) == 0) BrProBusy(busyMessage)
            // Feedback do atualizar manual: anel girando + barra + texto,
            // nunca mais botao parecendo enfeite. Configuracoes aberta
            // mostra o mesmo estado dentro do proprio botao.
            if (catalogRefreshing && refreshManual && overlay !is BrProOverlay.Settings) {
                CatalogRefreshCard(
                    title = tr("Atualizando catálogo...", "Updating catalog...", "Actualizando catálogo..."),
                    message = refreshMessage,
                    failed = false,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp, vertical = if (isTv) 36.dp else 96.dp)
                )
            } else if (!catalogRefreshing && refreshResult != null && overlay !is BrProOverlay.Settings) {
                CatalogRefreshCard(
                    title = refreshResult.orEmpty(),
                    message = "",
                    failed = refreshFailed,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp, vertical = if (isTv) 36.dp else 96.dp)
                )
            }
            maintenanceMessage?.takeIf { !demoMode }?.let { message ->
                BrProMaintenance(message) {
                    scope.launch {
                        val state = withContext(Dispatchers.IO) {
                            runCatching { BrProPanel.maintenanceState() }.getOrNull()
                        }
                        if (state != null && !state.first) maintenanceMessage = null
                        else if (state != null && state.second.isNotBlank()) maintenanceMessage = state.second
                    }
                }
            }
        }
    }
}

/**
 * Carregamento animado aprovado no Samsung: logo limpa respirando e barra
 * andando, so enquanto carrega de verdade (sem travar a tela).
 */
@Composable
private fun BrProBusy(text: String) {
    // Tela de entrada do Samsung final: cartao escuro, anel azul/vermelho
    // girando no proprio eixo, titulo fixo, mensagem da etapa e barra de
    // duas cores. So aparece enquanto carrega de verdade.
    val title = tr("Entrando no catálogo...", "Loading catalog...", "Cargando catálogo...")
    val step = if (text == title) {
        tr("Autenticando sua conta...", "Authenticating your account...", "Autenticando tu cuenta...")
    } else text
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PremiumBackdrop(Modifier.fillMaxSize())
        Surface(
            color = Color(0xFF020812),
            shape = RoundedCornerShape(26.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2E8CFF).copy(alpha = .55f)),
            modifier = Modifier.padding(24.dp).widthIn(max = 560.dp)
        ) {
            Column(
                Modifier.padding(horizontal = 44.dp, vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BrProLoadingRing(size = 72.dp)
                Spacer(Modifier.height(22.dp))
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(8.dp))
                Text(step, color = Color(0xFFB9C9DD), fontSize = 14.sp)
                Spacer(Modifier.height(24.dp))
                BrProLoadingBar(Modifier.width(300.dp))
            }
        }
    }
}

/** Cartao de feedback do atualizar catalogo manual (home TV/celular). */
@Composable
private fun CatalogRefreshCard(title: String, message: String, failed: Boolean, modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xF2020812),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (failed) Color(0xFFFF3045).copy(alpha = .65f) else Color(0xFF2E8CFF).copy(alpha = .55f)
        ),
        shadowElevation = 18.dp,
        modifier = modifier.widthIn(max = 460.dp).fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (message.isNotBlank() || title.contains("...")) {
                    BrProLoadingRing(size = 34.dp)
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    if (message.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(message, color = Color(0xFFB9C9DD), fontSize = 12.sp)
                    }
                }
            }
            if (message.isNotBlank() || title.contains("...")) {
                Spacer(Modifier.height(14.dp))
                BrProLoadingBar(Modifier.fillMaxWidth())
            }
        }
    }
}

/** Tela de manutencao do painel: bonita, com tentar novamente e liberacao sozinha. */
@Composable
private fun BrProMaintenance(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        PremiumBackdrop(Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painterResource(R.drawable.brpro_mascote), null,
                Modifier.height(190.dp), contentScale = ContentScale.Fit
            )
            Spacer(Modifier.height(14.dp))
            Text("BR PRO", color = VpCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                tr("Estamos em manutenção", "Under maintenance", "Estamos en mantenimiento"),
                color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black
            )
            Spacer(Modifier.height(10.dp))
            Text(message, color = VpMuted, fontSize = 14.sp)
            Spacer(Modifier.height(22.dp))
            Button(onClick = onRetry, modifier = Modifier.height(52.dp).widthIn(min = 220.dp)) {
                Text(tr("Tentar novamente", "Try again", "Intentar de nuevo"))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                tr(
                    "Assim que voltar, o aplicativo libera sozinho.",
                    "As soon as it is back, the app will unlock automatically.",
                    "En cuanto vuelva, la aplicación se libera sola."
                ),
                color = VpMuted, fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun BrProLogin(
    isTv: Boolean,
    error: String?,
    busy: Boolean,
    username: String,
    password: String,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    layoutMode: BrProLayoutMode,
    onLayoutModeChange: (BrProLayoutMode) -> Unit,
    hasSavedAccount: Boolean = false,
    onSwitchAccount: () -> Unit = {},
    onLogin: (String, String) -> Unit
) {
    // If a phone-like emulator is forced to TV mode in portrait, keep the
    // login usable so users can change the mode or rotate the emulator.
    val wideTvLogin = isTv && LocalConfiguration.current.screenWidthDp >= 800
    // TV 960x540dp: cartao compacto para o Entrar caber inteiro, longe
    // das bordas (overscan). Antes o cartao passava da altura da tela
    // e o botao aparecia cortado (relato 19/12/2026).
    val compactLogin = LocalConfiguration.current.screenHeightDp <= 620
    Box(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp), contentAlignment = Alignment.Center) {
        PremiumBackdrop(Modifier.fillMaxSize())
        LanguageToggle(Modifier.align(Alignment.TopEnd).padding(6.dp))
        Card(Modifier.fillMaxWidth(if (wideTvLogin) .55f else .96f).widthIn(max = 540.dp),
            shape = RoundedCornerShape(20.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2E6FB8).copy(alpha = .55f)),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF020812))) {
            Column(Modifier.fillMaxWidth().padding(horizontal = if (wideTvLogin) 32.dp else 22.dp, vertical = if (compactLogin) 16.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.brpro_logo_clean), "BR PRO", Modifier.fillMaxWidth().height(if (compactLogin) 78.dp else 140.dp), contentScale = ContentScale.Fit)
                BrProLayoutPicker(layoutMode, onLayoutModeChange)
                Spacer(Modifier.height(if (compactLogin) 4.dp else 8.dp))
                Text(tr("Entre com seu usuário e senha", "Sign in with your username and password", "Entra con tu usuario y contraseña"), color = Color.White, fontSize = if (compactLogin) 17.sp else 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(if (compactLogin) 10.dp else 16.dp))
                OutlinedTextField(value = username, onValueChange = onUsernameChange, singleLine = true,
                    label = { Text(tr("Usuário", "Username", "Usuario")) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = password, onValueChange = onPasswordChange, singleLine = true,
                    label = { Text(tr("Senha", "Password", "Contraseña")) }, visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = VpDanger, fontSize = 13.sp) }
                Spacer(Modifier.height(if (compactLogin) 12.dp else 18.dp))
                Button(onClick = { onLogin(username.trim(), password) },
                    enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF01627), contentColor = Color.White, disabledContainerColor = Color(0xFF3A0A12), disabledContentColor = VpMuted),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(if (compactLogin) 50.dp else 54.dp)) { Text(tr("Entrar", "Sign in", "Entrar"), fontWeight = FontWeight.Bold) }
                if (hasSavedAccount) {
                    TextButton(onClick = onSwitchAccount, enabled = !busy) {
                        Text(tr("Trocar conta", "Switch account", "Cambiar cuenta"), color = VpMuted)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrProSettings(
    db: CatalogDb,
    isTv: Boolean,
    status: String,
    layoutMode: BrProLayoutMode,
    onLayoutModeChange: (BrProLayoutMode) -> Unit,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    expiryText: String? = null,
    refreshing: Boolean = false,
    refreshResult: String? = null,
    refreshFailed: Boolean = false,
    onProtectionChanged: (Boolean) -> Unit,
    onAdultUnlocked: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { PlaybackPreferences(context).also { it.parentalEnabled = true } }
    var grouped by remember { mutableStateOf(prefs.groupChannels) }
    var qualityAuto by remember { mutableStateOf(prefs.autoQuality) }
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var liveFormat by remember { mutableStateOf(prefs.liveFormat) }

    AlertDialog(
        containerColor = Color(0xFF07111E), titleContentColor = Color.White, textContentColor = Color(0xFFDCE9F7),
        onDismissRequest = onClose,
        title = { Text("BR PRO — " + tr("Configurações", "Settings", "Configuración")) },
        text = {
            Column(
                Modifier.heightIn(max = if (isTv) 600.dp else 520.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Servidor uma vez so, limpo, igual ao Samsung final.
                Text(status, color = VpMuted)
                // Vencimento confirmado pelo painel, sempre visivel aqui
                // (na home so aparece faltando 3 dias ou menos).
                expiryText?.let { date ->
                    Text(
                        tr("Lista vence em $date", "List expires on $date", "La lista vence el $date"),
                        color = VpMuted, fontSize = 12.sp
                    )
                }
                BrProLayoutPicker(layoutMode, onLayoutModeChange)
                HorizontalDivider()
                Text(tr("Reprodução", "Playback", "Reproducción"), color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(
                    tr(
                        "Formato do Ao Vivo neste aparelho. Se os canais não abrirem, troque o formato.",
                        "Live TV format on this device. If channels do not open, change the format.",
                        "Formato de TV en vivo en este equipo. Si los canales no abren, cambia el formato."
                    ),
                    color = VpMuted, fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        LiveFormat.AUTO to tr("Automático", "Automatic", "Automático"),
                        LiveFormat.TS to "TS",
                        LiveFormat.MPEG to "MPEG",
                        LiveFormat.M3U8 to "m3u8"
                    ).forEach { (format, label) ->
                        FilterChip(
                            selected = liveFormat == format,
                            onClick = { liveFormat = format; prefs.liveFormat = format },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                HorizontalDivider()
                Text(tr("Idioma", "Language", "Idioma"), color = Color.White, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("pt" to "Português", "en" to "English", "es" to "Español").forEach { (code, label) ->
                        FilterChip(
                            selected = AppLanguage.code == code,
                            onClick = { AppLanguage.set(code, prefs) },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Agrupar canais por nome", "Group channels by name", "Agrupar canales por nombre"), modifier = Modifier.weight(1f))
                    Switch(checked = grouped, onCheckedChange = { grouped = it; prefs.groupChannels = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Qualidade automática", "Automatic quality", "Calidad automática"), modifier = Modifier.weight(1f))
                    Switch(checked = qualityAuto, onCheckedChange = { qualityAuto = it; prefs.autoQuality = it })
                }
                HorizontalDivider()
                Text(tr("Controle parental", "Parental control", "Control parental"), color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(tr("O PIN é pedido ao abrir uma categoria protegida. Conteúdo restrito não aparece na tela inicial.", "The PIN is asked when opening a protected category. Restricted content does not appear on the home screen.", "El PIN se pide al abrir una categoría protegida. El contenido restringido no aparece en la pantalla inicial."), color = VpMuted, fontSize = 12.sp)
                if (prefs.hasPin()) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { currentPin = it.filter(Char::isDigit).take(4) },
                        label = { Text(tr("PIN atual", "Current PIN", "PIN actual")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it.filter(Char::isDigit).take(4) },
                    label = { Text(if (prefs.hasPin()) tr("Novo PIN (4 números)", "New PIN (4 digits)", "Nuevo PIN (4 números)") else tr("Criar PIN (4 números)", "Create PIN (4 digits)", "Crear PIN (4 números)")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = {
                    notice = when {
                        newPin.length != 4 -> tr("O PIN deve ter 4 números.", "The PIN must have 4 digits.", "El PIN debe tener 4 números.")
                        prefs.hasPin() && !prefs.verifyPin(currentPin) -> tr("PIN atual incorreto.", "Current PIN is wrong.", "PIN actual incorrecto.")
                        prefs.setPin(newPin) -> {
                            newPin = ""; currentPin = ""; prefs.parentalEnabled = true
                            onProtectionChanged(true)
                            tr("PIN parental atualizado.", "Parental PIN updated.", "PIN parental actualizado.")
                        }
                        else -> tr("Não foi possível salvar o PIN.", "Could not save the PIN.", "No se pudo guardar el PIN.")
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(tr("Salvar PIN parental", "Save parental PIN", "Guardar PIN parental")) }
                if (notice.isNotBlank()) Text(notice, color = VpMuted, fontSize = 12.sp)
                HorizontalDivider()
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !refreshing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (refreshing) {
                        BrProLoadingRing(size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(tr("Atualizando catálogo...", "Updating catalog...", "Actualizando catálogo..."))
                    } else {
                        Text(tr("Atualizar catálogo agora", "Refresh catalog now", "Actualizar catálogo ahora"))
                    }
                }
                if (refreshing) BrProLoadingBar(Modifier.fillMaxWidth())
                if (!refreshing && refreshResult != null) {
                    Text(
                        refreshResult,
                        color = if (refreshFailed) Color(0xFFFF8A80) else Color(0xFF8CE99A),
                        fontSize = 12.sp
                    )
                }
                OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Sair da conta", "Sign out", "Cerrar sesión"))
                }
                // Versao uma vez so + aviso de reprodutor neutro discreto.
                Text(
                    tr("Versão", "Version", "Versión") + " " + BuildConfig.VERSION_NAME,
                    color = VpMuted, fontSize = 11.sp
                )
                Text(
                    tr(
                        "App apenas reprodutor de mídia neutro. Não fornecemos e nem hospedamos nenhum conteúdo.",
                        "Neutral media player app only. We do not provide or host any content.",
                        "Solo reproductor multimedia neutral. No proporcionamos ni alojamos contenido."
                    ),
                    color = VpMuted, fontSize = 10.sp
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Fechar", "Close", "Cerrar")) } }
    )

}

@Composable
private fun BrProCatalogError(message: String, onRetry: () -> Unit, onLogout: () -> Unit) {
    Column(Modifier.fillMaxSize().background(VpBg).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.brpro_logo_clean), "BR PRO",
            Modifier.width(240.dp).height(130.dp), contentScale = ContentScale.Fit)
        Spacer(Modifier.height(16.dp))
        Text("Não foi possível carregar o catálogo", color = Color.White,
            fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp)); Text(message, color = VpMuted)
        Spacer(Modifier.height(18.dp))
        Button(onClick = onRetry) { Text("Tentar novamente") }
        TextButton(onClick = onLogout) { Text("Trocar usuário") }
    }
}
