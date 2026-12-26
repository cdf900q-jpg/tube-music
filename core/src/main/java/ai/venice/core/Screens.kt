@file:OptIn(ExperimentalMaterial3Api::class)
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ai.venice.core

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.MediaPlayer
import android.media.audiofx.Equalizer
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Redraws whenever the player changes, and twice a second for the progress bar. */
@Composable
fun rememberPlayerTick(player: MediaController?): Int {
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) { tick++ }
        }
        player?.addListener(l)
        onDispose { player?.removeListener(l) }
    }
    LaunchedEffect(player) { while (true) { delay(500); if (player?.isPlaying == true) tick++ } }
    return tick
}

@Composable
fun MiniPlayer(nav: Nav) {
    val player = nav.activity.player ?: return
    rememberPlayerTick(player)
    val item = player.currentMediaItem?.toItem() ?: return
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp).height(62.dp).floating(31.dp)
        .clickable { if (nav.music) nav.go(Screen.NowPlaying) else nav.go(Screen.Watch(item)) }.padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(item.thumb, null, Modifier.size(46.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(item.author, maxLines = 1, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (nav.music) IconButton({ player.seekToNext() }) { Icon(Icons.Filled.SkipNext, "Siguiente") }
        else IconButton({ player.stop(); player.clearMediaItems() }) { Icon(Icons.Filled.Close, "Cerrar") }
        FilledIconButton({ if (player.isPlaying) player.pause() else player.play() }, Modifier.size(46.dp)) {
            Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Reproducir o pausar")
        }
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(8.dp).widthIn(min = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        Icon(icon, label, tint = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

/** Rounded button with icon and text, as under a video. */
@Composable
private fun Pill(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(20.dp)).background(if (active) Color(0xFFF1F1F1) else Color(0xFF272727))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (active) Color(0xFF0F0F0F) else Color(0xFFF1F1F1)
        Icon(icon, null, Modifier.size(20.dp), tint = color)
        Text(" $label", style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
    }
}

@Composable
private fun Panel(title: String, hint: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp).clip(RoundedCornerShape(24.dp)).background(Card)
        .clickable(onClick = onClick).padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (hint != null) Text(hint, Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CommentRow(c: Comment) {
    var replies by remember(c) { mutableStateOf<List<Comment>>(emptyList()) }
    var loading by remember(c) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp)) {
        Avatar(c.avatar, c.author.removePrefix("@"), 32)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(c.author + " · " + c.info, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(c.text, style = MaterialTheme.typography.bodyMedium)
            val load = c.replies
            if (load != null) {
                val label = when {
                    loading -> "Cargando…"
                    replies.isNotEmpty() -> "Ocultar respuestas"
                    c.replyCount > 0 -> "Ver ${c.replyCount} respuestas"
                    else -> "Ver respuestas"
                }
                Text(label, Modifier.clickable(enabled = !loading) {
                    if (replies.isNotEmpty()) replies = emptyList() else {
                        loading = true
                        scope.launch { replies = runCatching { load().list }.getOrDefault(emptyList()); loading = false }
                    }
                }.padding(vertical = 8.dp), color = Color(0xFF3EA6FF), style = MaterialTheme.typography.labelLarge)
                replies.forEach { CommentRow(it) }
            }
        }
    }
}

@Composable
private fun Option(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Text(title, Modifier.weight(1f).padding(start = 20.dp))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The two thumbs share one rounded button. */
@Composable
private fun LikeDislike(label: String, liked: Boolean, disliked: Boolean, like: () -> Unit, dislike: () -> Unit) {
    Row(Modifier.height(44.dp).clip(CircleShape).background(Color(0xFFF4F4F6)), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.fillMaxHeight().clickable(onClick = like).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Me gusta", Modifier.size(19.dp), tint = Ink)
            Text("  $label", color = Ink, maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.width(1.dp).height(22.dp).background(Color(0xFFC4C4CC)))
        Box(Modifier.fillMaxHeight().clickable(onClick = dislike).padding(horizontal = 15.dp), Alignment.Center) {
            Icon(if (disliked) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, "No me gusta", Modifier.size(19.dp), tint = Ink)
        }
    }
}

/** Comments sliding up over a short. */
@Composable
fun CommentsSheet(item: Item, onClose: () -> Unit) {
    var comments by remember(item.url) { mutableStateOf<Comments?>(null) }
    LaunchedEffect(item.url) { comments = runCatching { Yt.comments(item.url) }.getOrDefault(Comments(emptyList())) }
    ModalBottomSheet(onClose) {
        Text("Comentarios", Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        LazyColumn(Modifier.fillMaxHeight(.7f)) {
            item { if (comments == null) Loading() else if (comments!!.list.isEmpty()) Message("No hay comentarios") }
            items(comments?.list.orEmpty()) { CommentRow(it) }
        }
    }
}

@Composable
private fun SleepDialog(onClose: () -> Unit) {
    AlertDialog(onClose, confirmButton = { TextButton(onClose) { Text("Cerrar") } }, title = { Text("Apagar en…") }, text = {
        Column {
            listOf(0 to "No apagar", 15 to "15 minutos", 30 to "30 minutos", 45 to "45 minutos", 60 to "1 hora", 90 to "1 hora y media")
                .forEach { (minutes, label) ->
                    ListItem({ Text(label) }, Modifier.clickable {
                        Store.sleepAt = if (minutes == 0) 0 else System.currentTimeMillis() + minutes * 60_000L
                        onClose()
                    })
                }
        }
    })
}

/** The video with its sound and subtitles, at the best quality up to the chosen one. */
fun videoMedia(d: Details, quality: Int, short: Boolean = false): MediaItem? {
    val extra = Bundle().apply { putBoolean("video", true); putBoolean("short", short); putInt("quality", quality) }
    val v = d.videos.filter { it.height <= quality }.maxByOrNull { it.height } ?: d.videos.lastOrNull()
    val url = when {
        d.hls.isNotEmpty() && v == null -> d.hls
        v != null && d.audioUrl.isNotEmpty() -> { extra.putString("audioUrl", d.audioUrl); v.url }
        else -> d.muxed?.url ?: d.hls
    }
    if (url.isEmpty()) return null
    return d.item.toMediaItem(url, extra).buildUpon().setSubtitleConfigurations(d.subs.map {
        MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(it.url))
            .setMimeType(MimeTypes.TEXT_VTT).setLanguage(it.language).setLabel(it.label).build()
    }).build()
}

/** Double tap on the right or left half jumps 10 seconds, as usual in video apps. */
private fun PlayerView.addDoubleTapSeek() {
    val detector = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: android.view.MotionEvent) = true
        override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
            if (isControllerFullyVisible) hideController() else showController()
            return true
        }
        override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
            if (e.x > width / 2) player?.seekForward() else player?.seekBack()
            return true
        }
    })
    setOnTouchListener { _, e -> detector.onTouchEvent(e) }
}

