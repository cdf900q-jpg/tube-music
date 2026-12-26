@file:OptIn(ExperimentalFoundationApi::class)
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ai.venice.core

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage

// YouTube has no public list of shorts, so several searches that return mostly short videos are chained
private val queries = listOf("short divertido #short", "short viral #short", "short animales #short",
    "short música #short", "short fútbol #short", "short curiosidades #short")

/** The row of short videos in the middle of the home feed. */
@Composable
fun ShortsShelf(nav: Nav) {
    var shorts by remember { mutableStateOf<List<Item>>(emptyList()) }
    LaunchedEffect(Unit) {
        shorts = runCatching { batch(0).items.filter { it.kind == Kind.VIDEO && it.duration in 1..180 }.take(10) }
            .getOrDefault(emptyList())
    }
    if (shorts.isEmpty()) return
    Column(Modifier.padding(bottom = 16.dp)) {
        Row(Modifier.padding(12.dp, 4.dp, 12.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Shorts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shorts) { s -> Poster(s, 142, 236, onClick = { nav.firstShort = s; nav.tab = 1 }) }
        }
    }
}

private suspend fun batch(n: Int): Results {
    val r = Yt.search(queries[n], "videos")
    return Results(r.items, if (n + 1 < queries.size) suspend { batch(n + 1) } else r.more)
}

/** Short vertical videos, one per screen. Swipe up for the next one. */
@Composable
fun ShortsScreen(nav: Nav) {
    var shorts by remember { mutableStateOf<List<Item>>(emptyList()) }
    var more by remember { mutableStateOf<(suspend () -> Results)?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    fun only(l: List<Item>) = l.filter { it.kind == Kind.VIDEO && it.duration in 1..180 }

    LaunchedEffect(attempt) {
        error = null
        runCatching { batch(0) }
            .onSuccess {
                val first = listOfNotNull(nav.firstShort)
                nav.firstShort = null
                shorts = (first + only(it.items)).distinctBy { s -> s.url }; more = it.more
            }
            .onFailure { error = it.message ?: "Error" }
    }
    val player = nav.activity.player
    // Leaving the tab stops the short so that it does not stay in the mini player
    DisposableEffect(player) {
        onDispose {
            if (player?.currentMediaItem?.mediaMetadata?.extras?.getBoolean("short") == true) {
                player.stop(); player.clearMediaItems()
            }
            player?.repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    if (shorts.isEmpty()) {
        if (error != null) Message("No se pudo cargar\n$error") { attempt++ } else Loading()
        return
    }
    val pager = rememberPagerState { shorts.size }
    LaunchedEffect(pager.settledPage, more) {
        val next = more ?: return@LaunchedEffect
        if (pager.settledPage > shorts.size - 4) runCatching { next() }.onSuccess {
            shorts = (shorts + only(it.items)).distinctBy { s -> s.url }; more = it.more
        }
    }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pager.settledPage, player) {
        val p = player ?: return@LaunchedEffect
        val item = shorts[pager.settledPage]
        failed = null
        p.stop()
        runCatching { Yt.details(item.url) }.onSuccess { d ->
            val media = videoMedia(d, Store.quality, short = true)
            if (media == null) failed = "No se puede reproducir" else {
                p.repeatMode = Player.REPEAT_MODE_ONE
                p.setMediaItem(media)
                p.prepare()
                p.play()
            }
        }.onFailure { failed = it.message }
    }

    val context = LocalContext.current
    var commentsFor by remember { mutableStateOf<Item?>(null) }
    commentsFor?.let { CommentsSheet(it) { commentsFor = null } }
    VerticalPager(pager, Modifier.fillMaxSize().background(Color.Black)) { page ->
        val item = shorts[page]
        Box(Modifier.fillMaxSize().clickable { if (player?.isPlaying == true) player.pause() else player?.play() }) {
            AsyncImage(item.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            if (page == pager.settledPage && player?.currentMediaItem?.mediaId == item.url) AndroidView(
                factory = { c -> PlayerView(c).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT } },
                update = { it.player = player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
            if (page == pager.settledPage && failed != null) Box(Modifier.align(Alignment.Center)) { Message(failed!!) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, .6f to Color.Transparent,
                1f to Color(0xD9000000))))
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("shorts.", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleLarge)
                IconButton({ nav.go(Screen.Search) }) { Icon(Icons.Filled.Search, "Buscar", tint = Color.White) }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 16.dp).floating(30.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Store.version.intValue
                val liked = Store.isFavorite(item)
                Side(Icons.Filled.ThumbUp, "Me gusta", if (liked) accent(false) else Color.White) { Store.toggleFavorite(item) }
                Side(Icons.Filled.ThumbDown, "No", if (Store.isDisliked(item)) accent(false) else Color.White) {
                    Store.toggleDislike(item)
                }
                Side(Icons.Filled.Comment, "Opinar") { commentsFor = item }
                Side(Icons.Filled.Share, "Enviar") { share(context, item) }
                Side(Icons.Filled.MoreHoriz, "Más") { nav.menu = item }
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(.76f).padding(18.dp, 18.dp)) {
                Row(Modifier.clickable(enabled = item.authorUrl.isNotEmpty()) {
                    nav.go(Screen.Remote(Item(item.authorUrl, item.author, kind = Kind.CHANNEL, thumb = item.avatar)))
                }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(item.avatar, item.author, 36)
                    Text("  " + item.author, color = Color.White, maxLines = 1, fontWeight = FontWeight.Bold)
                }
                Text(item.title, Modifier.padding(top = 10.dp), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                val tick = rememberPlayerTick(player)
                if (page == pager.settledPage) LinearProgressIndicator(
                    { if (tick >= 0 && player != null && player.duration > 0) player.currentPosition.toFloat() / player.duration else 0f },
                    Modifier.fillMaxWidth().padding(top = 12.dp).height(4.dp), color = Color.White, trackColor = Color(0x4DFFFFFF))
            }
        }
    }
}

@Composable
private fun Side(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Column(Modifier.width(58.dp).clickable(onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(24.dp), tint = tint)
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
