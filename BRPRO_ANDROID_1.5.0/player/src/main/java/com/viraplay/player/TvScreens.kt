package com.viraplay.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.viraplay.shared.ContentType
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class TvVodLoad(
    val categories: List<CategoryEntry>,
    val total: Int,
    val favorites: Int,
    val continueWatching: Int,
    val items: List<CatalogItem>
)

private object TvLiveSession {
    var categoryId: String = "ALL"
    var channelKey: String? = null
    var categoryIndex: Int = 0
    var categoryOffset: Int = 0
    var channelIndex: Int = 0
    var channelOffset: Int = 0
}

@Composable
fun TvShell(
    db: CatalogDb,
    repository: ContentRepository,
    section: MainSection,
    catalogVersion: Int,
    playbackVersion: Int,
    status: String,
    accessNotice: ExpiryInfo?,
    adultUnlocked: Boolean,
    showAdultCategories: Boolean,
    onRestrictedCategory: (() -> Unit) -> Unit,
    onSection: (MainSection) -> Unit,
    onOpen: (CatalogItem) -> Unit,
    onSupport: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onChanged: () -> Unit,
    refreshing: Boolean = false
) {
    var showContinue by remember { mutableStateOf(false) }

    if (section == MainSection.HOME && showContinue) {
        BackHandler { showContinue = false }
        TvContinue(
            db = db,
            version = catalogVersion + playbackVersion,
            adultUnlocked = adultUnlocked,
                showAdultCategories = showAdultCategories,
            onBack = { showContinue = false },
            onOpen = onOpen
        )
        return
    }

    if (section == MainSection.HOME) {
        TvHome(
            db = db,
            version = catalogVersion + playbackVersion,
            status = status,
            accessNotice = accessNotice,
            onSection = onSection,
            onContinue = { showContinue = true },
            onOpen = onOpen,
            onSupport = onSupport,
            onSettings = onSettings
        )
        return
    }

    BackHandler { onSection(MainSection.HOME) }

    Box(Modifier.fillMaxSize()) {
        PremiumBackdrop(Modifier.fillMaxSize(), imageAlpha = 0.18f)
        Column(
            Modifier.fillMaxSize()
        ) {
        TvTopNav(section, onSection, { onSection(MainSection.HOME) }, onSupport, onSettings, onRefresh, refreshing)
        when (section) {
            MainSection.LIVE -> TvLive(
                db = db,
                repository = repository,
                catalogVersion = catalogVersion,
                adultUnlocked = adultUnlocked,
                showAdultCategories = showAdultCategories,
                onRestrictedCategory = onRestrictedCategory,
                onOpen = onOpen,
                onChanged = onChanged
            )
            MainSection.MOVIES -> TvVod(
                db = db,
                type = ContentType.MOVIE,
                version = catalogVersion + playbackVersion,
                adultUnlocked = adultUnlocked,
                showAdultCategories = showAdultCategories,
                onRestrictedCategory = onRestrictedCategory,
                onOpen = onOpen,
                onChanged = onChanged
            )
            MainSection.SERIES -> TvVod(
                db = db,
                type = ContentType.SERIES,
                version = catalogVersion + playbackVersion,
                adultUnlocked = adultUnlocked,
                showAdultCategories = showAdultCategories,
                onRestrictedCategory = onRestrictedCategory,
                onOpen = onOpen,
                onChanged = onChanged
            )
            MainSection.FAVORITES -> TvFavorites(
                db = db,
                version = catalogVersion + playbackVersion,
                adultUnlocked = adultUnlocked,
                showAdultCategories = showAdultCategories,
                onOpen = onOpen,
                onChanged = onChanged
            )
            MainSection.HOME -> Unit
        }
        }
    }
}

