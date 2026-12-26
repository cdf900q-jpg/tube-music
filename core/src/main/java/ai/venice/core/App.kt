@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package ai.venice.core

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Root : Screen
    data object Search : Screen
    data object Settings : Screen
    data class Watch(val item: Item) : Screen
    data object NowPlaying : Screen
    data class Remote(val item: Item) : Screen          // channel, artist or YouTube playlist
    data class Saved(val key: String, val title: String) : Screen
}

class Nav(val activity: VeniceActivity) {
    val stack = mutableStateListOf<Screen>(Screen.Root)
    var tab by mutableIntStateOf(0)
    /** Item whose options menu is open. */
    var menu by mutableStateOf<Item?>(null)
    /** The "+" sheet is open. */
    var creating by mutableStateOf(false)
    /** Short to show first when opening the Shorts tab. */
    var firstShort: Item? = null
    val music get() = activity.isMusic

    fun go(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    /** Tap on any result. In lists of songs, the rest of the list becomes the queue. */
    fun open(item: Item, list: List<Item> = listOf(item)) {
        if (item.kind != Kind.VIDEO) return go(Screen.Remote(item))
        if (!music) {
            stack.removeAll { it is Screen.Watch }
            return go(Screen.Watch(item))
        }
        play(list.filter { it.kind == Kind.VIDEO }, item)
    }

    fun play(songs: List<Item>, first: Item? = songs.firstOrNull(), shuffle: Boolean = false) {
        val p = activity.player ?: return
        if (songs.isEmpty()) return
        val start = if (shuffle) songs.indices.random() else songs.indexOfFirst { it.url == first?.url }.coerceAtLeast(0)
        p.shuffleModeEnabled = shuffle
        p.setMediaItems(songs.map { it.toMediaItem() }, start, 0)
        p.prepare()
        p.play()
    }
}

@Composable
fun App(activity: VeniceActivity) {
    val music = activity.isMusic
    val bg = Ink
    val base = Typography()
    fun TextStyle.heavy() = copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
    MaterialTheme(
        typography = base.copy(headlineSmall = base.headlineSmall.heavy(), titleLarge = base.titleLarge.heavy(),
            titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold)),
        colorScheme = darkColorScheme(
            primary = accent(music), onPrimary = Ink,
            background = bg, surface = bg, surfaceVariant = Card,
            surfaceContainer = Card, surfaceContainerLow = Card,
            surfaceContainerHigh = Color(0xFF1D1D27), secondaryContainer = Card,
            onBackground = Color(0xFFF4F4F6), onSurface = Color(0xFFF4F4F6), onSurfaceVariant = Soft,
        )
    ) {
        if (activity.isTv) return@MaterialTheme TvApp(activity)
        val nav = remember { Nav(activity) }
        val screen = nav.stack.last()
        BackHandler(nav.stack.size > 1 || nav.tab != 0) { if (nav.stack.size > 1) nav.back() else nav.tab = 0 }
        val immersive = activity.inPip || activity.fullscreen
        Surface(Modifier.fillMaxSize()) {
            Column(if (immersive) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(Modifier.weight(1f)) {
                    // What is underneath stays alive, so closing the song brings it back exactly as you left it.
                    // Shorts are the exception: they would go on playing behind.
                    val below = listOfNotNull(
                        Screen.Root.takeIf { music || nav.tab != 1 },
                        nav.stack.getOrNull(nav.stack.size - 2).takeIf { screen == Screen.NowPlaying },
                    )
                    (below + screen).distinct().forEach { layer -> key(layer) { Surface(Modifier.fillMaxSize()) {
                    when (layer) {
                        Screen.Root -> Root(nav)
                        Screen.Search -> SearchScreen(nav)
                        Screen.Settings -> Column { Header("Ajustes", nav); SettingsScreen(nav) }
                        is Screen.Watch -> WatchScreen(nav, layer.item)
                        Screen.NowPlaying -> NowPlayingScreen(nav)
                        is Screen.Remote -> RemoteScreen(nav, layer.item)
                        is Screen.Saved -> SavedScreen(nav, layer.key, layer.title)
                    }
                    } } }
                }
                val onShorts = !music && screen == Screen.Root && nav.tab == 1
                if (!immersive && !onShorts && screen != Screen.NowPlaying && screen !is Screen.Watch) MiniPlayer(nav)
                if (!immersive && screen != Screen.NowPlaying && screen !is Screen.Watch) BottomBar(nav)
            }
        }
        nav.menu?.let { ItemMenu(nav, it) }
        if (nav.creating) CreateSheet(nav)
    }
}

