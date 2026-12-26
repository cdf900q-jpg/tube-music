@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package ai.venice.core

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.composed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The television version: a side menu, rows of covers and everything reachable with the arrows of the remote

val VeniceActivity.isTv: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

private sealed interface TvScreen {
    data object Browse : TvScreen
    data class Watch(val item: Item, val queue: List<Item>) : TvScreen
    data object Playing : TvScreen
    data class Collection(val item: Item) : TvScreen
}

private enum class Section(val label: String, val icon: ImageVector) {
    SEARCH("Buscar", Icons.Filled.Search), HOME("Inicio", Icons.Filled.Home), SHORTS("Shorts", Icons.Filled.Bolt),
    EXPLORE("Explorar", Icons.Filled.Explore), LIBRARY("Biblioteca", Icons.Filled.VideoLibrary),
    SETTINGS("Ajustes", Icons.Filled.Settings),
}

private class TvNav(val activity: VeniceActivity) {
    val music = activity.isMusic
    val stack = mutableStateListOf<TvScreen>(TvScreen.Browse)
    var section by mutableStateOf(Section.HOME)
    /** Card that had the focus, to come back to it. */
    var focused: String? = null
    val rows = mutableMapOf<String, List<Item>>()
    val scroll = mutableMapOf<String, LazyListState>()
    var query by mutableStateOf("")