@Composable
private fun TvHome(
    db: CatalogDb,
    version: Int,
    status: String,
    accessNotice: ExpiryInfo?,
    onSection: (MainSection) -> Unit,
    onContinue: () -> Unit,
    onOpen: (CatalogItem) -> Unit,
    onSupport: () -> Unit,
    onSettings: () -> Unit
) {
    // Fileiras da home no padrao Samsung final/Roku: titulos reais do
    // catalogo ja carregado, sem pedidos novos nem caixas de contagem.
    var movieRow by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var seriesRow by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var liveRow by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var featured by remember { mutableStateOf<CatalogItem?>(null) }
    var heroPool by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var heroIndex by remember { mutableIntStateOf(0) }
    var heroFocused by remember { mutableStateOf(false) }
    var continueItems by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    val firstFocus = remember { FocusRequester() }
    val homeContentFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(140)
        runCatching { firstFocus.requestFocus() }
    }

    LaunchedEffect(version) {
        withContext(Dispatchers.IO) {
            // Featured and recent content must not reveal protected titles or artwork.
            continueItems = db.continueWatching(30).filterNot(::isAdultContent).take(10)
            // Capas de destaque trocando no hero, como no Samsung final:
            // filmes e series com capa, adulto fora, ordem embaralhada.
            val movies = db.query(ContentType.MOVIE, limit = 120)
                .filter { !isAdultContent(it) && (!it.backdrop.isNullOrBlank() || !it.image.isNullOrBlank()) }
            val series = db.query(ContentType.SERIES, limit = 120)
                .filter { !isAdultContent(it) && (!it.backdrop.isNullOrBlank() || !it.image.isNullOrBlank()) }
            movieRow = movies.take(12)
            seriesRow = series.take(12)
            liveRow = db.query(ContentType.LIVE, limit = 60)
                .filterNot(::isAdultContent).take(12)
            heroPool = (movies.shuffled().take(6) + series.shuffled().take(4))
                .distinctBy { it.itemKey }
                .ifEmpty { continueItems.take(1) }
            heroIndex = 0
            featured = heroPool.firstOrNull() ?: continueItems.firstOrNull()
        }
    }

    // Troca sozinho a cada 6s, sem roubar foco; pausa com o foco no hero
    // e para ao sair da home (o efeito morre com a tela).
    LaunchedEffect(heroPool, heroFocused) {
        if (heroPool.size < 2 || heroFocused) return@LaunchedEffect
        while (true) {
            delay(6_000)
            heroIndex = (heroIndex + 1) % heroPool.size
            featured = heroPool[heroIndex]
        }
    }

    // TV 960x540dp: menu compacto para caber inteiro com o aviso de
    // vencimento (<=3 dias) sem cortar BR/EN; TV maior mantem o padrao.
    val compactRail = LocalConfiguration.current.screenHeightDp <= 600
    Row(
        Modifier
            .fillMaxSize()
            .background(VpBg)
    ) {
        // Menu lateral: pensado para controle remoto e inspirado no mockup aprovado.
        Column(
            Modifier
                .width(225.dp)
                .fillMaxHeight()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF02040A), Color(0xFF07020A), Color(0xFF001225))
                    )
                )
                .padding(horizontal = 24.dp, vertical = if (compactRail) 14.dp else 20.dp)
        ) {
            BrandWordmark(large = false)
            Spacer(Modifier.height(if (compactRail) 10.dp else 18.dp))

            TvSideRailButton(compactRail, tr("Início", "Home", "Inicio"), Icons.Filled.Home, true, Modifier.focusRequester(firstFocus)) { runCatching { homeContentFocus.requestFocus() } }
            TvSideRailButton(compactRail, tr("Ao vivo", "Live TV", "TV en vivo"), Icons.Filled.LiveTv, false) { onSection(MainSection.LIVE) }
            TvSideRailButton(compactRail, tr("Filmes", "Movies", "Películas"), Icons.Filled.Movie, false) { onSection(MainSection.MOVIES) }
            TvSideRailButton(compactRail, tr("Séries", "Series", "Series"), Icons.Filled.VideoLibrary, false) { onSection(MainSection.SERIES) }
            TvSideRailButton(compactRail, tr("Favoritos", "Favorites", "Favoritos"), Icons.Filled.Favorite, false) { onSection(MainSection.FAVORITES) }
            TvSideRailButton(compactRail, tr("Continuar", "Continue", "Continuar"), Icons.Filled.History, false) { onContinue() }
            // Configuracoes agrupada com o menu (sem buraco), igual
            // Samsung/Roku; o respiro fica so antes do rodape.
            TvSideRailButton(compactRail, tr("Configurações", "Settings", "Configuración"), Icons.Filled.Settings, false) { onSettings() }

            Spacer(Modifier.weight(1f))
            // Vencimento embaixo do menu so faltando 3 dias ou menos,
            // no dia (amarelo) ou vencido (vermelho); antes disso, nada.
            accessNotice?.let { expiry ->
                Surface(
                    color = if (expiry.expired) Color(0xFFFF3045).copy(alpha = .18f) else Color(0xFFFFC107).copy(alpha = .16f),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (expiry.expired) Color(0xFFFF3045) else Color(0xFFFFC107)
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        expiry.warningText?.let { warning ->
                            Text(warning, color = if (expiry.expired) Color(0xFFFF8A80) else Color(0xFFFFD54F), fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
                            Spacer(Modifier.height(3.dp))
                        }
                        Text(
                            expiry.fixedText,
                            color = if (expiry.expired) Color(0xFFFFCDD2) else Color(0xFFFFE082),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Sem BR/EN na home (idioma so nas Configuracoes, pedido
            // do usuario: Play Store Brasil). So a versao discreta.
            Text(
                "BR PRO ${BuildConfig.VERSION_NAME}",
                color = VpMuted,
                fontSize = 9.sp
            )
        }

        // Hero menor + fileiras rolando na vertical, igual Samsung/Roku:
        // foco desce hero -> Continuar -> Filmes -> Series -> TV ao Vivo
        // e volta ao menu pela esquerda, sem prender.
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 24.dp, end = 28.dp, top = 18.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
          item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(tr("Bem-vindo ao BR PRO", "Welcome to BR PRO", "Bienvenido a BR PRO"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    Text(status, color = VpMuted, fontSize = 10.sp, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Ajustes", tint = Color.White) }
            }
          }
          item {
            // Hero de destaque menor (padrao Samsung 270/1080, Roku
            // 180/720), backdrop real trocando a cada 6s.
            // Caixa do destaque nao e o foco: quem recebe foco e o
            // botao Assistir, inteiro visivel (antes cortava embaixo).
            Surface(
                color = Color(0xFF071320),
                border = androidx.compose.foundation.BorderStroke(1.dp, VpBorderSoft),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(168.dp)
            ) {
                Box(Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = featured?.backdrop ?: featured?.image,
                        contentDescription = featured?.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFF04101F).copy(alpha = .98f),
                                    Color(0xFF07152A).copy(alpha = .80f),
                                    Color.Transparent
                                )
                            )
                        )
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xFF030817).copy(alpha = .85f))
                            )
                        )
                    )

                    Column(
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 28.dp, end = 18.dp)
                            .fillMaxWidth(.54f)
                    ) {
                        Surface(
                            color = Color(0xFFF01829),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                if (featured?.type == ContentType.LIVE) tr("AO VIVO", "LIVE", "EN VIVO") else tr("DESTAQUE BR PRO", "BR PRO HIGHLIGHT", "DESTACADO BR PRO"),
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(
                            featured?.name ?: tr("Seu conteúdo em uma experiência premium", "Your content in a premium experience", "Tu contenido en una experiencia premium"),
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            tr("Filmes • Séries • TV ao Vivo", "Movies • Series • Live TV", "Películas • Series • TV en vivo"),
                            color = Color(0xFFA9B7CC), fontSize = 11.sp,
                            modifier = Modifier.padding(top = 5.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(color = Color(0xFFF3152B), shape = RoundedCornerShape(9.dp)) {
                                Row(
                                    Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Assistir agora", "Watch now", "Ver ahora"), color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                            Surface(
                                color = Color(0xFF111925),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF6C7B90)),
                                shape = RoundedCornerShape(9.dp)
                            ) {
                                Text(
                                    featured?.categoryName ?: "BR PRO",
                                    color = Color.White.copy(alpha = .88f),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

          }
          if (continueItems.isNotEmpty()) item {
            TvHomeRow(
                title = tr("Continuar assistindo", "Continue watching", "Seguir viendo"),
                items = continueItems.take(10),
                landscape = true,
                onSeeAll = onContinue,
                onOpen = onOpen
            )
          }
          if (movieRow.isNotEmpty()) item {
            TvHomeRow(
                title = tr("Filmes em alta", "Trending movies", "Películas destacadas"),
                items = movieRow,
                landscape = false,
                onSeeAll = { onSection(MainSection.MOVIES) },
                onOpen = onOpen
            )
          }
          if (seriesRow.isNotEmpty()) item {
            TvHomeRow(
                title = tr("Séries em destaque", "Featured series", "Series destacadas"),
                items = seriesRow,
                landscape = false,
                onSeeAll = { onSection(MainSection.SERIES) },
                onOpen = onOpen
            )
          }
          if (liveRow.isNotEmpty()) item {
            TvHomeRow(
                title = tr("TV ao Vivo", "Live TV", "TV en vivo"),
                items = liveRow,
                landscape = true,
                onSeeAll = { onSection(MainSection.LIVE) },
                onOpen = onOpen
            )
          }
        }
    }
}

@Composable
private fun TvHomeRow(
    title: String,
    items: List<CatalogItem>,
    landscape: Boolean,
    onSeeAll: () -> Unit,
    onOpen: (CatalogItem) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(18.dp).background(Color(0xFFFF3045), RoundedCornerShape(3.dp)))
            Spacer(Modifier.width(9.dp))
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            FocusTile(onClick = onSeeAll) {
                Text(
                    tr("Ver todos ›", "See all ›", "Ver todos ›"),
                    color = VpMuted, fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().height(if (landscape) 92.dp else 112.dp)
        ) {
            items(items, key = { it.itemKey }) { item ->
                if (landscape) {
                    TvLandscapeCard(item = item, onClick = { onOpen(item) })
                } else {
                    TvPosterCard(item = item, onClick = { onOpen(item) })
                }
            }
        }
    }
}