@Composable
private fun BottomBar(nav: Nav) {
    class Tab(val label: String, val off: ImageVector, val on: ImageVector)
    val tabs = if (nav.music) listOf(
        Tab("Inicio", Icons.Outlined.Home, Icons.Filled.Home), Tab("Explorar", Icons.Outlined.Explore, Icons.Filled.Explore),
        Tab("Biblioteca", Icons.Outlined.LibraryMusic, Icons.Filled.LibraryMusic),
    ) else listOf(
        Tab("Inicio", Icons.Outlined.Home, Icons.Filled.Home), Tab("Shorts", Icons.Outlined.Bolt, Icons.Filled.Bolt),
        Tab("Tú", Icons.Outlined.AccountCircle, Icons.Filled.AccountCircle),
    )
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp).height(64.dp)
        .floating(32.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        tabs.forEachIndexed { i, tab ->
            // The "+" in the middle of the video app
            if (!nav.music && i == 2) Box(Modifier.weight(1f), Alignment.Center) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(accent(false)).clickable { nav.creating = true },
                    Alignment.Center) { Icon(Icons.Filled.Add, "Crear", Modifier.size(28.dp), tint = Ink) }
            }
            val selected = nav.tab == i
            Box(Modifier.weight(if (selected) 1.7f else 1f).height(48.dp).clip(CircleShape)
                .background(if (selected) Color(0xFFF4F4F6) else Color.Transparent)
                .clickable { nav.tab = i; while (nav.stack.size > 1) nav.back() }, Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (selected) tab.on else tab.off, tab.label, tint = if (selected) Ink else Soft)
                    if (selected) Text("  " + tab.label, color = Ink, maxLines = 1, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

fun accent(music: Boolean) = if (music) Color(0xFF9B7BFF) else Color(0xFFFF4D5E)

/** A faint colour at the top that fades into the background, used behind the song that is playing. */
fun Modifier.glow(music: Boolean) = background(
    Brush.verticalGradient(listOf(accent(music).copy(alpha = .22f), Color.Transparent), endY = 700f)
)

@Composable
private fun Root(nav: Nav) = when (nav.tab) {
    0 -> HomeScreen(nav)
    1 -> if (nav.music) ExploreScreen(nav) else ShortsScreen(nav)
    else -> if (nav.music) MusicLibrary(nav) else YouScreen(nav)
}

/** Name of the app on the left, search and your profile on the right. */
@Composable
fun TopBar(nav: Nav) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            append(if (nav.music) "music" else "tube")
            withStyle(SpanStyle(color = accent(nav.music))) { append(".") }
        }, Modifier.weight(1f), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.4).sp)
        if (!nav.music) CastButton()
        IconButton({ nav.go(Screen.Search) }) { Icon(Icons.Filled.Search, "Buscar") }
        IconButton({ if (nav.music) nav.go(Screen.Settings) else nav.tab = 2 }) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(accent(nav.music)), Alignment.Center) {
                Icon(Icons.Filled.Person, if (nav.music) "Ajustes" else "Tú", Modifier.size(20.dp), tint = Ink)
            }
        }
    }
}

@Composable
fun Header(title: String, nav: Nav? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (nav != null) IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Message(text: String, retry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (retry != null) Button(retry, Modifier.padding(top = 12.dp)) { Text("Reintentar") }
    }
}