    fun open(item: Item, list: List<Item>) {
        if (item.kind != Kind.VIDEO) { stack.add(TvScreen.Collection(item)); return }
        val videos = list.filter { it.kind == Kind.VIDEO }
        if (!music) { stack.add(TvScreen.Watch(item, videos)); return }
        val p = activity.player ?: return
        p.setMediaItems(videos.map { it.toMediaItem() }, videos.indexOfFirst { it.url == item.url }.coerceAtLeast(0), 0)
        p.prepare()
        p.play()
        stack.add(TvScreen.Playing)
    }

    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

/** White frame and a little bigger when the remote is on it. */
private fun Modifier.tvFocus(shape: Shape, grow: Float = 1.06f, onFocus: () -> Unit = {}): Modifier = composed {
    var on by remember { mutableStateOf(false) }
    Modifier.onFocusChanged { on = it.isFocused; if (it.isFocused) onFocus() }.scale(if (on) grow else 1f)
        .border(3.dp, if (on) Color.White else Color.Transparent, shape)
}

@Composable
private fun TvButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, active: Boolean = false,
                     showLabel: Boolean = true, onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    val ink = if (on) Ink else if (active) MaterialTheme.colorScheme.primary else Color.White
    Row(modifier.height(44.dp).onFocusChanged { on = it.isFocused }.clip(CircleShape)
        .background(if (on) Color.White else Color(0x26FFFFFF)).clickable(onClick = onClick).padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, Modifier.size(20.dp), tint = ink)
        if (showLabel) Text("  $label", color = ink, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun TvApp(activity: VeniceActivity) {
    val nav = remember { TvNav(activity) }
    BackHandler(nav.stack.size > 1 || nav.section != Section.HOME) {
        if (nav.stack.size > 1) nav.back() else { nav.section = Section.HOME; nav.focused = null }
    }
    Surface(Modifier.fillMaxSize()) {
        when (val s = nav.stack.last()) {
            TvScreen.Browse -> Row(Modifier.fillMaxSize()) {
                Menu(nav)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    key(nav.section) {
                        when (nav.section) {
                            Section.HOME -> Rows(nav, if (nav.music) musicHome() else videoHome(), header = true)
                            Section.SHORTS -> Rows(nav, shortRows, vertical = true)
                            Section.EXPLORE -> Rows(nav, genreRows)
                            Section.LIBRARY -> Rows(nav, libraryRows(nav), header = false)
                            Section.SEARCH -> TvSearch(nav)
                            Section.SETTINGS -> TvSettings(nav)
                        }
                    }
                }
            }
            is TvScreen.Watch -> key(s.item.url) { TvWatch(nav, s.item, s.queue) }
            TvScreen.Playing -> TvPlaying(nav)
            is TvScreen.Collection -> key(s.item.url) { TvCollection(nav, s.item) }
        }
    }
}

/** Icons at the side; the names appear while the remote is on the menu. */
@Composable
private fun Menu(nav: TvNav) {
    var open by remember { mutableStateOf(false) }
    val sections = Section.entries.filter { if (nav.music) it != Section.SHORTS else it != Section.EXPLORE }
    // Coming from the covers, the focus lands on the section you are in
    val current = remember { FocusRequester() }
    Column(Modifier.width(if (open) 200.dp else 72.dp).fillMaxHeight().background(Color(0xFF101016))
        .onFocusChanged { open = it.hasFocus }.focusProperties { enter = { current } }.focusGroup().padding(horizontal = 12.dp, vertical = 27.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (!open) "." else if (nav.music) "music." else "tube.", Modifier.padding(start = 12.dp, bottom = 14.dp),
            color = accent(nav.music), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        if (nav.music && nav.activity.player?.currentMediaItem != null) {
            var on by remember { mutableStateOf(false) }
            val ink = if (on) Ink else accent(true)
            Row(Modifier.fillMaxWidth().height(46.dp).onFocusChanged { on = it.isFocused }.clip(CircleShape)
                .background(if (on) Color.White else Color.Transparent).clickable { nav.stack.add(TvScreen.Playing) }
                .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.GraphicEq, "Reproduciendo", tint = ink)
                if (open) Text("   Sonando", color = ink, maxLines = 1, fontWeight = FontWeight.Bold)
            }
        }
        sections.forEach { s ->
            var on by remember { mutableStateOf(false) }
            val selected = nav.section == s
            val ink = if (on) Ink else if (selected) accent(nav.music) else Color.White
            Row(Modifier.fillMaxWidth().height(46.dp).then(if (selected) Modifier.focusRequester(current) else Modifier).onFocusChanged { on = it.isFocused }.clip(CircleShape)
                .background(if (on) Color.White else Color.Transparent)
                .clickable { nav.section = s; nav.focused = null }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(s.icon, s.label, tint = ink)
                if (open) Text("   " + s.label, color = ink, maxLines = 1, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------- rows

private class Shelf(val id: String, val title: String, val load: suspend () -> List<Item>)

private suspend fun videos(q: String) = Yt.search(q, "videos").items
private suspend fun songs(q: String) = Yt.search(q, "music_songs").items

private fun videoHome() = listOf(
    Shelf("you", "Para ti") { Taste.recommend(music = false).ifEmpty { videos("videos populares hoy") } },
    Shelf("music", "Música") { videos("música éxitos del momento") },
    Shelf("gaming", "Videojuegos") { Yt.trending("trending_gaming").items },
    Shelf("live", "En directo") { Yt.trending("live").items },
    Shelf("news", "Noticias") { videos("noticias de hoy") },
    Shelf("sport", "Deportes") { videos("deportes resumen") },
    Shelf("film", "Películas y tráilers") { videos("tráilers de estrenos") },
)

private fun musicHome() = listOf(
    Shelf("picks", "Selección rápida") { Taste.recommend(music = true).ifEmpty { songs("éxitos del momento") } },
    Shelf("again", "Volver a escuchar") { Store.list("history").take(20) },
    Shelf("hits", "Éxitos del momento") { songs("éxitos del momento") },
    Shelf("energy", "Energía") { songs("música con energía") },
    Shelf("relax", "Para relajarte") { songs("música para relajarse") },
    Shelf("party", "Fiesta") { songs("música de fiesta") },
    Shelf("classics", "Clásicos") { songs("clásicos de siempre") },
)

private val shortRows = listOf("Para reír" to "short divertido #short", "Animales" to "short animales #short",
    "Música" to "short música #short", "Fútbol" to "short fútbol #short").map { (title, q) ->
    Shelf("short:$title", title) { videos(q).filter { it.duration in 1..180 } }
}

private val genreRows = listOf("Pop", "Reguetón", "Salsa", "Bachata", "Rock", "Hip hop", "Electrónica", "Baladas", "Cumbia")
    .map { g -> Shelf("genre:$g", g) { songs(g.lowercase()) } }

private fun libraryRows(nav: TvNav): List<Shelf> {
    // Read again every time: these change while you use the app
    nav.rows.keys.removeAll { it.startsWith("lib:") }
    return (listOf("history" to "Historial", "fav" to "Me gusta", "later" to "Ver más tarde") +
        Store.playlists().map { "pl:$it" to it }).map { (key, title) -> Shelf("lib:$key", title) { Store.list(key) } }
}

@Composable
private fun Rows(nav: TvNav, shelves: List<Shelf>, header: Boolean = false, vertical: Boolean = false) {
    var peek by remember { mutableStateOf<Item?>(null) }
    val state = nav.scroll.getOrPut("rows:${nav.section}") { LazyListState() }
    val empty = nav.section == Section.LIBRARY && listOf("history", "fav", "later").all { Store.list(it).isEmpty() }
    if (empty) return Message("Aquí aparecerá lo que veas, lo que te guste y tus listas")
    Column(Modifier.fillMaxSize()) {
        // Name of whatever the remote is on, as large text above the rows
        if (header) Column(Modifier.fillMaxWidth().height(104.dp).padding(start = 24.dp, top = 24.dp, end = 120.dp)) {
            Text(peek?.title.orEmpty(), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(peek?.let { listOf(it.author, it.info).filter { s -> s.isNotEmpty() }.joinToString(" · ") }.orEmpty(),
                Modifier.padding(top = 4.dp), color = Soft, maxLines = 1)
        }
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp)) {
            items(shelves, key = { it.id }) { shelf ->
                TvRow(nav, shelf, first = shelf === shelves.first(), vertical = vertical) { peek = it }
            }
        }
    }
}

@Composable
private fun TvRow(nav: TvNav, shelf: Shelf, first: Boolean, vertical: Boolean = false, onFocus: (Item) -> Unit) {
    var list by remember { mutableStateOf(nav.rows[shelf.id]) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        if (list == null) runCatching { shelf.load().distinctBy { it.url } }
            .onSuccess { list = it; nav.rows[shelf.id] = it }.onFailure { failed = true }
    }
    val l = list
    if (l != null && l.isEmpty()) return
    Column(Modifier.padding(bottom = 14.dp)) {
        Text(shelf.title, Modifier.padding(start = 24.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium)
        if (l == null) {
            if (failed) TvButton(Icons.Filled.Refresh, "Reintentar", Modifier.padding(start = 24.dp)) { failed = false; attempt++ }
            else Box(Modifier.height(150.dp).padding(start = 24.dp), Alignment.CenterStart) { CircularProgressIndicator() }
        } else LazyRow(state = nav.scroll.getOrPut(shelf.id) { LazyListState() },
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(l, key = { it.url }) { item ->
                val key = shelf.id + "|" + item.url
                TvCard(nav, item, key, vertical, wantsFocus = nav.focused == key || (nav.focused == null && first && item === l.first()),
                    onFocus = { onFocus(item) }) { nav.open(item, l) }
            }
        }
    }
}

@Composable
private fun TvCard(nav: TvNav, item: Item, key: String, vertical: Boolean, wantsFocus: Boolean, onFocus: () -> Unit, onClick: () -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (wantsFocus) runCatching { requester.requestFocus() } }
    val square = nav.music || item.kind == Kind.CHANNEL
    val width: Dp = if (vertical) 124.dp else if (square) 140.dp else 220.dp
    val height: Dp = if (vertical) 220.dp else if (square) 140.dp else 124.dp
    val shape = if (item.kind == Kind.CHANNEL) CircleShape else RoundedCornerShape(14.dp)
    Column(Modifier.width(width)) {
        Box(Modifier.focusRequester(requester).tvFocus(shape, onFocus = { nav.focused = key; onFocus() })
            .clip(shape).background(Card).clickable(onClick = onClick).size(width, height)) {
            AsyncImage(item.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (!square && item.duration > 0) Text(time(item.duration), Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        Text(item.title, Modifier.padding(top = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall)
        Text(item.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Soft)
    }
}

// ---------------------------------------------------------------- search

private val keys = "abcdefghijklmnñopqrstuvwxyz1234567890".toList()

/** A keyboard on the left that the arrows can walk through, results on the right. */
@Composable
private fun TvSearch(nav: TvNav) {
    var typed by remember { mutableStateOf(nav.query) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (nav.focused == null) runCatching { first.requestFocus() } }
    fun search(q: String) {
        if (q.isBlank()) return
        typed = q.trim(); nav.query = q.trim(); Store.addSearch(q.trim())
        nav.rows.keys.removeAll { it.startsWith("search:") }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        search(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty())
    }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(292.dp).padding(start = 24.dp, top = 24.dp)) {
            Text(typed.ifEmpty { "Buscar…" }, Modifier.fillMaxWidth().padding(bottom = 10.dp), maxLines = 1,
                color = if (typed.isEmpty()) Soft else Color.White, style = MaterialTheme.typography.titleLarge)
            keys.chunked(6).forEachIndexed { row, chunk ->
                Row {
                    chunk.forEachIndexed { col, c ->
                        var on by remember { mutableStateOf(false) }
                        Box(Modifier.then(if (row == 0 && col == 0) Modifier.focusRequester(first) else Modifier).size(42.dp, 34.dp)
                            .onFocusChanged { on = it.isFocused }.clip(RoundedCornerShape(8.dp))
                            .background(if (on) Color.White else Color.Transparent).clickable { typed += c }, Alignment.Center) {
                            Text(c.toString(), color = if (on) Ink else Color.White)
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton(Icons.Filled.SpaceBar, "Espacio", showLabel = false) { typed += " " }
                TvButton(Icons.Filled.Backspace, "Borrar", showLabel = false) { typed = typed.dropLast(1) }
                TvButton(Icons.Filled.Close, "Vaciar", showLabel = false) { typed = ""; nav.query = "" }
                TvButton(Icons.Filled.Mic, "Hablar", showLabel = false) {
                    runCatching {
                        voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                    }
                }
            }
            TvButton(Icons.Filled.Search, "Buscar", Modifier.padding(top = 8.dp).fillMaxWidth()) { search(typed) }
        }
        var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(typed) {
            if (typed.isBlank() || typed == nav.query) suggestions = emptyList()
            else { delay(300); suggestions = runCatching { Yt.suggestions(typed) }.getOrDefault(emptyList()) }
        }
        val q = nav.query
        if (q.isNotBlank() && typed == q) {
            val shelves = if (nav.music) listOf("music_songs" to "Canciones", "music_albums" to "Álbumes",
                "music_artists" to "Artistas", "music_playlists" to "Listas")
            else listOf("videos" to "Vídeos", "channels" to "Canales", "playlists" to "Listas")
            key(q) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 24.dp, bottom = 120.dp)) {
                    items(shelves) { (filter, title) ->
                        TvRow(nav, Shelf("search:$filter", title) { Yt.search(q, filter).items }, first = false) {}
                    }
                }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(if (typed.isBlank()) Store.searches() else suggestions) { s ->
                TvButton(if (typed.isBlank()) Icons.Filled.History else Icons.Filled.Search, s) { search(s) }
            }
        }
    }
}

@Composable
private fun TvSettings(nav: TvNav) {
    Store.version.intValue
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Ajustes", style = MaterialTheme.typography.headlineSmall)
        fun yes(v: Boolean) = if (v) "Sí" else "No"
        if (!nav.music) {
            TvButton(Icons.Filled.HighQuality, "Calidad máxima: ${Store.quality}p", Modifier.focusRequester(first)) {
                val q = listOf(360, 480, 720, 1080, 1440, 2160)
                Store.quality = q[(q.indexOf(Store.quality) + 1) % q.size]
            }
            TvButton(Icons.Filled.SkipNext, "Reproducción automática: ${yes(Store.autoplay)}") { Store.autoplay = !Store.autoplay }
        }
        TvButton(Icons.Filled.History, "Guardar historial y gustos: ${yes(Store.history)}",
            if (nav.music) Modifier.focusRequester(first) else Modifier) { Store.history = !Store.history }
        TvButton(Icons.Filled.FastForward, "Saltar patrocinios: ${yes(Store.sponsorBlock)}") { Store.sponsorBlock = !Store.sponsorBlock }
        var cleared by remember { mutableStateOf(false) }
        TvButton(Icons.Filled.Delete, if (cleared) "Historial borrado" else "Borrar historial y gustos") {
            Store.clearHistory(); nav.rows.clear(); cleared = true
        }
    }
}

/** Channel, artist, album or playlist: rows of what it has. */
@Composable
private fun TvCollection(nav: TvNav, item: Item) {
    var shelves by remember { mutableStateOf<List<Shelf>?>(null) }
    LaunchedEffect(Unit) {
        nav.rows.keys.removeAll { it.startsWith("page:") }
        val tabs = if (item.kind == Kind.PLAYLIST) emptyList()
        else runCatching { Yt.channel(item.url) }.getOrDefault(emptyList())
        shelves = when {
            item.kind == Kind.PLAYLIST -> listOf(Shelf("page:list:${item.url}", "Contenido") { Yt.playlist(item.url).items })
            tabs.isEmpty() || nav.music -> listOf(Shelf("page:songs:${item.url}", if (nav.music) "Canciones" else "Vídeos") {
                if (nav.music) songs(item.title) else videos(item.title) }) +
                tabs.map { (name, load) -> Shelf("page:$name:${item.url}", name) { load().items } }
            else -> tabs.map { (name, load) -> Shelf("page:$name:${item.url}", name) { load().items } }
        }
    }
    Column(Modifier.fillMaxSize().padding(start = 24.dp)) {
        Text(item.title, Modifier.padding(start = 24.dp, top = 24.dp, bottom = 16.dp),
            style = MaterialTheme.typography.headlineSmall)
        val s = shelves
        if (s == null) Loading() else LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
            items(s, key = { it.id }) { shelf -> TvRow(nav, shelf, first = shelf === s.first()) {} }
        }
    }
}

// ---------------------------------------------------------------- players

/** Thin bar; with the remote on it, left and right move 10 seconds. */
@Composable
private fun TvProgress(player: Player, color: Color, modifier: Modifier = Modifier) {
    var on by remember { mutableStateOf(false) }
    val duration = player.duration.coerceAtLeast(0)
    val position = player.currentPosition.coerceAtLeast(0)
    Column(modifier.onFocusChanged { on = it.isFocused }.onKeyEvent {
        if (it.type != KeyEventType.KeyDown) false else when (it.key) {
            Key.DirectionLeft -> { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)); true }
            Key.DirectionRight -> { player.seekTo(player.currentPosition + 10_000); true }
            else -> false
        }
    }.focusable().padding(vertical = 8.dp)) {
        LinearProgressIndicator({ if (duration > 0) position.toFloat() / duration else 0f },
            Modifier.fillMaxWidth().height(if (on) 9.dp else 4.dp).clip(CircleShape), color = color, trackColor = Color(0x4DFFFFFF))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
            Text(time(position / 1000).ifEmpty { "0:00" }, color = Color.White, style = MaterialTheme.typography.labelMedium)
            Text(time(duration / 1000), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** The play, pause and jump keys of the remote. */
private fun mediaKey(player: Player?, key: Key): Boolean {
    val p = player ?: return false
    when (key) {
        Key.MediaPlayPause -> if (p.isPlaying) p.pause() else p.play()
        Key.MediaPlay -> p.play()
        Key.MediaPause -> p.pause()
        Key.MediaFastForward -> p.seekForward()
        Key.MediaRewind -> p.seekBack()
        else -> return false
    }
    return true
}

@Composable
private fun TvWatch(nav: TvNav, item: Item, queue: List<Item>) {
    val activity = nav.activity
    val player = activity.player
    var details by remember { mutableStateOf<Details?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    var quality by remember { mutableIntStateOf(Store.quality) }
    var captions by remember { mutableStateOf(false) }
    var comments by remember { mutableStateOf<List<Comment>?>(null) }
    var showComments by remember { mutableStateOf(false) }
    val play = remember { FocusRequester() }
    val screen = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val tick = rememberPlayerTick(player)

    LaunchedEffect(attempt) {
        error = null
        if (item.local.isEmpty()) runCatching { Yt.details(item.url) }.onSuccess { details = it }
            .onFailure { error = it.message ?: "Error" }
    }
    LaunchedEffect(player, details, quality) {
        val p = player ?: return@LaunchedEffect
        val d = details ?: return@LaunchedEffect
        val same = p.currentMediaItem?.mediaId == item.url
        if (same && p.currentMediaItem?.mediaMetadata?.extras?.getInt("quality") == quality) return@LaunchedEffect
        val media = videoMedia(d, quality) ?: run { error = "Este vídeo no se puede reproducir"; return@LaunchedEffect }
        val start = if (same) p.currentPosition else Store.position(item.url)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captions).build()
        p.repeatMode = Player.REPEAT_MODE_OFF
        p.setMediaItem(media, start)
        p.prepare()
        p.play()
    }

    // What comes next: the videos suggested for this one, or else the rest of the row you were in
    val next = (details?.related.orEmpty().filter { it.kind == Kind.VIDEO }
        .ifEmpty { queue.dropWhile { it.url != item.url }.drop(1) }).filter { it.url != item.url }.distinctBy { it.url }
    fun goTo(v: Item) { nav.back(); nav.stack.add(TvScreen.Watch(v, queue)) }
    val ended = player?.playbackState == Player.STATE_ENDED && player.currentMediaItem?.mediaId == item.url
    LaunchedEffect(ended) { if (ended && Store.autoplay) next.firstOrNull()?.let { goTo(it) } }

    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            nav.activity.player?.pause()
        }
    }
    // The controls go away after a while, like on the television apps
    LaunchedEffect(touched, controls, player?.isPlaying) {
        if (controls && player?.isPlaying == true && !showComments) { delay(5000); controls = false }
    }
    LaunchedEffect(controls) {
        delay(60)
        runCatching { if (controls) play.requestFocus() else screen.requestFocus() }
    }
    BackHandler(showComments) { showComments = false }
    BackHandler(controls && !showComments && player?.isPlaying == true) { controls = false }

    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        touched++
        if (mediaKey(player, it.key)) return@onPreviewKeyEvent true
        if (controls) return@onPreviewKeyEvent false
        when (it.key) {
            Key.DirectionLeft -> { player?.seekBack(); true }
            Key.DirectionRight -> { player?.seekForward(); true }
            Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter -> { controls = true; true }
            else -> false
        }
    }.focusRequester(screen).focusable()) {
        AndroidView(factory = { c -> PlayerView(c).apply { useController = false; isFocusable = false
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS } },
            update = { it.player = player }, onRelease = { it.player = null }, modifier = Modifier.fillMaxSize())
        if (details == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (controls) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000), Color(0xF2000000))))
            .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 20.dp)) {
            val shown = details?.item ?: item
            Text(shown.title, color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(listOf(shown.author, shown.info).filter { it.isNotEmpty() }.joinToString(" · "), color = Soft, maxLines = 1)
            error?.let { Text("No se pudo cargar el vídeo. $it", Modifier.padding(top = 6.dp), color = Color.White, maxLines = 3) }
            if (player != null && tick >= 0) TvProgress(player, accent(false), Modifier.fillMaxWidth())
            Store.version.intValue
            LazyRow(contentPadding = PaddingValues(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    TvButton(if (error != null) Icons.Filled.Refresh else if (player?.isPlaying == true) Icons.Filled.Pause
                        else Icons.Filled.PlayArrow, "Reproducir", Modifier.focusRequester(play), showLabel = false) {
                        if (error != null) { Yt.forget(item.url); attempt++ }
                        else if (player?.isPlaying == true) player.pause() else player?.play()
                    }
                }
                item { TvButton(Icons.Filled.SkipNext, "Siguiente", showLabel = false) { next.firstOrNull()?.let { goTo(it) } } }
                item { TvButton(Icons.Filled.ThumbUp, "Me gusta", active = Store.isFavorite(item)) { Store.toggleFavorite(shown) } }
                item { TvButton(Icons.Filled.ThumbDown, "No me gusta", active = Store.isDisliked(item), showLabel = false) {
                    Store.toggleDislike(shown) } }
                item { TvButton(Icons.Filled.WatchLater, "Más tarde", active = Store.isLater(item)) { Store.toggleLater(shown) } }
                if (shown.authorUrl.isNotEmpty()) item { TvButton(Icons.Filled.Person, "Canal") {
                    nav.stack.add(TvScreen.Collection(Item(shown.authorUrl, shown.author, kind = Kind.CHANNEL))) } }
                item { TvButton(Icons.Filled.Comment, "Comentarios") {
                    showComments = !showComments
                    if (comments == null) scope.launch {
                        comments = runCatching { Yt.comments(item.url).list }.getOrDefault(emptyList()) }
                } }
                item { TvButton(Icons.Filled.ClosedCaption, "Subtítulos", active = captions) {
                    captions = !captions
                    player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captions)
                        .setPreferredTextLanguage(if (captions) "es" else null).build() }
                } }
                item { TvButton(Icons.Filled.HighQuality, "${quality}p") {
                    val q = details?.videos.orEmpty().map { it.height }.distinct().sorted()
                    if (q.isNotEmpty()) quality = q[(q.indexOf(quality) + 1) % q.size]
                } }
                item {
                    val speed = player?.playbackParameters?.speed ?: 1f
                    TvButton(Icons.Filled.Speed, "${speed}x") {
                        val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)
                        player?.setPlaybackSpeed(speeds[(speeds.indexOf(speed) + 1) % speeds.size])
                    }
                }
            }
            if (next.isNotEmpty()) {
                Text("A continuación", Modifier.padding(top = 6.dp), color = Color.White, style = MaterialTheme.typography.titleSmall)
                LazyRow(contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(next, key = { it.url }) { v ->
                        Column(Modifier.width(150.dp)) {
                            val shape = RoundedCornerShape(10.dp)
                            AsyncImage(v.thumb, v.title, Modifier.tvFocus(shape).clip(shape).background(Card)
                                .clickable { goTo(v) }.size(150.dp, 84.dp), contentScale = ContentScale.Crop)
                            Text(v.title, Modifier.padding(top = 6.dp), color = Color.White, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (showComments) LazyColumn(Modifier.align(Alignment.TopEnd).padding(24.dp).width(340.dp).height(270.dp)
            .floating(20.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val list = comments
            if (list == null) item { Loading() } else if (list.isEmpty()) item { Text("No hay comentarios", color = Color.White) }
            else items(list) { c ->
                var on by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }.clip(RoundedCornerShape(10.dp))
                    .background(if (on) Color(0x33FFFFFF) else Color.Transparent).focusable().padding(8.dp)) {
                    Text(c.author, color = Soft, style = MaterialTheme.typography.labelSmall)
                    Text(c.text, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 6,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The song that is playing, big, with its queue or its lyrics on the right. */
@Composable
private fun TvPlaying(nav: TvNav) {
    val player = nav.activity.player
    val tick = rememberPlayerTick(player)
    val item = player?.currentMediaItem?.toItem()
    var lyricsOn by remember { mutableStateOf(false) }
    var lyrics by remember(item?.url) { mutableStateOf<String?>(null) }
    val play = remember { FocusRequester() }
    LaunchedEffect(item == null) { delay(60); runCatching { play.requestFocus() } }
    if (player == null || item == null) return Message("Nada en reproducción")
    LaunchedEffect(item.url, lyricsOn) {
        if (lyricsOn && lyrics == null) lyrics = runCatching { Yt.lyrics(item.title, item.author) }.getOrNull()
            ?: "No encontré la letra de esta canción."
    }
    Row(Modifier.fillMaxSize().background(Color(0xFF171128)).onPreviewKeyEvent {
        it.type == KeyEventType.KeyDown && mediaKey(player, it.key)
    }.padding(48.dp, 27.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.width(400.dp)) {
            Cover(item.thumb, Modifier.size(240.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(28.dp)))
            Text(item.title, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(item.author, color = Color(0xFFC9C3E4), maxLines = 1)
            if (tick >= 0) TvProgress(player, accent(true), Modifier.fillMaxWidth())
            Store.version.intValue
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TvButton(Icons.Filled.Shuffle, "Aleatorio", active = player.shuffleModeEnabled, showLabel = false) {
                    player.shuffleModeEnabled = !player.shuffleModeEnabled }
                TvButton(Icons.Filled.SkipPrevious, "Anterior", showLabel = false) { player.seekToPrevious() }
                TvButton(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Reproducir",
                    Modifier.focusRequester(play), showLabel = false) { if (player.isPlaying) player.pause() else player.play() }
                TvButton(Icons.Filled.SkipNext, "Siguiente", showLabel = false) { player.seekToNext() }
                TvButton(if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    "Repetir", active = player.repeatMode != Player.REPEAT_MODE_OFF, showLabel = false) {
                    player.repeatMode = (player.repeatMode + 2) % 3 }
                TvButton(Icons.Filled.ThumbUp, "Me gusta", active = Store.isFavorite(item), showLabel = false) {
                    Store.toggleFavorite(item) }
            }
            TvButton(Icons.Filled.Lyrics, if (lyricsOn) "Ver cola" else "Ver letra", Modifier.padding(top = 10.dp)) {
                lyricsOn = !lyricsOn }
        }
        if (lyricsOn) {
            val lines = lyrics?.split('\n')
            LazyColumn(Modifier.fillMaxSize()) {
                if (lines == null) item { Loading() } else items(lines.chunked(4)) { block ->
                    var on by remember { mutableStateOf(false) }
                    Text(block.joinToString("\n"), Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }
                        .clip(RoundedCornerShape(12.dp)).background(if (on) Color(0x26FFFFFF) else Color.Transparent)
                        .focusable().padding(10.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
        } else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Text("A continuación", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium) }
            items(player.mediaItemCount) { i ->
                val q = player.getMediaItemAt(i).toItem() ?: return@items
                var on by remember { mutableStateOf(false) }
                val now = i == player.currentMediaItemIndex
                Row(Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }.clip(RoundedCornerShape(14.dp))
                    .background(if (on) Color.White else Color.Transparent).clickable { player.seekTo(i, 0); player.play() }
                    .padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(q.thumb, null, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (on) Ink else if (now) accent(true) else Color.White)
                        Text(q.author, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = if (on) Ink else Soft)
                    }
                }
            }
        }
    }
}
