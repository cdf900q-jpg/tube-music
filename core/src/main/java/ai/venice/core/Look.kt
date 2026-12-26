@file:OptIn(ExperimentalFoundationApi::class)

package ai.venice.core

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

private val dim = Color(0xFFAAAAAA)

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Text(
            action,
            Modifier.clip(CircleShape).background(Color(0x1AFFFFFF)).clickable(onClick = onAction)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

// ---------------------------------------------------------------- "You" tab of the video app

@Composable
fun YouScreen(nav: Nav) {
    Store.version.intValue
    val history = Store.list("history")
    val lists = Store.playlists()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(end = 4.dp), Arrangement.End) {
                CastButton()
                IconButton({ nav.go(Screen.Search) }) { Icon(Icons.Filled.Search, "Buscar") }
                IconButton({ nav.go(Screen.Settings) }) { Icon(Icons.Filled.Settings, "Ajustes") }
            }
        }
        item {
            Row(Modifier.padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar("", "T", 64)
                Column(Modifier.padding(start = 16.dp)) {
                    Text("Tú", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                    Text("Guardado en este teléfono", style = MaterialTheme.typography.bodySmall, color = dim)
                }
            }
        }
        item { SectionTitle("Historial", "Ver todo") { nav.go(Screen.Saved("history", "Historial")) } }
        item {
            if (history.isEmpty()) Text("Lo que veas aparecerá aquí", Modifier.padding(16.dp), color = dim)
            else LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(history.take(12)) { item -> Poster(item, 168, 108, onClick = { nav.open(item) }, onLong = { nav.menu = item }) }
            }
        }
        item { SectionTitle("Tu espacio") }
        item {
            TileRow {
                Tile(Icons.Filled.ThumbUp, "Me gustan", "${Store.list("fav").size} vídeos", accent(false), Modifier.weight(1f)) {
                    nav.go(Screen.Saved("fav", "Vídeos que me gustan")) }
                Tile(Icons.Filled.WatchLater, "Más tarde", "${Store.list("later").size} vídeos", Card, Modifier.weight(1f)) {
                    nav.go(Screen.Saved("later", "Ver más tarde")) }
            }
        }
        item {
            TileRow {
                Tile(Icons.Filled.Download, "Descargas", "${Store.list("downloads").size} sin conexión", Card, Modifier.weight(1f)) {
                    nav.go(Screen.Saved("downloads", "Descargas")) }
                Tile(Icons.Filled.Settings, "Ajustes", "Calidad y más", Card, Modifier.weight(1f)) { nav.go(Screen.Settings) }
            }
        }
        if (lists.isNotEmpty()) item { SectionTitle("Tus listas") }
        items(lists) { name ->
            ListRow(Icons.AutoMirrored.Filled.QueueMusic, name, "${Store.list("pl:$name").size} vídeos", Card) {
                nav.go(Screen.Saved("pl:$name", name)) }
        }
    }
}

/** Opens the phone's own screen for sending the picture to a TV. */
@Composable
fun CastButton() {
    val context = androidx.compose.ui.platform.LocalContext.current
    IconButton({
        val cast = android.content.Intent(android.provider.Settings.ACTION_CAST_SETTINGS)
        runCatching { context.startActivity(cast) }.onFailure {
            android.widget.Toast.makeText(context, "Este teléfono no permite enviar a la tele", android.widget.Toast.LENGTH_SHORT).show()
        }
    }) { Icon(Icons.Filled.Cast, "Enviar a la tele") }
}

/** What the "+" button offers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateSheet(nav: Nav) {
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var link by remember { mutableStateOf<String?>(null) }
    val close = { nav.creating = false }
    ModalBottomSheet(close) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Crear", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            IconButton(close) { Icon(Icons.Filled.Close, "Cerrar") }
        }
        if (naming) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(name, { name = it }, Modifier.weight(1f), label = { Text("Nombre de la lista") }, singleLine = true)
            Button({ Store.createPlaylist(name.trim()); close(); nav.tab = 2 }, Modifier.padding(start = 8.dp),
                enabled = name.isNotBlank()) { Text("Crear") }
        } else if (link != null) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(link!!, { link = it }, Modifier.weight(1f), label = { Text("Enlace del vídeo") }, singleLine = true)
            Button({
                val id = Yt.videoId(link!!)
                close()
                nav.open(Item("https://www.youtube.com/watch?v=$id", "Vídeo"))
            }, Modifier.padding(start = 8.dp), enabled = Yt.videoId(link!!).isNotEmpty()) { Text("Abrir") }
        } else {
            CreateRow(Icons.Filled.PlaylistAdd, "Crear una lista") { naming = true }
            CreateRow(Icons.Filled.Link, "Abrir un enlace") { link = "" }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CreateRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF3A3A3A)), Alignment.Center) { Icon(icon, null) }
        Text(title, Modifier.padding(start = 16.dp))
    }
}

// ---------------------------------------------------------------- music app

/** Songs in columns of four that slide sideways. */
@Composable
fun QuickPicks(nav: Nav, songs: List<Item>) {
    Column {
        SectionTitle("Selección rápida", "Reproducir todo") { nav.play(songs.filter { it.kind == Kind.VIDEO }) }
        LazyHorizontalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().height(248.dp),
            contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(songs.take(20)) { song ->
                Row(Modifier.width(320.dp).combinedClickable(onClick = { nav.open(song, songs) }, onLongClick = { nav.menu = song }),
                    verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(song.thumb, null, Modifier.size(50.dp).clip(RoundedCornerShape(16.dp)).background(Card),
                        contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(song.author, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = dim)
                    }
                    IconButton({ nav.menu = song }) { Icon(Icons.Filled.MoreVert, "Opciones", Modifier.size(20.dp)) }
                }
            }
        }
    }
}