@Composable
private fun TvPosterCard(item: CatalogItem, onClick: () -> Unit) {
    FocusTile(onClick = onClick, modifier = Modifier.width(76.dp).fillMaxHeight()) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = item.image ?: item.backdrop,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .92f)))
                )
            )
            Text(
                item.name,
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 9.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
            )
        }
    }
}

@Composable
private fun TvSideRailButton(
    compact: Boolean,
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FocusTile(onClick = onClick, modifier = modifier.fillMaxWidth().height(if (compact) 42.dp else 52.dp)) {
        Row(
            Modifier
                .fillMaxSize()
                .background(
                    if (selected) Brush.horizontalGradient(listOf(Color(0xFFEF152B), Color(0xFF7A0015)))
                    else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, label, tint = if (selected) Color.White else VpMuted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(label, color = if (selected) Color.White else Color(0xFFE8EDF5), fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(if (compact) 4.dp else 7.dp))
}

@Composable
private fun TvLandscapeCard(item: CatalogItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusTile(onClick = onClick, modifier = modifier.width(164.dp).fillMaxHeight()) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = item.backdrop ?: item.image,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .92f)))
                )
            )
            if (item.type == ContentType.LIVE) {
                Surface(
                    color = Color(0xFFF01429), shape = RoundedCornerShape(5.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                ) {
                    Text(tr("AO VIVO", "LIVE", "EN VIVO"), color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Text(item.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (item.type == ContentType.LIVE) "Ao vivo" else item.categoryName,
                    color = VpCyan,
                    fontSize = 8.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TvContinue(
    db: CatalogDb,
    version: Int,
    adultUnlocked: Boolean,
    showAdultCategories: Boolean = false,
    onBack: () -> Unit,
    onOpen: (CatalogItem) -> Unit
) {
    var list by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }

    LaunchedEffect(version, adultUnlocked) {
        list = withContext(Dispatchers.IO) {
            db.continueWatching(100).filterNot(::isAdultContent)
        }
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text(tr("Voltar", "Back", "Volver")) }
            Spacer(Modifier.width(14.dp))
            Text(
                tr("Continuar assistindo", "Continue watching", "Seguir viendo"),
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.height(16.dp))

        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("Nada em andamento.", "Nothing in progress.", "Nada en curso."), color = VpMuted)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(list, key = { it.itemKey }) { item ->
                    PosterCard(item, 170.dp, { onOpen(item) }, favoriteFocusable = false)
                }
            }
        }
    }
}