@Composable
fun Loading() = Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }

@Composable
fun Chips(labels: List<String>, selected: Int, explore: (() -> Unit)? = null, onSelect: (Int) -> Unit) {
    LazyRow(Modifier.padding(vertical = 8.dp), contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (explore != null) item {
            Box(Modifier.size(38.dp).clip(CircleShape).border(1.dp, Line, CircleShape).clickable(onClick = explore),
                Alignment.Center) { Icon(Icons.Outlined.Explore, "Explorar", Modifier.size(20.dp)) }
        }
        itemsIndexed(labels) { i, label ->
            val on = selected == i
            Box(Modifier.height(38.dp).clip(CircleShape).background(if (on) Color(0xFFF4F4F6) else Color.Transparent)
                .border(1.dp, if (on) Color(0xFFF4F4F6) else Line, CircleShape).clickable { onSelect(i) }
                .padding(horizontal = 18.dp), Alignment.Center) {
                Text(label, color = if (on) Ink else Color(0xFFD6D6DE), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun Thumbnail(item: Item, modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(item.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (item.duration > 0) Text(
            time(item.duration),
            Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = Color.White,
        )
    }
}

@Composable
fun Avatar(url: String, name: String, size: Int = 36) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(0xFF3E5C76)), Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
        if (url.isNotEmpty()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Big video preview, as in a video feed. */
@Composable
fun VideoCard(nav: Nav, item: Item, list: List<Item>) {
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = { nav.open(item, list) }, onLongClick = { nav.menu = item })) {
        Thumbnail(item, Modifier.padding(horizontal = 12.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(22.dp)))
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 18.dp)) {
            Box(Modifier.clickable(enabled = item.authorUrl.isNotEmpty()) {
                nav.go(Screen.Remote(Item(item.authorUrl, item.author, kind = Kind.CHANNEL, thumb = item.avatar)))
            }) { Avatar(item.avatar, item.author) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(listOf(item.author, item.info).filter { it.isNotEmpty() }.joinToString(" · "), maxLines = 2,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Downloads.progress[item.url]?.let {
                    LinearProgressIndicator({ it / 100f }, Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            IconButton({ nav.menu = item }) { Icon(Icons.Filled.MoreVert, "Opciones", Modifier.size(20.dp)) }
        }
    }
}

/** A video card in the video app, a compact row for everything else. */
@Composable
fun FeedItem(nav: Nav, item: Item, list: List<Item>) =
    if (!nav.music && item.kind == Kind.VIDEO) VideoCard(nav, item, list) else ItemRow(nav, item, list)

@Composable
fun ItemRow(nav: Nav, item: Item, list: List<Item>, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick ?: { nav.open(item, list) }, onLongClick = { nav.menu = item })
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val square = nav.music || item.kind == Kind.CHANNEL
        val shape = if (item.kind == Kind.CHANNEL) CircleShape else RoundedCornerShape(if (nav.music) 16.dp else 18.dp)
        Thumbnail(
            if (square) item.copy(duration = 0) else item,
            Modifier.width(if (square) 52.dp else 140.dp).height(if (square) 52.dp else 82.dp).clip(shape),
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, maxLines = if (nav.music) 1 else 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall)
            val second = if (nav.music) listOf(item.author, time(item.duration)) else listOf(item.author, item.info)
            val line = second.filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { item.info }
            if (line.isNotEmpty()) Text(line, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Downloads.progress[item.url]?.let {
                LinearProgressIndicator({ it / 100f }, Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        if (item.kind == Kind.VIDEO) IconButton({ nav.menu = item }) { Icon(Icons.Filled.MoreVert, "Opciones", Modifier.size(20.dp)) }
    }
}

/** A list loaded from YouTube that keeps loading as you scroll. */
@Composable
fun RemoteList(nav: Nav, loadKey: Any, load: suspend () -> Results, afterFirst: (@Composable () -> Unit)? = null,
               featured: Boolean = false) {
    var attempt by remember { mutableIntStateOf(0) }
    var items by remember(loadKey) { mutableStateOf<List<Item>>(emptyList()) }
    var more by remember(loadKey) { mutableStateOf<(suspend () -> Results)?>(null) }
    var busy by remember(loadKey) { mutableStateOf(true) }
    var error by remember(loadKey) { mutableStateOf<String?>(null) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(loadKey, attempt) {
        busy = true; error = null
        try { val r = load(); items = r.items; more = r.more }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Error" }
        busy = false
    }
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > state.layoutInfo.totalItemsCount - 6 } }
    LaunchedEffect(nearEnd, more) {
        val next = more ?: return@LaunchedEffect
        if (nearEnd && !busy) scope.launch {
            more = null
            runCatching { next() }.onSuccess { r -> items = (items + r.items).distinctBy { it.url }; more = r.more }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        if (featured && items.isNotEmpty()) item(key = "channels") { ChannelRail(nav, items) }
        items(items.take(1), key = { it.url }) { first ->
            if (featured && first.kind == Kind.VIDEO) Box(Modifier.padding(bottom = 16.dp)) {
                HeroCard(first, "Para ti", first.title, listOf(first.author, first.info).filter { it.isNotEmpty() }.joinToString(" · "),
                    time(first.duration), 340, accent(false), { nav.open(first, items) }, { nav.menu = first })
            } else FeedItem(nav, first, items)
        }
        if (afterFirst != null && items.isNotEmpty()) item(key = "after-first") { afterFirst() }
        items(items.drop(1), key = { it.url }) { FeedItem(nav, it, items) }
        item {
            when {
                busy -> Loading()
                error != null -> Message("No se pudo cargar. Revisa tu conexión.\n$error") { attempt++ }
                items.isEmpty() -> Message("Sin resultados")
            }
        }
    }
}

private val videoCategories = listOf(
    "Todos" to "you", "Música" to "q:música éxitos del momento", "Videojuegos" to "trending_gaming",
    "En directo" to "live", "Películas" to "q:tráilers de estrenos", "Pódcast" to "q:podcast en español",
    "Noticias" to "q:noticias de hoy", "Deportes" to "q:deportes resumen", "Comedia" to "q:comedia",
)

@Composable
private fun HomeScreen(nav: Nav) {
    var selected by remember { mutableIntStateOf(0) }
    Column {
        TopBar(nav)
        if (nav.music) MusicHome(nav) else {
            Chips(videoCategories.map { it.first }, selected, explore = { nav.go(Screen.Search) }) { selected = it }
            val id = videoCategories[selected].second
            val shelf: (@Composable () -> Unit)? = if (id == "you") ({ ShortsShelf(nav) }) else null
            RemoteList(nav, id, { home(nav, id) }, shelf, featured = id == "you")
        }
    }
}

/** "q:" entries are searches, the rest are YouTube's own trending lists. */
private suspend fun home(nav: Nav, id: String): Results =
    if (id == "you") {
        val mine = Taste.recommend(music = false)
        // Nothing learnt yet: start with something popular
        if (mine.isNotEmpty()) Results(mine) else Yt.search("videos populares hoy", "videos")
    }
    else if (id.startsWith("q:")) Yt.search(id.removePrefix("q:"), if (nav.music) "music_songs" else "videos")
    else Yt.trending(id)

private val shelves = listOf(
    "Éxitos del momento" to "éxitos del momento", "Reguetón" to "reguetón éxitos",
    "Para relajarte" to "música relajante", "Clásicos" to "clásicos de siempre",
)

private val moods = listOf(
    "Energía" to "música con energía", "Relax" to "música para relajarse", "Fiesta" to "música de fiesta",
    "Entrenamiento" to "música para entrenar", "Concentración" to "música para concentrarse", "Románticas" to "canciones románticas",
    "Para dormir" to "música para dormir",
)

@Composable
private fun MusicHome(nav: Nav) {
    Store.version.intValue
    var mood by remember { mutableIntStateOf(-1) }
    val recent = remember { Store.list("history").take(12) }
    val artists = remember { Taste.favorites(2) }
    val favorites = Store.list("fav").filter { it.kind == Kind.VIDEO }.take(12)
    var picks by remember { mutableStateOf<List<Item>>(emptyList()) }
    LaunchedEffect(Unit) {
        picks = Taste.recommend(music = true)
            .ifEmpty { runCatching { Yt.search("éxitos del momento", "music_songs").items }.getOrDefault(emptyList()) }
    }
    Column {
        Chips(moods.map { it.first }, mood) { mood = if (mood == it) -1 else it }
        if (mood >= 0) RemoteList(nav, mood, { Yt.search(moods[mood].second, "music_songs") })
        else LazyColumn(Modifier.fillMaxSize()) {
            // One single item: a card that appears later on top of the list would be left out of sight
            item(key = "picks") {
                Column {
                    picks.firstOrNull { it.kind == Kind.VIDEO }?.let { first ->
                        HeroCard(first, "Hecho para ti", "Tu mezcla", picks.map { it.author }.distinct().take(3).joinToString(", "),
                            "${picks.size} canciones", 270, accent(true), { nav.play(picks.filter { it.kind == Kind.VIDEO }) })
                    }
                    if (picks.isNotEmpty()) QuickPicks(nav, picks) else Loading()
                }
            }
            if (recent.isNotEmpty()) item { Shelf(nav, "Volver a escuchar", recent) }
            artists.forEach { artist -> item(key = "artist:$artist") { SearchShelf(nav, "Más de $artist", artist) } }
            if (favorites.isNotEmpty()) item { Shelf(nav, "Tus favoritos", favorites) }
            items(shelves) { (title, query) -> SearchShelf(nav, title, query) }
        }
    }
}

@Composable
private fun SearchShelf(nav: Nav, title: String, query: String) {
            var songs by remember { mutableStateOf<List<Item>?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(query) {
                runCatching { Yt.search(query, "music_songs") }.onSuccess { songs = it.items }.onFailure { failed = true }
            }
            val list = songs
            if (list != null) Shelf(nav, title, list)
            else { Section(title); if (failed) Message("No se pudo cargar") else Loading() }
}

/** A title and a sideways row of covers. */
@Composable
private fun Shelf(nav: Nav, title: String, list: List<Item>, wide: Boolean = false, all: (() -> Unit)? = null) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Section(title) }
            if (all != null) OutlinedButton(all, Modifier.padding(end = 12.dp)) { Text("Ver todo", color = Color.White) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list) { item ->
                Column(Modifier.width(150.dp).combinedClickable(onClick = { nav.open(item, list) }, onLongClick = { nav.menu = item })) {
                    Thumbnail(item.copy(duration = if (wide) item.duration else 0),
                        Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 1f).clip(RoundedCornerShape(22.dp)))
                    Text(item.title, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                    Text(item.author, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) =
    Text(text, Modifier.padding(12.dp, 18.dp, 12.dp, 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

@Composable
private fun SearchScreen(nav: Nav) {
    var text by rememberSaved()
    var query by rememberSavedQuery()
    var filter by remember { mutableIntStateOf(0) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    val focus = LocalFocusManager.current
    val filters = if (nav.music) listOf("Canciones" to "music_songs", "Álbumes" to "music_albums",
        "Artistas" to "music_artists", "Listas" to "music_playlists")
    else listOf("Vídeos" to "videos", "Canales" to "channels", "Listas" to "playlists")

    fun run(q: String) {
        if (q.isBlank()) return
        text = q.trim(); query = q.trim(); focus.clearFocus(); Store.addSearch(q.trim())
    }
    LaunchedEffect(text) {
        if (text.isBlank() || text == query) suggestions = emptyList()
        else { delay(250); suggestions = runCatching { Yt.suggestions(text) }.getOrDefault(emptyList()) }
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            TextField(
                text, { text = it }, Modifier.weight(1f),
                placeholder = { Text(if (nav.music) "Buscar canciones y artistas" else "Buscar en Tube") },
                trailingIcon = { if (text.isNotEmpty()) IconButton({ text = ""; query = "" }) { Icon(Icons.Filled.Close, "Borrar") } },
                singleLine = true, shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Card, unfocusedContainerColor = Card,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run(text) }),
            )
        }
        when {
            text.isNotBlank() && text != query -> LazyColumn { items(suggestions) { Suggestion(it, Icons.Filled.Search) { run(it) } } }
            query.isBlank() -> {
                Store.version.intValue
                LazyColumn { items(Store.searches()) { Suggestion(it, Icons.Filled.History) { run(it) } } }
            }
            else -> {
                Chips(filters.map { it.first }, filter) { filter = it }
                val f = filters[filter].second
                RemoteList(nav, "$query|$f", { Yt.search(query, f) })
            }
        }
    }
}

// The search box keeps its contents while you visit other screens.
private val savedText = mutableStateOf("")
private val savedQuery = mutableStateOf("")
@Composable private fun rememberSaved() = remember { savedText }
@Composable private fun rememberSavedQuery() = remember { savedQuery }

@Composable
private fun Suggestion(text: String, icon: ImageVector, onClick: () -> Unit) =
    ListItem({ Text(text) }, Modifier.clickable(onClick = onClick), leadingContent = { Icon(icon, null) })

@Composable
private fun BigRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) =
    ListItem(
        { Text(title) }, Modifier.clickable(onClick = onClick),
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, null) },
    )

@Composable
private fun SavedScreen(nav: Nav, key: String, title: String, back: Boolean = true) {
    Store.version.intValue
    val list = Store.list(key)
    Column {
        Header(title, if (back) nav else null) {
            if (key.startsWith("pl:")) IconButton({ nav.back(); Store.deletePlaylist(key.removePrefix("pl:")) }) {
                Icon(Icons.Filled.Delete, "Eliminar lista")
            }
        }
        val pending = if (key == "downloads") Downloads.progress.entries.toList() else emptyList()
        pending.forEach { LinearProgressIndicator({ it.value / 100f }, Modifier.fillMaxWidth().padding(16.dp)) }
        if (list.isEmpty() && pending.isEmpty()) Message("Todavía no hay nada aquí")
        if (nav.music && list.any { it.kind == Kind.VIDEO }) PlayButtons(nav, list)
        LazyColumn { items(list, key = { it.url }) { ItemRow(nav, it, list) } }
    }
}

@Composable
private fun PlayButtons(nav: Nav, list: List<Item>) {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button({ nav.play(list.filter { it.kind == Kind.VIDEO }) }) { Icon(Icons.Filled.PlayArrow, null); Text("Reproducir") }
        OutlinedButton({ nav.play(list.filter { it.kind == Kind.VIDEO }, shuffle = true) }) {
            Icon(Icons.Filled.Shuffle, null); Text(" Aleatorio")
        }
    }
}

/** Channel, artist, album or YouTube playlist. */
@Composable
private fun RemoteScreen(nav: Nav, item: Item) {
    Column {
        Header(item.title, nav) {
            Store.version.intValue
            IconButton({ Store.toggleFavorite(item) }) {
                Icon(if (Store.isFavorite(item)) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, "Favorito")
            }
        }
        if (item.kind == Kind.PLAYLIST) RemoteList(nav, item.url, { Yt.playlist(item.url) })
        else {
            var tabs by remember { mutableStateOf<List<Pair<String, suspend () -> Results>>?>(null) }
            var error by remember { mutableStateOf<String?>(null) }
            var selected by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) {
                runCatching { Yt.channel(item.url) }.onSuccess { tabs = it }.onFailure { error = it.message }
            }
            val t = tabs
            when {
                error != null -> Message("No se pudo cargar\n$error")
                t == null -> Loading()
                // Artist channels with no tabs: show their songs instead
                t.isEmpty() -> RemoteList(nav, item.url, { Yt.search(item.title, if (nav.music) "music_songs" else "videos") })
                else -> {
                    val extra = if (nav.music) listOf("Canciones" to suspend { Yt.search(item.title, "music_songs") }) else emptyList()
                    val all = extra + t
                    Chips(all.map { it.first }, selected) { selected = it }
                    RemoteList(nav, selected, all[selected].second)
                }
            }
        }
    }
}

/** Options for one video or song. */
@Composable
private fun ItemMenu(nav: Nav, item: Item) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    val close = { nav.menu = null }
    ModalBottomSheet(close) {
        Text(item.title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 2, fontWeight = FontWeight.Bold)
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            if (choosing) {
                items(Store.playlists()) { name -> Suggestion(name, Icons.AutoMirrored.Filled.QueueMusic) { Store.addToPlaylist(name, item); close() } }
                item {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), label = { Text("Lista nueva") }, singleLine = true)
                        Button({ Store.addToPlaylist(newName.trim(), item); close() }, Modifier.padding(start = 8.dp),
                            enabled = newName.isNotBlank()) { Text("Crear") }
                    }
                }
            } else {
                val player = nav.activity.player
                if (nav.music && player != null) {
                    item { Suggestion("Reproducir a continuación", Icons.Filled.SkipNext) {
                        if (player.mediaItemCount == 0) nav.play(listOf(item))
                        else player.addMediaItem(player.currentMediaItemIndex + 1, item.toMediaItem())
                        close()
                    } }
                    item { Suggestion("Añadir a la cola", Icons.AutoMirrored.Filled.QueueMusic) {
                        if (player.mediaItemCount == 0) nav.play(listOf(item)) else player.addMediaItem(item.toMediaItem())
                        close()
                    } }
                }
                item { Suggestion(if (Store.isFavorite(item)) "Quitar de favoritos" else "Añadir a favoritos", Icons.Filled.Favorite) {
                    Store.toggleFavorite(item); close()
                } }
                item { Suggestion(if (Store.isLater(item)) "Quitar de Ver más tarde" else "Ver más tarde", Icons.Filled.WatchLater) {
                    Store.toggleLater(item); close()
                } }
                item { Suggestion("Añadir a lista", Icons.AutoMirrored.Filled.PlaylistAdd) { choosing = true } }
                if (item.local.isEmpty()) item { Suggestion("Descargar", Icons.Filled.Download) {
                    Downloads.start(context, item, !nav.music); close()
                } } else item { Suggestion("Borrar descarga", Icons.Filled.Delete) { Downloads.delete(context, item); close() } }
                item { Suggestion("Compartir", Icons.Filled.Share) { share(context, item); close() } }
                if (!Store.isDisliked(item)) item { Suggestion("No me interesa", Icons.Filled.NotInterested) {
                    Store.toggleDislike(item); close()
                } }
                if (item.authorUrl.isNotEmpty()) item { Suggestion(if (nav.music) "Ver artista" else "Ver canal", Icons.Filled.Person) {
                    close(); nav.go(Screen.Remote(Item(item.authorUrl, item.author, kind = Kind.CHANNEL)))
                } }
                // Lets you remove an entry from the list you are looking at
                val screen = nav.stack.last()
                if (screen is Screen.Saved && screen.key != "downloads" && screen.key != "fav")
                    item { Suggestion("Quitar de esta lista", Icons.Filled.Close) {
                        Store.save(screen.key, Store.list(screen.key).filter { it.url != item.url }); close()
                    } }
            }
        }
    }
}

fun share(context: android.content.Context, item: Item) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, item.url)
    context.startActivity(android.content.Intent.createChooser(send, "Compartir"))
}
