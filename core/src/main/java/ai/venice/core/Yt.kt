package ai.venice.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.DateWrapper
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

private class Net : Downloader() {
    override fun execute(request: Request): Response {
        val body = request.dataToSend()?.toRequestBody()
        val b = okhttp3.Request.Builder().url(request.url())
            .method(request.httpMethod(), body ?: if (request.httpMethod() == "POST") ByteArray(0).toRequestBody() else null)
            .header("User-Agent", BROWSER_UA)
        request.headers().forEach { (name, values) ->
            b.removeHeader(name)
            values.forEach { b.addHeader(name, it) }
        }
        http.newCall(b.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("YouTube pide verificación", request.url())
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

data class Video(val height: Int, val url: String, val mp4: Boolean)
data class Sub(val url: String, val language: String, val label: String)
data class Details(
    val item: Item,
    val description: String,
    val videos: List<Video>,
    val audioUrl: String,
    val m4aUrl: String,
    /** Video with sound in one file (low quality), used as a fallback. */
    val muxed: Video?,
    val hls: String,
    val subs: List<Sub>,
    val related: List<Item>,
    val likes: Long = -1,
    val subscribers: Long = -1,
    /** Chapters as start second -> title. */
    val chapters: List<Pair<Int, String>> = emptyList(),
)
data class Comment(
    val author: String, val text: String, val info: String, val avatar: String,
    val replyCount: Int = 0, val replies: (suspend () -> Comments)? = null,
)
data class Comments(val list: List<Comment>, val more: (suspend () -> Comments)? = null)

object Yt {
    private val yt get() = ServiceList.YouTube

    fun init() {
        if (NewPipe.getDownloader() != null) return
        val l = Locale.getDefault()
        NewPipe.init(Net(), Localization(l.language.ifEmpty { "es" }), ContentCountry(l.country.ifEmpty { "US" }))
    }

    fun videoId(url: String) = Regex("(?:v=|youtu\\.be/|shorts/)([\\w-]{11})").find(url)?.groupValues?.get(1) ?: ""

    private fun best(images: List<Image>) =
        images.filter { it.height <= 480 }.maxByOrNull { it.height }?.url ?: images.firstOrNull()?.url ?: ""

    private fun item(i: InfoItem): Item? = when (i) {
        is StreamInfoItem -> Item(
            i.url, i.name, i.uploaderName ?: "", i.uploaderUrl ?: "", best(i.thumbnails), i.duration,
            listOfNotNull(count(i.viewCount).takeIf { it.isNotEmpty() }?.let { n -> if (n.endsWith("M")) "$n de visualizaciones" else "$n visualizaciones" }, ago(i.uploadDate) ?: i.textualUploadDate)
                .joinToString(" · "),
            avatar = best(i.uploaderAvatars),
        )
        is ChannelInfoItem -> Item(
            i.url, i.name, thumb = best(i.thumbnails), kind = Kind.CHANNEL,
            info = count(i.subscriberCount).let { if (it.isEmpty()) "" else "$it seguidores" },
        )
        is PlaylistInfoItem -> Item(
            i.url, i.name, i.uploaderName ?: "", thumb = best(i.thumbnails), kind = Kind.PLAYLIST,
            info = if (i.streamCount > 0) "${i.streamCount} elementos" else "",
        )
        else -> null
    }

    /** YouTube sends dates in English, so they are written again here. */
    private fun ago(date: DateWrapper?): String? {
        val then = date?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: return null
        val minutes = (System.currentTimeMillis() - then) / 60_000
        fun say(n: Long, one: String, many: String) = "hace $n ${if (n == 1L) one else many}"
        return when {
            minutes < 0 -> null
            minutes < 60 -> say(maxOf(minutes, 1), "minuto", "minutos")
            minutes < 1440 -> say(minutes / 60, "hora", "horas")
            minutes < 43_200 -> say(minutes / 1440, "día", "días")
            minutes < 525_600 -> say(minutes / 43_200, "mes", "meses")
            else -> say(minutes / 525_600, "año", "años")
        }
    }

    private fun items(l: List<InfoItem>) = l.mapNotNull { item(it) }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { init(); block() }

    /** filter: videos, channels, playlists, music_songs, music_albums, music_artists, music_playlists */
    suspend fun search(q: String, filter: String): Results {
        if (!filter.startsWith("music_")) return plainSearch(q, filter)
        return try {
            plainSearch(q, filter)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // YouTube Music sometimes refuses to answer: the same search on YouTube still gives something to play
            plainSearch(q, when (filter) { "music_songs" -> "videos"; "music_artists" -> "channels"; else -> "playlists" })
        }
    }

    private suspend fun plainSearch(q: String, filter: String): Results = io {
        val handler = yt.searchQHFactory.fromQuery(q, listOf(filter), "")
        val info = SearchInfo.getInfo(yt, handler)
        fun page(list: List<InfoItem>, next: Page?): Results = Results(items(list), next?.let { p ->
            suspend { io { val m = SearchInfo.getMoreItems(yt, handler, p); page(m.items, m.nextPage) } }
        })
        page(info.relatedItems, info.nextPage)
    }

    suspend fun suggestions(q: String): List<String> = io { yt.suggestionExtractor.suggestionList(q) }

    /** id: trending_music, trending_gaming, trending_movies_and_shows, trending_podcasts_episodes, live */
    suspend fun trending(id: String): Results = io {
        val ex = yt.kioskList.getExtractorById(id, null)
        ex.fetchPage()
        val first = ex.initialPage
        fun page(list: List<InfoItem>, next: Page?): Results = Results(items(list), next?.takeIf { Page.isValid(it) }?.let { p ->
            suspend { io { val m = ex.getPage(p); page(m.items, m.nextPage) } }
        })
        page(first.items, first.nextPage)
    }

    suspend fun playlist(url: String): Results = io {
        val info = PlaylistInfo.getInfo(yt, url)
        fun page(list: List<InfoItem>, next: Page?): Results = Results(items(list), next?.takeIf { Page.isValid(it) }?.let { p ->
            suspend { io { val m = PlaylistInfo.getMoreItems(yt, url, p); page(m.items, m.nextPage) } }
        })
        page(info.relatedItems, info.nextPage)
    }

    /** Tabs of a channel as label -> loader. */
    suspend fun channel(url: String): List<Pair<String, suspend () -> Results>> = io {
        val info = ChannelInfo.getInfo(yt, url)
        val names = mapOf("videos" to "Vídeos", "shorts" to "Shorts", "livestreams" to "En directo",
            "albums" to "Álbumes", "playlists" to "Listas")
        info.tabs.mapNotNull { tab ->
            val label = names[tab.contentFilters.firstOrNull()] ?: return@mapNotNull null
            label to suspend {
                io {
                    val t = ChannelTabInfo.getInfo(yt, tab)
                    fun page(list: List<InfoItem>, next: Page?): Results =
                        Results(items(list), next?.takeIf { Page.isValid(it) }?.let { p ->
                            suspend { io { val m = ChannelTabInfo.getMoreItems(yt, tab, p); page(m.items, m.nextPage) } }
                        })
                    page(t.relatedItems, t.nextPage)
                }
            }
        }
    }

    internal val cache = ConcurrentHashMap<String, Pair<Long, Details>>()

    suspend fun details(url: String): Details = io { detailsBlocking(url) }

    /** Stream addresses expire, so they are only kept for an hour. */
    fun detailsBlocking(url: String): Details {
        init()
        cache[url]?.let { if (System.currentTimeMillis() - it.first < 3_600_000) return it.second }
        val s = StreamInfo.getInfo(yt, url)
        fun progressive(x: org.schabi.newpipe.extractor.stream.Stream) =
            x.isUrl && x.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
        fun height(v: VideoStream) = v.resolution.substringBefore('p').toIntOrNull() ?: 0
        val videos = s.videoOnlyStreams.filter { progressive(it) }
            .map { Video(height(it), it.content, it.format == MediaFormat.MPEG_4) }
            // H.264 first: every device can decode it and it can be saved as MP4
            .sortedByDescending { it.mp4 }.distinctBy { it.height }.sortedByDescending { it.height }
        val audios: List<AudioStream> = s.audioStreams.filter { progressive(it) }
            .sortedWith(compareByDescending<AudioStream> { it.audioTrackType?.name == "ORIGINAL" || it.audioTrackType == null }
                .thenByDescending { it.averageBitrate })
        val muxed = s.videoStreams.filter { progressive(it) }.maxByOrNull { height(it) }
            ?.let { Video(height(it), it.content, it.format == MediaFormat.MPEG_4) }
        val d = Details(
            item = Item(
                url, s.name, s.uploaderName ?: "", s.uploaderUrl ?: "", best(s.thumbnails), s.duration,
                listOfNotNull(count(s.viewCount).takeIf { it.isNotEmpty() }?.let { n -> if (n.endsWith("M")) "$n de visualizaciones" else "$n visualizaciones" }, ago(s.uploadDate) ?: s.textualUploadDate)
                    .joinToString(" · "),
                avatar = best(s.uploaderAvatars),
            ),
            description = s.description?.content?.replace(Regex("<br ?/?>"), "\n")?.replace(Regex("<[^>]+>"), "") ?: "",
            videos = videos,
            audioUrl = audios.firstOrNull()?.content ?: muxed?.url ?: "",
            m4aUrl = audios.firstOrNull { it.format == MediaFormat.M4A }?.content ?: "",
            muxed = muxed,
            hls = s.hlsUrl ?: "",
            subs = s.subtitles.filter { it.format == MediaFormat.VTT && it.isUrl }.map {
                Sub(it.content, it.languageTag ?: "", it.displayLanguageName + if (it.isAutoGenerated) " (auto)" else "")
            },
            related = items(s.relatedItems),
            likes = s.likeCount,
            subscribers = s.uploaderSubscriberCount,
            chapters = s.streamSegments.map { it.startTimeSeconds to it.title },
        )
        cache[url] = System.currentTimeMillis() to d
        return d
    }

    fun forget(url: String) { cache.remove(url) }

    private fun comment(url: String, c: CommentsInfoItem) = Comment(
        c.uploaderName ?: "", c.commentText?.content?.replace(Regex("<br ?/?>"), "\n")?.replace(Regex("<[^>]+>"), "") ?: "",
        listOfNotNull(ago(c.uploadDate) ?: c.textualUploadDate, c.likeCount.takeIf { it > 0 }?.let { "$it me gusta" })
            .joinToString(" · "),
        best(c.uploaderAvatars),
        c.replyCount.coerceAtLeast(0),
        c.replies?.let { page -> suspend { moreComments(url, page) } },
    )

    private fun commentPage(url: String, list: List<CommentsInfoItem>, next: Page?): Comments = Comments(
        list.map { comment(url, it) },
        next?.takeIf { Page.isValid(it) }?.let { p -> suspend { moreComments(url, p) } },
    )

    private suspend fun moreComments(url: String, page: Page): Comments = io {
        val m = CommentsInfo.getMoreItems(yt, url, page)
        commentPage(url, m.items, m.nextPage)
    }

    suspend fun comments(url: String): Comments = io {
        val info = CommentsInfo.getInfo(yt, url) ?: return@io Comments(emptyList())
        commentPage(url, info.relatedItems, info.nextPage)
    }

    private fun get(url: String): String? =
        http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "Venice/2.0").build()).execute()
            .use { if (it.isSuccessful) it.body?.string() else null }

    /** Lyrics from lrclib.net, a free public database. */
    suspend fun lyrics(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val t = title.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").substringAfter(" - ").trim()
        val a = artist.removeSuffix(" - Topic").trim()
        val body = get("https://lrclib.net/api/search?track_name=${enc(t)}&artist_name=${enc(a)}") ?: return@withContext null
        val list = JSONArray(body)
        (0 until list.length()).map { list.getJSONObject(it) }
            .firstOrNull { !it.isNull("plainLyrics") }?.getString("plainLyrics")
    }

    /** Sponsored parts (seconds) from SponsorBlock. Only a hash prefix of the video id is sent. */
    fun sponsors(videoId: String): List<Pair<Double, Double>> {
        val hash = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(4)
        val body = get("https://sponsor.ajay.app/api/skipSegments/$hash?category=sponsor") ?: return emptyList()
        val list = JSONArray(body)
        val entry: JSONObject = (0 until list.length()).map { list.getJSONObject(it) }
            .firstOrNull { it.getString("videoID") == videoId } ?: return emptyList()
        val seg = entry.getJSONArray("segments")
        return (0 until seg.length()).map {
            val s = seg.getJSONObject(it).getJSONArray("segment")
            s.getDouble(0) to s.getDouble(1)
        }
    }
}