@Composable
private fun TvTopNav(
    section: MainSection,
    onSection: (MainSection) -> Unit,
    onHome: () -> Unit,
    onSupport: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    refreshing: Boolean = false
) {
    Surface(
        color = VpBg,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandWordmark()
            Spacer(Modifier.width(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvNavChip(tr("Início", "Home", "Inicio"), section == MainSection.HOME, onHome)
                TvNavChip(tr("Ao vivo", "Live TV", "TV en vivo"), section == MainSection.LIVE) { onSection(MainSection.LIVE) }
                TvNavChip(tr("Filmes", "Movies", "Películas"), section == MainSection.MOVIES) { onSection(MainSection.MOVIES) }
                TvNavChip(tr("Séries", "Series", "Series"), section == MainSection.SERIES) { onSection(MainSection.SERIES) }
                TvNavChip(tr("Favoritos", "Favorites", "Favoritos"), section == MainSection.FAVORITES) { onSection(MainSection.FAVORITES) }
            }
            Spacer(Modifier.weight(1f))
            TvNavChip(
                if (refreshing) tr("Atualizando...", "Updating...", "Actualizando...")
                else tr("Atualizar", "Refresh", "Actualizar"),
                false,
                if (refreshing) ({}) else onRefresh
            )
            Spacer(Modifier.width(5.dp))
            TvNavChip(tr("Ajustes", "Settings", "Ajustes"), false, onSettings)
            Spacer(Modifier.width(5.dp))
            TvNavChip(tr("Suporte", "Support", "Soporte"), false, onSupport)
        }
    }
}

