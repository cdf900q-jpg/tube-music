@file:OptIn(ExperimentalFoundationApi::class)

package ai.venice.core

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

// The pieces shared by the look of both apps
val Ink = Color(0xFF08080B)
val Card = Color(0xFF16161E)
val Line = Color(0xFF2E2E3A)
val Soft = Color(0xFFA6A6B4)
val Glass = Color(0xF21B1B23)

private val shade = Brush.verticalGradient(0f to Color.Transparent, .35f to Color.Transparent, 1f to Color(0xE6000000))

/** A dark box in the shape of the floating bars. */
fun Modifier.floating(radius: Dp) = clip(RoundedCornerShape(radius)).background(Glass)
    .border(1.dp, Color(0x17FFFFFF), RoundedCornerShape(radius))

@Composable
fun PlayCircle(size: Int, color: Color, label: String, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color).clickable(onClick = onClick), Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, label, Modifier.size((size * .55f).dp), tint = Ink)
    }
}

@Composable
fun RoundAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (active) Color(0xFFF4F4F6) else Color.Transparent)
        .border(1.dp, if (active) Color(0xFFF4F4F6) else Line, CircleShape).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (active) Ink else Color(0xFFF4F4F6))
    }
}

/** The big featured picture at the top of the home screen. */
@Composable
fun HeroCard(item: Item, kicker: String, title: String, subtitle: String, corner: String, height: Int,
             color: Color, onClick: () -> Unit, onLong: () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(height.dp).clip(RoundedCornerShape(30.dp))
        .background(Card).combinedClickable(onClick = onClick, onLongClick = onLong)) {
        Cover(item.thumb, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(shade))
        Tag(kicker, Modifier.align(Alignment.TopStart).padding(16.dp))
        if (corner.isNotEmpty()) Tag(corner, Modifier.align(Alignment.TopEnd).padding(16.dp))
        Row(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).padding(end = 14.dp)) {
                Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall,
                    color = Color.White)
                Text(subtitle, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFFD9D9E2))
            }
            PlayCircle(58, color, "Reproducir", onClick)
        }
    }
}

@Composable
private fun Tag(text: String, modifier: Modifier) {
    Text(text, modifier.floating(14.dp).padding(horizontal = 12.dp, vertical = 6.dp), color = Color.White,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
}

/** A cover with its title written over the picture. */
@Composable
fun Poster(item: Item, width: Int, height: Int, title: String = item.title, onClick: () -> Unit, onLong: () -> Unit = {}) {
    Box(Modifier.width(width.dp).height(height.dp).clip(RoundedCornerShape(22.dp)).background(Card)
        .combinedClickable(onClick = onClick, onLongClick = onLong)) {
        AsyncImage(item.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(shade))
        Text(title, Modifier.align(Alignment.BottomStart).padding(12.dp), color = Color.White, maxLines = 2,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
    }
}

/** Circles of the channels in the feed. */
@Composable
fun ChannelRail(nav: Nav, items: List<Item>) {
    val channels = (Store.list("history") + items).filter { it.authorUrl.isNotEmpty() }.distinctBy { it.authorUrl }.take(12)
    if (channels.isEmpty()) return
    LazyRow(Modifier.padding(top = 4.dp, bottom = 12.dp), contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(channels) { c ->
            Column(Modifier.width(66.dp).clickable {
                nav.go(Screen.Remote(Item(c.authorUrl, c.author, kind = Kind.CHANNEL, thumb = c.avatar)))
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.border(2.dp, accent(false), CircleShape).padding(4.dp)) { Avatar(c.avatar, c.author, 52) }
                Text(c.author, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFFC9C9D3))
            }
        }
    }
}

/** Big square-ish button of the mosaics. */
@Composable
fun Tile(icon: ImageVector, title: String, subtitle: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val ink = if (color == Card) Color(0xFFF4F4F6) else Ink
    Column(modifier.height(120.dp).clip(RoundedCornerShape(26.dp)).background(color).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Icon(icon, null, tint = ink)
        Column {
            Text(title, color = ink, maxLines = 1, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = ink, maxLines = 1, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TileRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)

/** Position in the song drawn as sound bars. Touch or drag to move. The heights are decoration, not the real audio. */
@Composable
fun WaveSeek(seed: String, fraction: Float, onDrag: (Float) -> Unit, onDone: () -> Unit) {
    val heights = remember(seed) { val r = java.util.Random(seed.hashCode().toLong()); List(44) { 10 + r.nextInt(29) } }
    Row(Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = "Posición en la canción" }
        .pointerInput(seed) { detectTapGestures { onDrag((it.x / size.width).coerceIn(0f, 1f)); onDone() } }
        .pointerInput(seed) {
            detectHorizontalDragGestures(onDragEnd = onDone, onDragCancel = onDone) { change, _ ->
                onDrag((change.position.x / size.width).coerceIn(0f, 1f))
            }
        },
        Arrangement.SpaceBetween, Alignment.CenterVertically) {
        heights.forEachIndexed { i, h ->
            Box(Modifier.width(4.dp).height(h.dp).clip(CircleShape)
                .background(if (i < fraction * heights.size) accent(true) else Color(0xFF4A4366)))
        }
    }
}
