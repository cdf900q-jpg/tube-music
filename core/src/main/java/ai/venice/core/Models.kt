package ai.venice.core

import org.json.JSONObject

enum class Kind { VIDEO, CHANNEL, PLAYLIST }

data class Item(
    val url: String,
    val title: String,
    val author: String = "",
    val authorUrl: String = "",
    val thumb: String = "",
    val duration: Long = 0,
    val info: String = "",
    val kind: Kind = Kind.VIDEO,
    /** content:// uri of a downloaded copy, empty when streaming. */
    val local: String = "",
    /** Picture of the channel or artist. */
    val avatar: String = "",
) {
    fun json(): JSONObject = JSONObject().put("u", url).put("t", title).put("a", author)
        .put("au", authorUrl).put("i", thumb).put("d", duration).put("n", info)
        .put("k", kind.name).put("l", local).put("v", avatar)

    companion object {
        fun from(o: JSONObject) = Item(
            o.getString("u"), o.optString("t"), o.optString("a"), o.optString("au"),
            o.optString("i"), o.optLong("d"), o.optString("n"),
            Kind.valueOf(o.optString("k", "VIDEO")), o.optString("l"), o.optString("v"),
        )
    }
}

data class Results(val items: List<Item>, val more: (suspend () -> Results)? = null)

fun time(s: Long): String = if (s <= 0) "" else if (s >= 3600)
    "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

fun count(n: Long): String = when {
    n < 0 -> ""
    n >= 1_000_000 -> "%.1f M".format(n / 1e6)
    n >= 1_000 -> "%.1f mil".format(n / 1e3)
    else -> "$n"
}
