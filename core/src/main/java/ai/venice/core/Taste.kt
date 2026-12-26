package ai.venice.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/** Learns which artists and channels you like. Everything stays on the phone. */
object Taste {
    private fun scores(): JSONObject = JSONObject(Store.prefs.getString("taste", "{}")!!)

    private fun name(item: Item) = item.author.removeSuffix(" - Topic").trim()

    /** Playing counts 1, saving for later 2, liking 3. Old tastes slowly fade. */
    @Synchronized
    fun learn(item: Item, points: Double) {
        if (!Store.history || item.kind != Kind.VIDEO || name(item).isEmpty()) return
        val old = scores()
        val kept = old.keys().asSequence().map { it to old.getDouble(it) * 0.98 }
            .filter { it.second > 0.2 }.sortedByDescending { it.second }.take(60)
        val new = JSONObject()
        kept.forEach { new.put(it.first, it.second) }
        new.put(name(item), (new.optDouble(name(item), 0.0) + points).coerceAtLeast(0.0))
        Store.prefs.edit().putString("taste", new.toString()).apply()
    }

    fun favorites(n: Int): List<String> {
        val s = scores()
        return s.keys().asSequence().toList().sortedByDescending { s.getDouble(it) }.take(n)
    }

    fun clear() = Store.prefs.edit().remove("taste").apply()

    private fun <T> mix(lists: List<List<T>>): List<T> =
        (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }

    /** Content similar to what you play: more from your favourites and what YouTube relates to the latest ones. */
    suspend fun recommend(music: Boolean): List<Item> = coroutineScope {
        val filter = if (music) "music_songs" else "videos"
        val history = Store.list("history")
        val byAuthor = favorites(4).map { a -> async {
            // Only what is really theirs: a search by name also returns unrelated things
            runCatching {
                Yt.search(a, filter).items.filter { it.author.contains(a, true) || it.title.contains(a, true) }.take(12)
            }.getOrDefault(emptyList())
        } }
        val related = history.filter { it.local.isEmpty() }.take(2).map { i ->
            async { runCatching { Yt.details(i.url).related.take(10) }.getOrDefault(emptyList()) }
        }
        val seen = (history.take(30) + Store.list("disliked")).map { it.url }.toSet()
        mix((related + byAuthor).awaitAll()).filter { it.kind == Kind.VIDEO && it.url !in seen }.distinctBy { it.url }
    }
}