private val genres = listOf(
    "Pop" to 0xFFB83280, "Reguetón" to 0xFFB4531D, "Salsa" to 0xFFB52B2B, "Bachata" to 0xFF6B46C1,
    "Rock" to 0xFF2B6CB0, "Hip hop" to 0xFF2C7A7B, "Electrónica" to 0xFF0C6A84, "Baladas" to 0xFF4C7A34,
    "Infantil" to 0xFF9C6B12, "Cumbia" to 0xFF25734A, "Regional mexicano" to 0xFF795548, "Clásica" to 0xFF546E7A,
)

/** Explore: three big buttons and the grid of moods and genres. */
@Composable
fun ExploreScreen(nav: Nav) {
    var chosen by remember { mutableStateOf<Pair<String, String>?>(null) }
    Column {
        TopBar(nav)
        val c = chosen
        if (c != null) {
            androidx.activity.compose.BackHandler(nav.stack.size == 1) { chosen = null }
            SectionTitle(c.first, "Volver") { chosen = null }
            RemoteList(nav, c.second, { Yt.search(c.second, "music_songs") })
        } else LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.padding(12.dp, 4.dp, 12.dp, 10.dp).fillMaxWidth().height(52.dp).clip(CircleShape).background(Card)
                    .clickable { nav.go(Screen.Search) }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, tint = dim)
                    Text("Canciones, artistas o álbumes", Modifier.padding(start = 12.dp), color = dim)
                }
            }
            item {
                TileRow {
                    Tile(Icons.Filled.NewReleases, "Novedades", "Lo que acaba de salir", accent(true), Modifier.weight(1f)) {
                        chosen = "Nuevos lanzamientos" to "novedades musicales" }
                    Tile(Icons.Filled.BarChart, "Éxitos", "Lo más escuchado", Card, Modifier.weight(1f)) {
                        chosen = "Listas de éxitos" to "éxitos del momento" }
                }
            }
            item { SectionTitle("Géneros") }
            items(genres.chunked(2)) { pair ->
                TileRow {
                    pair.forEach { (name, color) ->
                        Box(Modifier.weight(1f).height(90.dp).clip(RoundedCornerShape(26.dp)).background(Color(color))
                            .clickable { chosen = name to name.lowercase() }) {
                            Box(Modifier.align(Alignment.BottomEnd).offset(18.dp, 24.dp).size(70.dp)
                                .border(12.dp, Color(0x38FFFFFF), CircleShape))
                            Text(name, Modifier.padding(16.dp), color = Color.White, maxLines = 2,
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MusicLibrary(nav: Nav) {
    Store.version.intValue
    var filter by remember { mutableIntStateOf(0) }
    val liked = Store.list("fav")
    val downloads = Store.list("downloads")
    val history = Store.list("history")
    Column {
        TopBar(nav)
        Chips(listOf("Listas", "Canciones", "Artistas", "Descargas"), filter) { filter = it }
        LazyColumn(Modifier.fillMaxSize()) {
            when (filter) {
                0 -> {
                    item {
                        TileRow {
                            Tile(Icons.Filled.ThumbUp, "Te gusta", "${liked.size} canciones", accent(true), Modifier.weight(1f)) {
                                nav.go(Screen.Saved("fav", "Música que te gusta")) }
                            Tile(Icons.Filled.Download, "Descargas", "${downloads.size} canciones", Card, Modifier.weight(1f)) {
                                nav.go(Screen.Saved("downloads", "Descargas")) }
                        }
                    }
                    item { ListRow(Icons.Filled.WatchLater, "Para más tarde", "${Store.list("later").size} canciones", Card) {
                        nav.go(Screen.Saved("later", "Para más tarde")) } }
                    item { ListRow(Icons.Filled.History, "Historial", "${history.size} canciones", Card) {
                        nav.go(Screen.Saved("history", "Historial")) } }
                    items(Store.playlists()) { name ->
                        ListRow(Icons.AutoMirrored.Filled.QueueMusic, name, "${Store.list("pl:$name").size} canciones",
                            Card) { nav.go(Screen.Saved("pl:$name", name)) }
                    }
                    if (history.isNotEmpty()) item { SectionTitle("Escuchado hace poco") }
                    items(history.take(10), key = { it.url }) { ItemRow(nav, it, history) }
                }
                1 -> {
                    val songs = (liked + history).filter { it.kind == Kind.VIDEO }.distinctBy { it.url }
                    items(songs) { ItemRow(nav, it, songs) }
                    if (songs.isEmpty()) item { Message("Las canciones que escuches aparecerán aquí") }
                }
                2 -> {
                    val artists = (liked.filter { it.kind == Kind.CHANNEL } + (history + liked)
                        .filter { it.authorUrl.isNotEmpty() }
                        .map { Item(it.authorUrl, it.author.removeSuffix(" - Topic"), thumb = it.avatar.ifEmpty { it.thumb },
                            kind = Kind.CHANNEL) }).distinctBy { it.url }
                    items(artists) { ItemRow(nav, it, artists) }
                    if (artists.isEmpty()) item { Message("Aquí saldrán los artistas que escuches") }
                }
                else -> {
                    items(downloads) { ItemRow(nav, it, downloads) }
                    if (downloads.isEmpty()) item { Message("Descarga canciones para escucharlas sin conexión") }
                }
            }
        }
    }
}

@Composable
private fun ListRow(icon: ImageVector, title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(color), Alignment.Center) { Icon(icon, null) }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = dim)
        }
    }
}
