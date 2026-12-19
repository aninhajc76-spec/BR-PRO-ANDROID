package com.viraplay.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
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
            Row(Modifier.fillMaxSize().padding(30.dp)) {
                SeriesInfoPane(
                    parent = parent,
                    continueEpisode = continueEpisode,
                    onBack = onBack,
                    onContinue = { continueEpisode?.let(onPlay) },
                    modifier = Modifier.width(330.dp).fillMaxHeight()
                )
                Spacer(Modifier.width(22.dp))
                EpisodesPane(
                    loading = loading,
                    error = error,
                    seasons = seasons,
                    selectedSeason = selectedSeason,
                    onSeason = { selectedSeason = it },
                    episodes = visibleEpisodes,
                    onPlay = onPlay,
                    onRetry = { refreshToken += 1 },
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
                        modifier = Modifier.width(112.dp).aspectRatio(0.68f)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        parent.rating?.let { Text(tr("Nota", "Rating", "Nota") + " $it", color = VpCyan, fontSize = 12.sp) }
                        Text(
                            parent.plot.orEmpty().ifBlank { "Série disponível na sua lista." },
                            color = VpMuted,
                            fontSize = 12.sp,
                            maxLines = 6,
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
                Spacer(Modifier.height(14.dp))
                EpisodesPane(
                    loading = loading,
                    error = error,
                    seasons = seasons,
                    selectedSeason = selectedSeason,
                    onSeason = { selectedSeason = it },
                    episodes = visibleEpisodes,
                    onPlay = onPlay,
                    onRetry = { refreshToken += 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SeriesInfoPane(
    parent: CatalogItem,
    continueEpisode: CatalogItem?,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = VpPanel),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(18.dp)) {
            OutlinedButton(colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF496079)), shape = RoundedCornerShape(9.dp), onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(tr("Voltar", "Back", "Volver")) }
            Spacer(Modifier.height(14.dp))
            AsyncImage(
                model = parent.image,
                contentDescription = parent.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(300.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(parent.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            parent.rating?.let { Text(tr("Nota", "Rating", "Nota") + " $it", color = VpCyan, fontSize = 12.sp) }
            Spacer(Modifier.height(8.dp))
            Text(
                parent.plot.orEmpty().ifBlank { "Série disponível na sua lista." },
                color = VpMuted,
                fontSize = 12.sp,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis
            )
            continueEpisode?.let { episode ->
                Spacer(Modifier.height(14.dp))
                Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3152B), contentColor = Color.White), shape = RoundedCornerShape(9.dp), onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Continuar", "Continue", "Continuar") + " T${episode.season ?: 1} E${episode.episode ?: 1}")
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
    onPlay: (CatalogItem) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier
) {
    Column(modifier) {
        if (seasons.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons) { season ->
                    if (season == selectedSeason) {
                        Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3152B), contentColor = Color.White), shape = RoundedCornerShape(9.dp), onClick = { onSeason(season) }) { Text(tr("Temporada", "Season", "Temporada") + " $season") }
                    } else {
                        OutlinedButton(colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF496079)), shape = RoundedCornerShape(9.dp), onClick = { onSeason(season) }) { Text(tr("Temporada", "Season", "Temporada") + " $season") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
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

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(episodes, key = { it.itemKey }) { episode ->
                    EpisodeRow(episode) { onPlay(episode) }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(item: CatalogItem, onClick: () -> Unit) {
    FocusTile(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(color = VpPanelAlt, shape = RoundedCornerShape(10.dp)) {
                Text(
                    "T${item.season ?: 1} E${item.episode ?: 1}",
                    color = VpCyan,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    item.watched -> Text(tr("Assistido", "Watched", "Visto"), color = VpGreen, fontSize = 10.sp)
                    item.progressMs > 30_000L -> Text(tr("Continuar em", "Continue at", "Continuar en") + " " + formatProgress(item.progressMs), color = VpCyan, fontSize = 10.sp)
                    else -> Unit
                }
            }
            Text(tr("Assistir", "Watch", "Ver"), color = VpMuted, fontSize = 11.sp)
        }
    }
}