@Composable
fun WatchScreen(nav: Nav, item: Item) {
    val activity = nav.activity
    val context = LocalContext.current
    val player = activity.player
    var details by remember { mutableStateOf<Details?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var quality by remember { mutableIntStateOf(Store.quality) }
    var comments by remember { mutableStateOf<Comments?>(null) }
    var showChapters by remember { mutableStateOf(false) }
    var loop by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var showComments by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var qualityDialog by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    var moreSheet by remember { mutableStateOf(false) }
    rememberPlayerTick(player)

    LaunchedEffect(attempt) {
        if (item.local.isNotEmpty()) return@LaunchedEffect
        error = null
        runCatching { Yt.details(item.url) }.onSuccess { details = it }.onFailure { error = it.message ?: "Error" }
    }

    // Start (or change quality) once both the player and the addresses are ready
    LaunchedEffect(player, details, quality) {
        val p = player ?: return@LaunchedEffect
        val current = p.currentMediaItem
        val same = current?.mediaId == item.url
        if (same && current?.mediaMetadata?.extras?.getInt("quality") == quality) return@LaunchedEffect
        val media: MediaItem = if (item.local.isNotEmpty()) {
            if (same) return@LaunchedEffect
            item.toMediaItem(extra = Bundle().apply { putBoolean("video", true) })
        } else {
            val d = details ?: return@LaunchedEffect
            videoMedia(d, quality) ?: run { error = "Este vídeo no se puede reproducir"; return@LaunchedEffect }
        }
        val start = if (same) p.currentPosition else Store.position(item.url)
        // Subtitles stay off until you press the CC button
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage(null).build()
        p.setMediaItem(media, start)
        p.prepare()
        p.play()
    }

    // Autoplay: when this one ends, go on with the first suggestion
    val ended = player?.playbackState == Player.STATE_ENDED && player.currentMediaItem?.mediaId == item.url
    LaunchedEffect(ended) {
        if (ended && !loop && Store.autoplay) details?.related?.firstOrNull { it.kind == Kind.VIDEO }?.let { nav.open(it) }
    }
    LaunchedEffect(player, loop) { player?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }

    DisposableEffect(Unit) {
        activity.watching = true
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity.watching = false
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setFullscreen(activity, false)
        }
    }
    BackHandler(activity.fullscreen) { setFullscreen(activity, false) }

    val shown = details?.item ?: item
    Column(Modifier.fillMaxSize()) {
        val full = activity.fullscreen || activity.inPip
        Box(if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)), Alignment.Center) {
            AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        setShowSubtitleButton(true)
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        addDoubleTapSeek()
                        setFullscreenButtonClickListener { setFullscreen(activity, it) }
                    }
                },
                update = { it.player = player; it.useController = !activity.inPip },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
            if (details == null && item.local.isEmpty() && error == null) CircularProgressIndicator()
        }
        if (full) return@Column
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(18.dp, 16.dp, 18.dp, 8.dp)) {
                    Text(shown.title, style = MaterialTheme.typography.titleLarge,
                        maxLines = if (expanded) 6 else 2, overflow = TextOverflow.Ellipsis)
                    Text(shown.info + if (expanded) "" else "  ...más", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (expanded) Text(details?.description?.ifBlank { "Sin descripción" } ?: "", Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (shown.author.isNotEmpty()) item {
                Row(Modifier.fillMaxWidth().clickable(enabled = shown.authorUrl.isNotEmpty()) {
                    nav.go(Screen.Remote(Item(shown.authorUrl, shown.author, kind = Kind.CHANNEL, thumb = shown.avatar)))
                }.padding(18.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(shown.avatar, shown.author, 44)
                    Text(shown.author, Modifier.padding(start = 12.dp).weight(1f, fill = false), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    val n = details?.subscribers ?: -1
                    Text(if (n >= 0) "  " + count(n) else "", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Filled.ChevronRight, "Ver canal")
                }
            }
            error?.let { item { Message("No se pudo cargar el vídeo.\n$it") { Yt.forget(item.url); attempt++ } } }
            item {
                Store.version.intValue
                androidx.compose.foundation.lazy.LazyRow(Modifier.padding(vertical = 8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        LikeDislike(
                            details?.likes?.takeIf { it > 0 }?.let { count(it) } ?: "Me gusta",
                            Store.isFavorite(item), Store.isDisliked(item),
                            { if (Store.isDisliked(item)) Store.toggleDislike(shown); Store.toggleFavorite(shown) },
                            { Store.toggleDislike(shown) },
                        )
                    }
                    item { RoundAction(Icons.Filled.Share, "Compartir") { share(context, shown) } }
                    if (item.local.isEmpty()) item {
                        RoundAction(if (Downloads.progress[item.url] != null) Icons.Filled.Downloading else Icons.Filled.Download,
                            "Descargar", Downloads.isDownloaded(item.url)) { Downloads.start(context, shown, true) }
                    }
                    item { RoundAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Guardar") { nav.menu = shown } }
                    item { RoundAction(Icons.Filled.MoreHoriz, "Más") { moreSheet = true } }
                }
            }
            val d = details
            if (d != null) {
                if (d.chapters.isNotEmpty()) {
                    item {
                        Panel(if (showChapters) "Capítulos  ✕" else "Capítulos (${d.chapters.size})", null) {
                            showChapters = !showChapters
                        }
                    }
                    if (showChapters) items(d.chapters) { (start, title) ->
                        ListItem({ Text(title) }, Modifier.clickable { player?.seekTo(start * 1000L) },
                            leadingContent = { Text(time(start.toLong()).ifEmpty { "0:00" }, color = Color(0xFF3EA6FF)) })
                    }
                }
                item {
                    LaunchedEffect(Unit) {
                        if (comments == null) comments = runCatching { Yt.comments(item.url) }.getOrDefault(Comments(emptyList()))
                    }
                    val first = comments?.list?.firstOrNull()
                    Panel(if (showComments) "Comentarios  ✕" else "Comentarios",
                        if (showComments) null else first?.let { it.author + "  " + it.text.replace('\n', ' ') } ?: "…",
                    ) { showComments = !showComments }
                }
                if (!showComments) items(d.related) { ItemRow(nav, it, d.related) }
                else {
                    item {
                        if (comments == null) Loading() else if (comments!!.list.isEmpty()) Message("No hay comentarios")
                    }
                    items(comments?.list.orEmpty()) { CommentRow(it) }
                    comments?.more?.let { next ->
                        item {
                            TextButton({
                                scope.launch {
                                    runCatching { next() }.onSuccess { page ->
                                        comments = Comments(comments?.list.orEmpty() + page.list, page.more)
                                    }
                                }
                            }, Modifier.fillMaxWidth()) { Text("Ver más comentarios", color = Color(0xFF3EA6FF)) }
                        }
                    }
                }
            }
        }
    }
    if (moreSheet) ModalBottomSheet({ moreSheet = false }) {
        Option(Icons.Filled.HighQuality, "Calidad", "${quality}p") { moreSheet = false; qualityDialog = true }
        val speed = player?.playbackParameters?.speed ?: 1f
        Option(Icons.Filled.Speed, "Velocidad", "${speed}x") {
            val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)
            player?.setPlaybackSpeed(speeds[(speeds.indexOf(speed) + 1) % speeds.size])
        }
        Option(Icons.Filled.Repeat, "Repetir", if (loop) "Sí" else "No") { loop = !loop }
        Option(Icons.Filled.Bedtime, "Temporizador de apagado", if (Store.sleepAt > 0) "Activado" else "No") {
            moreSheet = false; sleepDialog = true
        }
        Option(Icons.Filled.PictureInPicture, "Ventana flotante", "") { moreSheet = false; activity.enterPip() }
        Option(Icons.Filled.WatchLater, "Ver más tarde", if (Store.isLater(item)) "Guardado" else "") { Store.toggleLater(shown) }
        Spacer(Modifier.height(24.dp))
    }
    if (sleepDialog) SleepDialog { sleepDialog = false }
    if (qualityDialog) AlertDialog({ qualityDialog = false }, confirmButton = {}, title = { Text("Calidad") }, text = {
        LazyColumn {
            items(details?.videos.orEmpty()) { v ->
                ListItem({ Text("${v.height}p") }, Modifier.clickable { quality = v.height; qualityDialog = false })
            }
        }
    })
}

private fun setFullscreen(activity: VeniceActivity, on: Boolean) {
    activity.fullscreen = on
    activity.requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    val bars = WindowCompat.getInsetsController((activity as Activity).window, activity.window.decorView)
    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (on) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
}

@Composable
fun NowPlayingScreen(nav: Nav) {
    val context = LocalContext.current
    val player = nav.activity.player
    val tick = rememberPlayerTick(player)
    val item = player?.currentMediaItem?.toItem()
    var panel by remember { mutableIntStateOf(0) }   // 0 cover, 1 queue, 2 lyrics
    var sleepDialog by remember { mutableStateOf(false) }
    var lyrics by remember(item?.url) { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf<Float?>(null) }

    if (player == null || item == null) {
        Column { Header("Reproduciendo", nav); Message("Nada en reproducción") }
        return
    }
    LaunchedEffect(item.url, panel) {
        if (panel == 2 && lyrics == null) lyrics = runCatching { Yt.lyrics(item.title, item.author) }.getOrNull()
            ?: "No encontré la letra de esta canción."
    }
    var related by remember(item.author) { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(item.url, panel) {
        if (panel == 3 && related == null) related = runCatching {
            Yt.search(item.author.removeSuffix(" - Topic"), "music_songs").items.filter { it.url != item.url }
        }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF171128))) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.Filled.KeyboardArrowDown, "Cerrar", Modifier.size(32.dp)) }
            Spacer(Modifier.weight(1f))
            IconButton({ sleepDialog = true }) {
                Icon(Icons.Filled.Bedtime, "Temporizador",
                    tint = if (Store.sleepAt > 0) Color(0xFF9C6BFF) else Color.White)
            }
            IconButton({ nav.menu = item }) { Icon(Icons.Filled.MoreVert, "Opciones") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), Alignment.Center) {
            when (panel) {
                1 -> {
                    val count = if (tick >= 0) player.mediaItemCount else 0
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(count) { i ->
                            val q = player.getMediaItemAt(i).toItem() ?: return@items
                            val now = i == player.currentMediaItemIndex
                            ListItem(
                                { Text(q.title, maxLines = 1, color = if (now) Color(0xFF9C6BFF) else Color.Unspecified) },
                                Modifier.clickable { player.seekTo(i, 0); player.play() },
                                supportingContent = { Text(q.author, maxLines = 1) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                trailingContent = {
                                    Row {
                                        if (i > 0) IconButton({ player.moveMediaItem(i, i - 1) }) { Icon(Icons.Filled.KeyboardArrowUp, "Subir") }
                                        IconButton({ player.removeMediaItem(i) }) { Icon(Icons.Filled.Close, "Quitar") }
                                    }
                                },
                            )
                        }
                    }
                }
                2 -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        if (lyrics == null) Loading()
                        else Text(lyrics!!, Modifier.fillMaxWidth().padding(8.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
                3 -> LazyColumn(Modifier.fillMaxSize()) {
                    item { if (related == null) Loading() }
                    items(related.orEmpty()) { ItemRow(nav, it, related.orEmpty()) }
                }
                else -> Cover(item.thumb, Modifier.fillMaxWidth().aspectRatio(1f, true).clip(RoundedCornerShape(40.dp)))
            }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Store.version.intValue
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.author, maxLines = 1, style = MaterialTheme.typography.bodyLarge, color = Color(0xFFC9C3E4))
                }
                RoundAction(if (Store.isFavorite(item)) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Me gusta",
                    Store.isFavorite(item)) { Store.toggleFavorite(item) }
                RoundAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Guardar") { nav.menu = item }
            }
            Spacer(Modifier.height(16.dp))
            val duration = player.duration.coerceAtLeast(0)
            val position = dragging ?: player.currentPosition.toFloat()
            WaveSeek(item.url, if (duration > 0) (position / duration).coerceIn(0f, 1f) else 0f, { dragging = it * duration }) {
                dragging?.let { player.seekTo(it.toLong()) }; dragging = null
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(time(position.toLong() / 1000).ifEmpty { "0:00" }, style = MaterialTheme.typography.labelSmall)
                Text(time(duration / 1000), style = MaterialTheme.typography.labelSmall)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IconButton({ player.shuffleModeEnabled = !player.shuffleModeEnabled }) {
                    Icon(Icons.Filled.Shuffle, "Aleatorio",
                        tint = if (player.shuffleModeEnabled) Color(0xFF9C6BFF) else Color.White)
                }
                IconButton({ player.seekToPrevious() }) { Icon(Icons.Filled.SkipPrevious, "Anterior", Modifier.size(40.dp)) }
                FilledIconButton({ if (player.isPlaying) player.pause() else player.play() }, Modifier.size(width = 96.dp, height = 72.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFF4F4F6), contentColor = Ink)) {
                    if (player.playbackState == Player.STATE_BUFFERING) CircularProgressIndicator(color = Color.Black)
                    else Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Reproducir", Modifier.size(40.dp))
                }
                IconButton({ player.seekToNext() }) { Icon(Icons.Filled.SkipNext, "Siguiente", Modifier.size(40.dp)) }
                IconButton({
                    player.repeatMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }) {
                    Icon(if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Repetir",
                        tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) Color(0xFF9C6BFF) else Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(20.dp, 12.dp, 20.dp, 12.dp).height(56.dp).clip(CircleShape).background(Color(0xFF2A2147))
            .padding(6.dp)) {
            listOf("A continuación", "Letra", "Relacionado").forEachIndexed { i, label ->
                val on = panel == i + 1
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (on) Color(0xFFF4F4F6) else Color.Transparent)
                    .clickable { panel = if (on) 0 else i + 1 }, Alignment.Center) {
                    Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge, color = if (on) Ink else Color(0xFFC9C3E4))
                }
            }
        }
    }
    if (sleepDialog) SleepDialog { sleepDialog = false }
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    ListItem(
        { Text(title) }, Modifier.clickable { onChange(!checked) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked, onChange) },
    )

