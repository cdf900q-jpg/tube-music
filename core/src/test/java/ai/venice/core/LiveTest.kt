package ai.venice.core

import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Talks to the real services: run it to see whether YouTube changed something. */
class LiveTest {
    private fun step(name: String, block: suspend () -> String) = runBlocking {
        try { println("OK   $name: ${block()}") } catch (e: Throwable) { println("FAIL $name: $e") }
    }

    @Test fun everything() {
        var first: Item? = null
        var channel = ""
        step("search videos") { val r = Yt.search("big buck bunny", "videos"); first = r.items.first()
            channel = first!!.authorUrl; "${r.items.size} ${first!!.title} more=${r.more != null}" }
        step("next page") { val r = Yt.search("big buck bunny", "videos"); "${r.more!!().items.size}" }
        for (f in listOf("channels", "playlists", "music_songs", "music_albums", "music_artists", "music_playlists"))
            step("search $f") { val r = Yt.search("queen", f); "${r.items.size} ${r.items.first().url}" }
        for (k in listOf("trending_gaming", "live"))
            step("kiosk $k") { "${Yt.trending(k).items.size}" }
        step("suggestions") { "${Yt.suggestions("queen").size}" }
        step("details") {
            val d = Yt.details("https://www.youtube.com/watch?v=aqz-KE-bpKQ")
            "videos=${d.videos.map { it.height }} audio=${d.audioUrl.isNotEmpty()} m4a=${d.m4aUrl.isNotEmpty()} " +
                "muxed=${d.muxed?.height} hls=${d.hls.isNotEmpty()} subs=${d.subs.size} related=${d.related.size}"
        }
        step("stream bytes") {
            val d = Yt.details("https://www.youtube.com/watch?v=aqz-KE-bpKQ")
            listOf(d.videos.first().url, d.audioUrl).joinToString {
                val req = okhttp3.Request.Builder().url(it).header("User-Agent", BROWSER_UA).header("Range", "bytes=0-1000000").build()
                http.newCall(req).execute().use { r ->
                    "${r.code}/${r.body!!.bytes().size} clen=${it.contains("clen=")} c=${Regex("[?&]c=(\\w+)").find(it)?.groupValues?.get(1)}"
                }
            }
        }
        step("comments") { val c = Yt.comments("https://www.youtube.com/watch?v=aqz-KE-bpKQ"); val r = c.list.firstOrNull { it.replies != null }
            "${c.list.size} more=${c.more?.invoke()?.list?.size} replies=${r?.replies?.invoke()?.list?.size} of ${r?.replyCount}" }
        step("shorts") { val r = Yt.search("#shorts", "videos"); "${r.items.count { it.duration in 1..180 }} of ${r.items.size}" }
        step("playlist") { val p = Yt.search("queen", "playlists").items.first(); "${Yt.playlist(p.url).items.size}" }
        step("album") { val p = Yt.search("queen greatest hits", "music_albums").items.first(); "${Yt.playlist(p.url).items.size}" }
        step("channel") { val tabs = Yt.channel(channel); "${tabs.map { it.first }} ${tabs.firstOrNull()?.second?.invoke()?.items?.size}" }
        step("lyrics") { "${Yt.lyrics("Bohemian Rhapsody", "Queen")?.take(30)?.length}" }
        step("sponsorblock") { "${Yt.sponsors("dQw4w9WgXcQ").size}" }
    }
}