@Composable
private fun TvNavChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FocusTile(
        onClick = onClick,
        modifier = Modifier.height(40.dp).widthIn(min = 78.dp, max = 114.dp)
    ) {
        Box(
            Modifier.fillMaxSize().background(
                // Selecionado discreto (vermelho escuro), foco real e
                // o anel branco: nao confundir os dois marcadores.
                if (selected) Brush.horizontalGradient(listOf(Color(0xFF4A0A14), Color(0xFF6E0E1B)))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                color = if (selected) Color(0xFFFF8A94) else Color.White.copy(alpha = .72f),
                fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun TvLive(
    db: CatalogDb,
    repository: ContentRepository,
    catalogVersion: Int,
    adultUnlocked: Boolean,
    showAdultCategories: Boolean = false,
    onRestrictedCategory: (() -> Unit) -> Unit,
    onOpen: (CatalogItem) -> Unit,
    onChanged: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { PlaybackPreferences(context) }

    var categories by remember { mutableStateOf<List<CategoryEntry>>(emptyList()) }
    var selectedCategory by remember {
        mutableStateOf(TvLiveSession.categoryId.takeUnless { saved ->
            db.categories(ContentType.LIVE).any { it.id == saved && isAdultCategory(it.name) }
        } ?: "ALL")
    }
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var rawItems by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var selected by remember { mutableStateOf<CatalogItem?>(null) }
    var previewed by remember { mutableStateOf<CatalogItem?>(null) }
    var epg by remember { mutableStateOf<List<EpgProgram>>(emptyList()) }
    var epgLoading by remember { mutableStateOf(false) }
    var totalCount by remember { mutableIntStateOf(db.count(ContentType.LIVE)) }
    var limit by remember(selectedCategory, search) { mutableIntStateOf(700) }
    val categoryListState = rememberLazyListState(TvLiveSession.categoryIndex, TvLiveSession.categoryOffset)
    val selectedCategoryFocus = remember { FocusRequester() }
    // Foco inicial dentro da tela e retido ao trocar de categoria:
    // sem isso o foco perdido caia na aba de cima (Inicio).
    LaunchedEffect(selectedCategory) {
        delay(90)
        runCatching { selectedCategoryFocus.requestFocus() }
    }
    val channelListState = rememberLazyListState(TvLiveSession.channelIndex, TvLiveSession.channelOffset)

    LaunchedEffect(categoryListState) {
        snapshotFlow { categoryListState.firstVisibleItemIndex to categoryListState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                TvLiveSession.categoryIndex = index
                TvLiveSession.categoryOffset = offset
            }
    }
    LaunchedEffect(channelListState) {
        snapshotFlow { channelListState.firstVisibleItemIndex to channelListState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                TvLiveSession.channelIndex = index
                TvLiveSession.channelOffset = offset
            }
    }

    LaunchedEffect(selectedCategory, search, limit, catalogVersion, adultUnlocked, prefs.groupChannels) {
        val result = withContext(Dispatchers.IO) {
            val cats = db.categories(ContentType.LIVE)
                .filter { !isAdultCategory(it.name) || showAdultCategories }
            val total = db.count(ContentType.LIVE)
            val items = db.query(
                type = ContentType.LIVE,
                categoryId = selectedCategory,
                search = search,
                limit = limit
            ).filter { item ->
                !isAdultContent(item) || (!BuildConfig.PLAY_STORE_BUILD && (adultUnlocked || !prefs.parentalEnabled) &&
                    selectedCategory != "ALL" && isAdultCategory(item.categoryName))
            }
            Triple(cats, total, items)
        }

        categories = result.first
        totalCount = result.second
        rawItems = result.third

        val shown = if (prefs.groupChannels) groupLiveItems(rawItems) else rawItems
        val saved = TvLiveSession.channelKey?.let { key -> shown.firstOrNull { it.itemKey == key } }
        if (saved != null) {
            selected = saved
        } else if (selected == null || shown.none { it.itemKey == selected?.itemKey }) {
            selected = shown.firstOrNull()
            previewed = null
        }
    }

    val displayItems = remember(rawItems, prefs.groupChannels, catalogVersion) {
        if (prefs.groupChannels) groupLiveItems(rawItems) else rawItems
    }

    LaunchedEffect(displayItems, selectedCategory) {
        val savedKey = TvLiveSession.channelKey
        val index = if (savedKey == null) -1 else displayItems.indexOfFirst { it.itemKey == savedKey }
        if (index >= 0) {
            selected = displayItems[index]
            runCatching { channelListState.scrollToItem(index, TvLiveSession.channelOffset) }
        }
    }

    LaunchedEffect(selected?.itemKey) {
        val item = selected ?: run {
            epg = emptyList()
            epgLoading = false
            return@LaunchedEffect
        }

        epgLoading = true
        delay(350)
        epg = withContext(Dispatchers.IO) { repository.epg(item) }
        epgLoading = false
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Column(Modifier.width(245.dp).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Categorias", "Categories", "Categorías"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { searchOpen = !searchOpen }) {
                    Icon(
                        if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                        tr("Pesquisar", "Search", "Buscar"),
                        tint = VpMuted
                    )
                }
            }

            if (searchOpen) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text(tr("Pesquisar", "Search", "Buscar")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(state = categoryListState, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item {
                    CategoryButton(tr("Todos", "All", "Todos"), totalCount, selectedCategory == "ALL",
                        modifier = if (selectedCategory == "ALL") Modifier.focusRequester(selectedCategoryFocus) else Modifier) {
                        selectedCategory = "ALL"
                        TvLiveSession.categoryId = "ALL"
                        TvLiveSession.channelKey = null
                        TvLiveSession.channelIndex = 0
                        TvLiveSession.channelOffset = 0
                    }
                }
                items(categories, key = { it.id }) { c ->
                    CategoryButton(if (isAdultCategory(c.name)) "🔒 ${c.name}" else c.name, c.count, selectedCategory == c.id,
                        modifier = if (selectedCategory == c.id) Modifier.focusRequester(selectedCategoryFocus) else Modifier) {
                        val select = {
                            selectedCategory = c.id
                            TvLiveSession.categoryId = c.id
                            TvLiveSession.channelKey = null
                            TvLiveSession.channelIndex = 0
                            TvLiveSession.channelOffset = 0
                        }
                        if (isAdultCategory(c.name)) onRestrictedCategory(select) else select()
                    }
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        LazyColumn(
            state = channelListState,
            modifier = Modifier.weight(1.08f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(displayItems, key = { it.itemKey }) { item ->
                LiveRow(
                    item = item,
                    selected = selected?.itemKey == item.itemKey,
                    onClick = {
                        selected = item
                        TvLiveSession.channelKey = item.itemKey
                        if (previewed?.itemKey == item.itemKey) {
                            onOpen(item)
                        } else {
                            previewed = item
                        }
                    },
                    onFavorite = {
                        db.toggleFavorite(item.itemKey)
                        onChanged()
                    },
                    onFocused = { selected = item; TvLiveSession.channelKey = item.itemKey },
                    favoriteFocusable = false
                )
            }

            if (rawItems.size >= limit) {
                item {
                    OutlinedButton(
                        onClick = { limit += 700 },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(tr("Carregar mais canais", "Load more channels", "Cargar más canales"))
                    }
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        TvLivePreview(
            db = db,
            item = selected,
            previewItem = previewed,
            epg = epg,
            epgLoading = epgLoading,
            modifier = Modifier.weight(1.02f).fillMaxHeight(),
            onPlay = { selected?.let(onOpen) },
            onFavorite = {
                selected?.let {
                    db.toggleFavorite(it.itemKey)
                    onChanged()
                }
            }
        )
    }
}

@Composable
private fun CategoryButton(
    name: String,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FocusTile(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    // Selecionada discreta; foco real = anel branco.
                    if (selected) Brush.horizontalGradient(listOf(Color(0xFF4A0A14), Color(0xFF6E0E1B)))
                    else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(if (selected) Color(0xFFFF3045) else VpCyan, RoundedCornerShape(50))
            )
            Spacer(Modifier.width(9.dp))
            Text(
                name,
                color = Color.White,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                color = if (selected) Color.White.copy(alpha = .13f) else Color.Black.copy(alpha = .16f),
                shape = RoundedCornerShape(50)
            ) {
                Text(count.toString(), color = if (selected) Color.White else VpMuted, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
            }
        }
    }
}

@Composable
private fun TvLivePreview(
    db: CatalogDb,
    item: CatalogItem?,
    previewItem: CatalogItem?,
    epg: List<EpgProgram>,
    epgLoading: Boolean,
    modifier: Modifier,
    onPlay: () -> Unit,
    onFavorite: () -> Unit
) {
    var labels by remember(item?.itemKey) {
        mutableStateOf(item?.let { listOf(qualityLabel(it.name)) } ?: emptyList())
    }

    LaunchedEffect(item?.itemKey) {
        val current = item ?: return@LaunchedEffect
        delay(900)
        labels = withContext(Dispatchers.IO) {
            db.liveVariants(current)
                .map { qualityLabel(it.name) }
                .distinct()
                .sortedByDescending(::qualityRank)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF07111E)),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2A405C)),
        modifier = modifier
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            if (item == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(tr("Selecione um canal", "Select a channel", "Selecciona un canal"), color = VpMuted)
                }
                return@Column
            }

            if (previewItem?.itemKey == item.itemKey) {
                LivePreviewPlayer(item, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    // Placeholder limpo: logo do canal contida e discreta,
                    // instrucao em faixa escura embaixo (sem texto sobreposto).
                    if (!item.image.isNullOrBlank()) {
                        AsyncImage(
                            model = item.image,
                            contentDescription = item.name,
                            contentScale = ContentScale.Fit,
                            alpha = .38f,
                            modifier = Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 34.dp)
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = .72f))
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(tr("Prévia do canal", "Channel preview", "Vista previa del canal"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            tr("OK: iniciar prévia com som • OK novamente: tela cheia", "OK: start preview with sound • OK again: fullscreen", "OK: iniciar vista previa con sonido • OK de nuevo: pantalla completa"),
                            color = VpMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            Text(
                channelBaseName(item.name),
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Text(item.categoryName, color = VpMuted, fontSize = 10.sp)

            if (labels.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    items(labels) { q ->
                        SuggestionChip(
                            onClick = {},
                            label = { Text(q, fontSize = 9.sp, color = Color.White) },
                            colors = SuggestionChipDefaults.suggestionChipColors(containerColor = Color(0xFF0A1421)),
                            border = SuggestionChipDefaults.suggestionChipBorder(enabled = true, borderColor = Color(0xFF496079))
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3152B), contentColor = Color.White),
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(tr("Assistir", "Watch", "Ver"), fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onFavorite,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF496079)),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Text(if (item.favorite) tr("Favorito", "Favorite", "Favorito") else "+ " + tr("Favorito", "Favorite", "Favorito"))
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(tr("Programação", "Programming", "Programación"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.height(5.dp))

            if (epgLoading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrProLoadingRing(size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Carregando programação...", "Loading programming...", "Cargando programación..."), color = VpMuted, fontSize = 11.sp)
                }
            } else if (epg.isEmpty()) {
                Text(
                    tr("EPG não fornecido pelo servidor para este canal.", "No guide provided by the server for this channel.", "Guía no proporcionada por el servidor para este canal."),
                    color = VpMuted,
                    fontSize = 11.sp
                )
            } else {
                val nowIndex = epgNowIndex(
                    epg.map { it.start.toLongOrNull() },
                    epg.map { it.end.toLongOrNull() },
                    System.currentTimeMillis() / 1000L
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(epg.withIndex().toList(), key = { it.index }) { (index, program) ->
                        Surface(
                            color = if (index == nowIndex) {
                                VpCyan.copy(alpha = 0.16f)
                            } else {
                                Color(0xFF0B1523)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(9.dp)) {
                                Text(
                                    (if (index == nowIndex) tr("AGORA • ", "NOW • ", "AHORA • ") else "") + program.title,
                                    color = if (index < nowIndex) VpMuted else Color.White,
                                    fontWeight = if (index == nowIndex) FontWeight.Bold else FontWeight.SemiBold,
                                    fontSize = 11.sp
                                )
                                if (program.start.isNotBlank()) {
                                    Text(
                                        "${shortClock(program.start)} - ${shortClock(program.end)}",
                                        color = VpGold,
                                        fontSize = 10.sp
                                    )
                                }
                                if (program.description.isNotBlank()) {
                                    Text(
                                        program.description,
                                        color = VpMuted,
                                        fontSize = 9.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvVod(
    db: CatalogDb,
    type: ContentType,
    version: Int,
    adultUnlocked: Boolean,
    showAdultCategories: Boolean = false,
    onRestrictedCategory: (() -> Unit) -> Unit,
    onOpen: (CatalogItem) -> Unit,
    onChanged: () -> Unit
) {
    var categories by remember { mutableStateOf<List<CategoryEntry>>(emptyList()) }
    var selection by remember { mutableStateOf("ALL") }
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var limit by remember(selection, search) { mutableIntStateOf(180) }
    var totalCount by remember { mutableIntStateOf(db.count(type)) }
    var favoriteCount by remember { mutableIntStateOf(0) }
    val selectedCategoryFocus = remember { FocusRequester() }
    LaunchedEffect(selection) {
        delay(90)
        runCatching { selectedCategoryFocus.requestFocus() }
    }
    var continueCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(type, selection, search, limit, version, adultUnlocked) {
        val result = withContext(Dispatchers.IO) {
            val cats = db.categories(type).filter { !isAdultCategory(it.name) || showAdultCategories }
            val total = db.count(type)
            val favCount = db.favorites(limit = 1500)
                .count { it.type == type && (adultUnlocked || !isAdultContent(it)) }
            val contCount = db.continueWatching(100).count {
                val correctType =
                    if (type == ContentType.MOVIE) it.type == ContentType.MOVIE
                    else it.type == ContentType.EPISODE
                correctType && (adultUnlocked || !isAdultContent(it))
            }
            val loaded = when (selection) {
                "FAVORITES" -> db.favorites(search, 800).filter { it.type == type }
                "CONTINUE" -> db.continueWatching(100).filter {
                    if (type == ContentType.MOVIE) it.type == ContentType.MOVIE
                    else it.type == ContentType.EPISODE
                }
                else -> db.query(type, selection, search, limit)
            }.filter { item ->
                !isAdultContent(item) || (!BuildConfig.PLAY_STORE_BUILD && adultUnlocked &&
                    selection != "ALL" && selection != "FAVORITES" && selection != "CONTINUE" &&
                    isAdultCategory(item.categoryName))
            }

            TvVodLoad(
                categories = cats,
                total = total,
                favorites = favCount,
                continueWatching = contCount,
                items = loaded
            )
        }

        categories = result.categories
        totalCount = result.total
        favoriteCount = result.favorites
        continueCount = result.continueWatching
        list = result.items
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Column(Modifier.width(285.dp).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (type == ContentType.MOVIE) tr("Filmes", "Movies", "Películas") else tr("Séries", "Series", "Series"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { searchOpen = !searchOpen }) {
                    Icon(
                        if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                        tr("Pesquisar", "Search", "Buscar"),
                        tint = VpMuted
                    )
                }
            }

            if (searchOpen) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text(tr("Pesquisar", "Search", "Buscar")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item {
                    CategoryButton(tr("Favoritos", "Favorites", "Favoritos"), favoriteCount, selection == "FAVORITES",
                        modifier = if (selection == "FAVORITES") Modifier.focusRequester(selectedCategoryFocus) else Modifier) {
                        selection = "FAVORITES"
                    }
                }
                item {
                    CategoryButton(tr("Continuar assistindo", "Continue watching", "Seguir viendo"), continueCount, selection == "CONTINUE",
                        modifier = if (selection == "CONTINUE") Modifier.focusRequester(selectedCategoryFocus) else Modifier) {
                        selection = "CONTINUE"
                    }
                }
                item {
                    CategoryButton(tr("Todos", "All", "Todos"), totalCount, selection == "ALL",
                        modifier = if (selection == "ALL") Modifier.focusRequester(selectedCategoryFocus) else Modifier) {
                        selection = "ALL"
                    }
                }
                items(categories, key = { it.id }) { c ->
                    CategoryButton(if (isAdultCategory(c.name)) "🔒 ${c.name}" else c.name, c.count, selection == c.id,
                        modifier = if (selection == c.id) Modifier.focusRequester(selectedCategoryFocus) else Modifier) {
                        val select = { selection = c.id }
                        if (isAdultCategory(c.name)) onRestrictedCategory(select) else select()
                    }
                }
            }
        }

        Spacer(Modifier.width(14.dp))

        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BrProLoadingRing(size = 64.dp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(list, key = { it.itemKey }) { item ->
                    PosterCard(
                        item = item,
                        width = 180.dp,
                        onClick = { onOpen(item) },
                        onFavorite = if (item.type == ContentType.EPISODE) null else {
                            { db.toggleFavorite(item.itemKey); onChanged() }
                        },
                        favoriteFocusable = false
                    )
                }

                if (
                    selection != "FAVORITES" &&
                    selection != "CONTINUE" &&
                    list.size >= limit
                ) {
                    item(span = { GridItemSpan(5) }) {
                        OutlinedButton(
                            onClick = { limit += 180 },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(tr("Carregar mais", "Load more", "Cargar más"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvFavorites(
    db: CatalogDb,
    version: Int,
    adultUnlocked: Boolean,
    showAdultCategories: Boolean = false,
    onOpen: (CatalogItem) -> Unit,
    onChanged: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }

    LaunchedEffect(search, version, adultUnlocked) {
        list = withContext(Dispatchers.IO) {
            db.favorites(search, 1000).filter { adultUnlocked || !isAdultContent(it) }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Favoritos", "Favorites", "Favoritos"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { searchOpen = !searchOpen }) {
                Icon(
                    if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                    "Pesquisar",
                    tint = VpCyan
                )
            }
        }

        if (searchOpen) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text(tr("Pesquisar favoritos", "Search favorites", "Buscar favoritos")) },
                singleLine = true,
                modifier = Modifier.width(420.dp)
            )
            Spacer(Modifier.height(12.dp))
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(list, key = { it.itemKey }) { item ->
                PosterCard(
                    item = item,
                    width = 170.dp,
                    onClick = { onOpen(item) },
                    onFavorite = {
                        db.toggleFavorite(item.itemKey)
                        onChanged()
                    },
                    favoriteFocusable = false
                )
            }
        }
    }
}

private fun shortClock(value: String): String {
    val v = value.trim()
    val epoch = v.toLongOrNull()
    if (epoch != null && epoch > 1_000_000_000L) {
        return java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
            .format(java.util.Date(epoch * 1000L))
    }
    val time = if (v.contains(' ')) v.substringAfterLast(' ') else v
    return if (time.length >= 5) time.take(5) else time
}