@Composable
fun SettingsScreen(nav: Nav) {
    Store.version.intValue
    var sleepDialog by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val presets = remember {
        // Ask the phone which equalizer presets it has
        runCatching {
            val mp = MediaPlayer()
            val eq = Equalizer(0, mp.audioSessionId)
            val names = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }
            eq.release(); mp.release()
            names
        }.getOrDefault(emptyList())
    }
    LazyColumn {
        if (!nav.music) {
            item {
                Text("Calidad de vídeo preferida", Modifier.padding(16.dp, 8.dp))
                val options = listOf(360, 480, 720, 1080, 2160)
                Chips(options.map { "${it}p" }, options.indexOf(Store.quality)) { Store.quality = options[it] }
            }
            item { Toggle("Reproducción automática", "Al terminar un vídeo, pone el siguiente", Store.autoplay) { Store.autoplay = it } }
            item { Toggle("Saltar patrocinios", "Usa la base pública SponsorBlock", Store.sponsorBlock) { Store.sponsorBlock = it } }
        } else {
            item { Toggle("Radio automática", "Al acabar la cola, sigue con música parecida", Store.autoplay) { Store.autoplay = it } }
        }
        if (presets.isNotEmpty()) item {
            Text("Ecualizador", Modifier.padding(16.dp, 8.dp))
            Chips(listOf("Apagado") + presets, Store.equalizer + 1) { Store.equalizer = it - 1 }
        }
        item {
            ListItem({ Text("Temporizador de apagado") }, Modifier.clickable { sleepDialog = true },
                supportingContent = {
                    val left = (Store.sleepAt - System.currentTimeMillis()) / 60_000 + 1
                    Text(if (Store.sleepAt > 0) "Quedan unos $left min" else "Desactivado")
                })
        }
        item { Toggle("Guardar historial", "Sirve para recomendarte contenido parecido. Solo en este teléfono", Store.history) { Store.history = it } }
        item { ListItem({ Text("Borrar historial y gustos") }, Modifier.clickable { confirmClear = true }) }
    }
    if (sleepDialog) SleepDialog { sleepDialog = false }
    if (confirmClear) AlertDialog({ confirmClear = false },
        confirmButton = { TextButton({ Store.clearHistory(); confirmClear = false }) { Text("Borrar") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancelar") } },
        title = { Text("¿Borrar el historial?") })
}
