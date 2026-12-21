package com.viraplay.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.viraplay.shared.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
internal fun LiveChannelPicker(
    db: CatalogDb, current: CatalogItem, grouped: Boolean,
    loading: Boolean, error: String?, onChoose: (CatalogItem) -> Unit,
    onClose: () -> Unit, onControls: () -> Unit, onFavoriteChanged: () -> Unit,
    adultUnlocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    var categories by remember { mutableStateOf(listOf(CategoryEntry("ALL", "Todos", 0))) }
    var category by remember { mutableStateOf(current.categoryId ?: "ALL") }
    var channels by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(true) }
    var more by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var limit by remember(category) { mutableIntStateOf(300) }
    var headerFocused by remember { mutableStateOf(false) }
    var prevArrowFocused by remember { mutableStateOf(false) }
    var nextArrowFocused by remember { mutableStateOf(false) }
    val headerFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val state = rememberLazyListState()
    LaunchedEffect(Unit) {
        val available = try { withContext(Dispatchers.IO) { db.categories(ContentType.LIVE).filter { !isAdultCategory(it.name) || adultUnlocked } } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { listError = true; emptyList() }
        categories = listOf(CategoryEntry("ALL", "Todos", 0)) + available.filter { it.id != "ALL" }
        if (categories.none { it.id == category }) category = "ALL"
        ready = true
    }
    LaunchedEffect(ready, category, grouped, revision, limit) {
        if (!ready) return@LaunchedEffect
        refreshing = true
        try {
            val loaded = withContext(Dispatchers.IO) {
                val raw = db.query(ContentType.LIVE, categoryId = category, limit = limit)
                val allowed = raw.filter { !isAdultContent(it) || adultUnlocked }
                (if (grouped) groupLiveItems(allowed) else allowed) to (raw.size >= limit)
            }
            channels = loaded.first
            more = loaded.second
            listError = false
            if (revision == 0 && limit == 300 && channels.isNotEmpty()) state.scrollToItem(0)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { listError = true; channels = emptyList(); more = false }
        finally { refreshing = false }
    }
    LaunchedEffect(Unit) { runCatching { headerFocus.requestFocus() } }
    fun enterChannels() {
        if (channels.isEmpty() || refreshing || loading) return
        scope.launch {
            state.scrollToItem(0)
            withFrameNanos { }
            runCatching { firstFocus.requestFocus() }
        }
    }
    fun move(delta: Int) {
        if (loading || categories.size < 2) return
        val index = categories.indexOfFirst { it.id == category }.coerceAtLeast(0)
        category = categories[(index + delta + categories.size) % categories.size].id
        channels = emptyList()
        more = false
        refreshing = true
    }
    Surface(modifier = modifier, color = VpPanel.copy(alpha = .96f),
        shape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp), border = BorderStroke(1.dp, VpBorder)) {
        Column(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Acoes integradas no cabecalho: sem faixa preta
            // Controles/Fechar sobre a lista (atrapalhava TV/celular).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("CANAIS AO VIVO", color = VpCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onControls, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) { Text("⚙", color = Color.White, fontSize = 15.sp) }
                TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) { Text("✕", color = Color.White, fontSize = 15.sp) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { move(-1) }, enabled = !loading, modifier = Modifier.size(36.dp).onFocusChanged { prevArrowFocused = it.isFocused }.background(if (prevArrowFocused) VpCyan.copy(alpha = .30f) else Color.Transparent, RoundedCornerShape(12.dp))) { Text("‹", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { enterChannels() },
                    modifier = Modifier.weight(1f).focusRequester(headerFocus).onFocusChanged { headerFocused = it.isFocused }
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                                Key.DirectionLeft -> { move(-1); true }
                                Key.DirectionRight -> { move(1); true }
                                Key.DirectionDown -> { enterChannels(); true }
                                else -> false
                            }
                        }, border = BorderStroke(if (headerFocused) 2.dp else 1.dp, if (headerFocused) VpCyan else VpBorder),
                    contentPadding = PaddingValues(6.dp)) {
                    Text(categories.firstOrNull { it.id == category }?.name ?: "Categorias", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { move(1) }, enabled = !loading, modifier = Modifier.size(36.dp).onFocusChanged { nextArrowFocused = it.isFocused }.background(if (nextArrowFocused) VpCyan.copy(alpha = .30f) else Color.Transparent, RoundedCornerShape(12.dp))) { Text("›", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
            }
            Text(if (refreshing) "Carregando canais…" else "${channels.size} canais carregados", color = VpMuted, fontSize = 10.sp)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (listError) Text("Não foi possível carregar a lista.", color = VpMuted, fontSize = 11.sp)
            error?.let { Text(it, color = Color.White, fontSize = 11.sp) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(channels, key = { it.itemKey }) { item ->
                    // Each row has normal OK and long-press favorite; use the same UI as the catalog.
                    Box(Modifier.fillMaxWidth()) {
                        ChannelPickerRow(item, current.itemKey == item.itemKey, !loading,
                            if (item.itemKey == channels.firstOrNull()?.itemKey) Modifier.focusRequester(firstFocus).focusProperties { up = headerFocus } else Modifier,
                            onChoose = { onChoose(item) }, onFavorite = { db.toggleFavorite(item.itemKey); revision++; onFavoriteChanged() })
                    }
                }
                if (more && !refreshing) item {
                    TextButton(onClick = { limit += 300 }, enabled = !loading) { Text("Carregar mais") }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChannelPickerRow(item: CatalogItem, selected: Boolean, enabled: Boolean, modifier: Modifier,
    onChoose: () -> Unit, onFavorite: () -> Unit) {
    var focused by remember(item.itemKey) { mutableStateOf(false) }
    var favorite by remember(item.itemKey, item.favorite) { mutableStateOf(item.favorite) }
    val action: () -> Unit = { onFavorite(); favorite = !favorite }
    Surface(color = if (selected || focused) VpGreen.copy(alpha = .22f) else VpPanel,
        shape = RoundedCornerShape(10.dp), border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused || selected) VpGreen else VpBorder),
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .then(Modifier.combinedClickable(enabled = enabled, onClick = onChoose, onLongClick = action, onLongClickLabel = "Alternar favorito"))) {
        Row(Modifier.padding(horizontal = 7.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (favorite) Text("♥", color = VpCyan, fontSize = 13.sp)
        }
    }
}
