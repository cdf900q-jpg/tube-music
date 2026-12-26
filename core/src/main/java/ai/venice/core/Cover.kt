package ai.venice.core

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage

/** Album art served by Google can be asked for in any size. */
fun sharp(url: String): String =
    if ("googleusercontent.com" in url || "ggpht.com" in url)
        url.replace(Regex("=(w\\d+-h\\d+|s\\d+)[^/]*$"), "=w1080-h1080-l90-rj")
    else url

/** The same picture in the largest size YouTube may have of a video. */
fun largest(url: String): String {
    val video = Regex("i\\.ytimg\\.com/vi(?:_webp)?/([\\w-]{11})/").find(url)?.groupValues?.get(1)
    return if (video != null) "https://i.ytimg.com/vi/$video/maxresdefault.jpg" else sharp(url)
}

/** A picture shown large. Not every video has the largest size: then the ordinary one is used. */
@Composable
fun Cover(url: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    var failed by remember(url) { mutableStateOf(false) }
    AsyncImage(if (failed) url else largest(url), null, modifier, contentScale = scale, onError = { failed = true })
}
