package ua.svitlo.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ua.svitlo.core.DaySchedule
import ua.svitlo.core.Interval
import java.time.Instant
import java.time.LocalDate

class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("svitlo", Context.MODE_PRIVATE)

    var queue: String
        get() = p.getString("queue", DEFAULT_QUEUE)!!
        set(v) = p.edit().putString("queue", v).apply()

    /** One public Telegram channel per line: "news_chrkssy", "@name" or "https://t.me/name". */
    var channelsRaw: String
        get() = p.getString("channels", null)?.takeIf { it.trim() != OLD_DEFAULT_CHANNELS } ?: DEFAULT_CHANNELS
        set(v) = p.edit().putString("channels", v).apply()

    /** One URL template per line, see WebTemplateSource. */
    var templatesRaw: String
        get() = p.getString("templates", null)?.takeIf { it.trim() != OLD_DEFAULT_TEMPLATES } ?: DEFAULT_TEMPLATES
        set(v) = p.edit().putString("templates", v).apply()

    var lastCheck: Instant?
        get() = p.getLong("lastCheck", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(v) = p.edit().putLong("lastCheck", v?.toEpochMilli() ?: 0).apply()

    var lastSuccess: Instant?
        get() = p.getLong("lastSuccess", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(v) = p.edit().putLong("lastSuccess", v?.toEpochMilli() ?: 0).apply()

    var lastErrors: String
        get() = p.getString("lastErrors", "")!!
        set(v) = p.edit().putString("lastErrors", v).apply()

    var notified: Set<String>
        get() = p.getStringSet("notified", emptySet())!!
        set(v) = p.edit().putStringSet("notified", v).apply()

    var alarmCodes: Set<String>
        get() = p.getStringSet("alarmCodes", emptySet())!!
        set(v) = p.edit().putStringSet("alarmCodes", v).apply()

    fun channels(): List<String> = channelsRaw.lines()
        .map {
            it.trim()
                .removePrefix("https://").removePrefix("http://")
                .removePrefix("t.me/").removePrefix("s/").removePrefix("@")
                .substringBefore('/').substringBefore('?')
        }
        .filter { it.isNotEmpty() && it != "c" && it != "+" && !it.startsWith("+") }

    /** Lines that look like private links (t.me/c/... or invite links) — cannot be read without login. */
    fun privateChannelLines(): List<String> = channelsRaw.lines().map { it.trim() }
        .filter { it.contains("t.me/c/") || it.contains("t.me/+") || it.contains("joinchat") }

    fun templates(): List<String> = templatesRaw.lines().map { it.trim() }
        .filter { it.startsWith("http") || it.startsWith("list ") }

    fun loadDays(): Map<LocalDate, DaySchedule> {
        val raw = p.getString("days", null) ?: return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).associate { i ->
                val o = arr.getJSONObject(i)
                val outs = o.getJSONArray("outages")
                val list = (0 until outs.length()).map { j ->
                    val a = outs.getJSONArray(j)
                    Interval(a.getInt(0), a.getInt(1))
                }
                val d = LocalDate.parse(o.getString("date"))
                d to DaySchedule(
                    d, list, o.getBoolean("has"), o.getBoolean("em"),
                    o.getString("src"), Instant.ofEpochMilli(o.getLong("pub")),
                )
            }
        }.getOrDefault(emptyMap())
    }

    fun saveDays(days: Map<LocalDate, DaySchedule>) {
        val arr = JSONArray()
        days.values.sortedBy { it.date }.forEach { d ->
            val outs = JSONArray()
            d.outages.forEach { outs.put(JSONArray().put(it.start).put(it.end)) }
            arr.put(
                JSONObject()
                    .put("date", d.date.toString())
                    .put("outages", outs)
                    .put("has", d.hasSchedule)
                    .put("em", d.emergency)
                    .put("src", d.sourceId)
                    .put("pub", d.publishedAt.toEpochMilli()),
            )
        }
        p.edit().putString("days", arr.toString()).apply()
    }

    fun clearDays() {
        p.edit().remove("days").remove("notified").apply()
    }

    companion object {
        const val DEFAULT_QUEUE = "4.1"
        const val OLD_DEFAULT_CHANNELS = "news_chrkssy"
        const val DEFAULT_CHANNELS = "pat_cherkasyoblenergo\nnews_chrkssy"
        const val OLD_DEFAULT_TEMPLATES =
            "https://uapress.info/{yyyy}/{mm}/{dd}/grafik-vidklyuchennya-svitla-cherkasy-{d}-{month}-{yyyy}/"
        const val DEFAULT_TEMPLATES =
            "https://www.cherkasyoblenergo.com/media/hrafik-pohodynnykh-vidklyuchen-hpv-na-{d}-{monthH}\n" +
                "list https://www.cherkasyoblenergo.com/media hpv\n" +
                OLD_DEFAULT_TEMPLATES
    }
}
