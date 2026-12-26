package ai.venice.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject

/** Everything the app remembers. Lives on the phone only. */
object Store {
    lateinit var prefs: SharedPreferences
        private set

    /** Bumped on every change so that screens redraw. */
    val version = mutableIntStateOf(0)

    fun init(c: Context) {
        if (!::prefs.isInitialized) prefs = c.applicationContext.getSharedPreferences("venice", 0)
    }

    private fun changed() { version.intValue++ }

    @Synchronized
    fun list(key: String): List<Item> {
        val a = JSONArray(prefs.getString("list:$key", "[]"))
        return (0 until a.length()).map { Item.from(a.getJSONObject(it)) }
    }

    @Synchronized
    fun save(key: String, items: List<Item>) {
        prefs.edit().putString("list:$key", JSONArray(items.map { it.json() }).toString()).apply()
        changed()
    }

    fun isFavorite(i: Item) = list("fav").any { it.url == i.url }

    fun toggleFavorite(i: Item) {
        val l = list("fav")
        val had = l.any { it.url == i.url }
        Taste.learn(i, if (had) -3.0 else 3.0)
        save("fav", if (had) l.filter { it.url != i.url } else listOf(i) + l)
    }

    fun isLater(i: Item) = list("later").any { it.url == i.url }

    fun toggleLater(i: Item) {
        val l = list("later")
        if (l.none { it.url == i.url }) Taste.learn(i, 2.0)
        save("later", if (l.any { it.url == i.url }) l.filter { it.url != i.url } else l + i)
    }

    fun isDisliked(i: Item) = list("disliked").any { it.url == i.url }

    /** "I don't like it": fewer things like this one from now on. */
    fun toggleDislike(i: Item) {
        val had = isDisliked(i)
        if (!had && isFavorite(i)) toggleFavorite(i)
        Taste.learn(i, if (had) 2.0 else -2.0)
        save("disliked", if (had) list("disliked").filter { it.url != i.url } else (listOf(i) + list("disliked")).take(200))
    }

    fun addHistory(i: Item) {
        if (!history) return
        Taste.learn(i, 1.0)
        save("history", (listOf(i) + list("history").filter { it.url != i.url }).take(200))
    }

    fun searches(): List<String> {
        val a = JSONArray(prefs.getString("searches", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    fun addSearch(q: String) {
        if (!history) return
        val l = (listOf(q) + searches().filter { it != q }).take(12)
        prefs.edit().putString("searches", JSONArray(l).toString()).apply()
        changed()
    }

    fun clearHistory() {
        prefs.edit().remove("list:history").remove("searches").remove("positions").remove("taste").apply()
        changed()
    }

    fun playlists(): List<String> {
        val a = JSONArray(prefs.getString("playlists", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    private fun savePlaylists(l: List<String>) {
        prefs.edit().putString("playlists", JSONArray(l).toString()).apply()
        changed()
    }

    fun createPlaylist(name: String) {
        if (name !in playlists()) savePlaylists(playlists() + name)
    }

    fun addToPlaylist(name: String, i: Item) {
        if (name !in playlists()) savePlaylists(playlists() + name)
        save("pl:$name", list("pl:$name").filter { it.url != i.url } + i)
    }

    fun deletePlaylist(name: String) {
        savePlaylists(playlists() - name)
        prefs.edit().remove("list:pl:$name").apply()
        changed()
    }

    fun position(url: String): Long = JSONObject(prefs.getString("positions", "{}")!!).optLong(url)

    @Synchronized
    fun setPosition(url: String, ms: Long) {
        var o = JSONObject(prefs.getString("positions", "{}")!!)
        if (o.length() > 300) o = JSONObject()
        if (ms > 0) o.put(url, ms) else o.remove(url)
        prefs.edit().putString("positions", o.toString()).apply()
    }

    var quality: Int
        get() = prefs.getInt("quality", 720)
        set(v) { prefs.edit().putInt("quality", v).apply(); changed() }
    var history: Boolean
        get() = prefs.getBoolean("history", true)
        set(v) { prefs.edit().putBoolean("history", v).apply(); changed() }
    var sponsorBlock: Boolean
        get() = prefs.getBoolean("sponsor", true)
        set(v) { prefs.edit().putBoolean("sponsor", v).apply(); changed() }
    var autoplay: Boolean
        get() = prefs.getBoolean("autoplay", true)
        set(v) { prefs.edit().putBoolean("autoplay", v).apply(); changed() }
    /** Equalizer preset, -1 = off. */
    var equalizer: Int
        get() = prefs.getInt("eq", -1)
        set(v) { prefs.edit().putInt("eq", v).apply(); changed() }
    /** Wall-clock millis at which playback pauses, 0 = no timer. */
    var sleepAt: Long
        get() = prefs.getLong("sleepAt", 0)
        set(v) { prefs.edit().putLong("sleepAt", v).apply(); changed() }
}
