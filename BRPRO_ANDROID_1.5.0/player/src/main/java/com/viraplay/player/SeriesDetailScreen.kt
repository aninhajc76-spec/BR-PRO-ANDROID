package com.viraplay.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SeriesDetailScreen(
    parent: CatalogItem,
    db: CatalogDb,
    repository: ContentRepository,
    isTv: Boolean,
    onBack: () -> Unit,
    onPlay: (CatalogItem) -> Unit,
    onChanged: () -> Unit
) {
    BackHandler(onBack = onBack)

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var episodes by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var selectedSeason by remember { mutableStateOf<Int?>(null) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var isFavorite by remember { mutableStateOf(parent.favorite) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(parent.itemKey, refreshToken) {
        loading = true
        error = null
        try {
            episodes = withContext(Dispatchers.IO) {
                repository.episodes(parent, force = refreshToken > 0)
            }
            if (selectedSeason == null) {
                selectedSeason = episodes.mapNotNull { it.season }.minOrNull() ?: 1
            }
        } catch (e: Throwable) {
            error = (e.message ?: "Não foi possível carregar os episódios").take(120)
            episodes = withContext(Dispatchers.IO) { db.episodes(parent) }
        } finally {
            loading = false
        }
    }

    val seasons = episodes.mapNotNull { it.season }.distinct().sorted()
    val visibleEpisodes = if (seasons.isEmpty()) episodes else episodes.filter { (it.season ?: 1) == selectedSeason }
    val continueEpisode = episodes
        .filter { it.progressMs > 30_000L && !it.watched }
        .maxByOrNull { it.progressMs }

    Surface(color = VpBg, modifier = Modifier.fillMaxSize()) {
        if (isTv) {
            // Padrao Samsung final/Roku: banner horizontal no topo
            // (capa + tag SERIE + titulo + sinopse), temporadas entre
            // o banner e os episodios, episodios em grade de 2 colunas.
            Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 14.dp)) {
                SeriesBanner(
                    parent = parent,
                    continueEpisode = continueEpisode,
                    isFavorite = isFavorite,
                    onBack = onBack,
                    onContinue = { continueEpisode?.let(onPlay) },
                    onFavorite = {
                        scope.launch {
                            isFavorite = withContext(Dispatchers.IO) { db.toggleFavorite(parent.itemKey) }
                            onChanged()
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
                EpisodesPane(
                    loading = loading,
                    error = error,
                    seasons = seasons,
                    selectedSeason = selectedSeason,
                    onSeason = { selectedSeason = it },
                    episodes = visibleEpisodes,
                    parentImage = parent.image ?: parent.backdrop,
                    onPlay = onPlay,
                    onRetry = { refreshToken += 1 },
                    grid = true,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF496079)), shape = RoundedCornerShape(9.dp), onClick = onBack) { Text(tr("Voltar", "Back", "Volver")) }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        parent.name,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    AsyncImage(
                        model = parent.image,
                        contentDescription = parent.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(84.dp).aspectRatio(0.68f)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        parent.rating?.let { Text(tr("Nota", "Rating", "Nota") + " $it", color = VpCyan, fontSize = 12.sp) }
                        Text(
                            parent.plot.orEmpty().ifBlank { "Série disponível na sua lista." },
                            color = VpMuted,
                            fontSize = 12.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        continueEpisode?.let { episode ->
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3152B), contentColor = Color.White), shape = RoundedCornerShape(9.dp), onClick = { onPlay(episode) },
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                            ) {
                                Text(tr("Continuar", "Continue", "Continuar") + " T${episode.season ?: 1} E${episode.episode ?: 1}")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                EpisodesPane(
                    loading = loading,
                    error = error,
                    seasons = seasons,
                    selectedSeason = selectedSeason,
                    onSeason = { selectedSeason = it },
                    episodes = visibleEpisodes,
                    parentImage = parent.image ?: parent.backdrop,
                    onPlay = onPlay,
                    onRetry = { refreshToken += 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SeriesBanner(
    parent: CatalogItem,
    continueEpisode: CatalogItem?,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onFavorite: () -> Unit
) {
    Column {
        OutlinedButton(colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF496079)), shape = RoundedCornerShape(9.dp), onClick = onBack) {
            Text("‹ " + tr("Voltar às séries", "Back to series", "Volver a series"))
        }
        Spacer(Modifier.height(8.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF091221)),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF36547B)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                AsyncImage(
                    model = parent.image,
                    contentDescription = parent.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(52.dp).height(76.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Surface(color = Color(0xFFFF3045).copy(alpha = .14f), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF3045)), shape = RoundedCornerShape(50)) {
                        Text(tr("SÉRIE", "SERIES", "SERIE"), color = Color(0xFFFF7586), fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp))
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(parent.name, color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    parent.rating?.let { Text(tr("Nota", "Rating", "Nota") + " $it", color = VpCyan, fontSize = 11.sp) }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        parent.plot.orEmpty().ifBlank { tr("Selecione uma temporada e depois escolha o episódio que deseja assistir.", "Select a season and then choose the episode you want to watch.", "Selecciona una temporada y luego elige el episodio que quieres ver.") },
                        color = VpMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        continueEpisode?.let { episode ->
                            Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3152B), contentColor = Color.White), shape = RoundedCornerShape(9.dp), onClick = onContinue) {
                                Text(tr("Continuar", "Continue", "Continuar") + " T${episode.season ?: 1} E${episode.episode ?: 1}")
                            }
                        }
                        OutlinedButton(colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF36547B)), shape = RoundedCornerShape(9.dp), onClick = onFavorite) {
                            Text(if (isFavorite) "★ " + tr("Remover dos favoritos", "Remove from favorites", "Quitar de favoritos") else "☆ " + tr("Adicionar aos favoritos", "Add to favorites", "Añadir a favoritos"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodesPane(
    loading: Boolean,
    error: String?,
    seasons: List<Int>,
    selectedSeason: Int?,
    onSeason: (Int) -> Unit,
    episodes: List<CatalogItem>,
    parentImage: String? = null,
    onPlay: (CatalogItem) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
    grid: Boolean = false
) {
    val seasonFocus = remember { FocusRequester() }
    // Foco fica na temporada pressionada: antes o botao trocava de
    // tipo (Button<->OutlinedButton) ao selecionar, o no focado
    // sumia e o foco fugia para o Voltar no topo.
    LaunchedEffect(selectedSeason, loading) {
        if (!loading && selectedSeason != null) {
            delay(90)
            runCatching { seasonFocus.requestFocus() }
        }
    }
    Column(modifier) {
        if (seasons.isNotEmpty()) {
            if (grid) {
                Text(tr("TEMPORADAS", "SEASONS", "TEMPORADAS"), color = Color(0xFF9CBAD6), fontSize = 10.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(6.dp))
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons) { season ->
                    val selected = season == selectedSeason
                    Button(
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected) Color(0xFF6E0E1B) else Color(0xFF0A1421),
                            contentColor = if (selected) Color(0xFFFF8A94) else Color.White
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Color(0xFFFF3045) else Color(0xFF496079)),
                        shape = RoundedCornerShape(9.dp),
                        onClick = { onSeason(season) },
                        modifier = if (selected) Modifier.focusRequester(seasonFocus) else Modifier
                    ) { Text(tr("Temporada", "Season", "Temporada") + " $season") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // Carregamento novo Samsung/Roku ao buscar episodios.
                    BrProLoadingRing(size = 64.dp)
                    Spacer(Modifier.height(14.dp))
                    BrProLoadingBar(Modifier.width(180.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(tr("Carregando episódios...", "Loading episodes...", "Cargando episodios..."), color = VpMuted)
                }
            }

            error != null && episodes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, color = VpDanger)
                    Spacer(Modifier.height(10.dp))
                    Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3152B), contentColor = Color.White), shape = RoundedCornerShape(9.dp), onClick = onRetry) { Text(tr("Tentar novamente", "Try again", "Intentar de nuevo")) }
                }
            }

            episodes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("Nenhum episódio encontrado.", "No episodes found.", "No se encontraron episodios."), color = VpMuted)
            }

            else -> if (grid) {
                // Grade de 2 colunas igual Samsung/Roku.
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    gridItems(episodes, key = { it.itemKey }) { episode ->
                        EpisodeRow(episode, parentImage) { onPlay(episode) }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(episodes, key = { it.itemKey }) { episode ->
                        EpisodeRow(episode, parentImage) { onPlay(episode) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(item: CatalogItem, parentImage: String? = null, onClick: () -> Unit) {
    FocusTile(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Imagenzinha do episodio igual Samsung/Roku: capa do
            // episodio se a lista trouxer, senao a capa da serie.
            AsyncImage(
                model = item.image ?: item.backdrop ?: parentImage,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(64.dp).height(38.dp)
            )
            Spacer(Modifier.width(10.dp))
            Surface(color = Color(0xFF101C30), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF36547B)), shape = RoundedCornerShape(10.dp)) {
                Text(
                    "E${item.episode ?: 1}",
                    color = Color(0xFFFF5149),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    item.watched -> Text(tr("Assistido", "Watched", "Visto"), color = VpGreen, fontSize = 10.sp)
                    item.progressMs > 30_000L -> Text(tr("Continuar em", "Continue at", "Continuar en") + " " + formatProgress(item.progressMs), color = VpCyan, fontSize = 10.sp)
                    else -> Text(tr("Temporada", "Season", "Temporada") + " ${item.season ?: 1} • " + tr("Reproduzir episódio", "Play episode", "Reproducir episodio"), color = VpMuted, fontSize = 10.sp)
                }
            }
            Text("▶", color = Color.White, fontSize = 14.sp)
        }
    }
}
