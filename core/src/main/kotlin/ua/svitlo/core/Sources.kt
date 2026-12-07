package ua.svitlo.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

private const val UA = "Mozilla/5.0 (Linux; Android 14) SvitloWidget/1.1"
private const val TIMEOUT_MS = 20_000

class HttpStatus(val code: Int, url: String) : IOException("HTTP $code: $url")

/** Plain HttpURLConnection (works the same on the JVM and Android); Jsoup is used only to parse. */
private fun get(url: String): Document {
    var u = URL(url)
    repeat(5) {
        val c = u.openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "uk,en;q=0.5")
        try {
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw HttpStatus(code, u.toString())
                u = URL(u, loc)
                return@repeat
            }
            if (code !in 200..299) throw HttpStatus(code, u.toString())
            val body = c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            return Jsoup.parse(body, u.toString())
        } finally {
            c.disconnect()
        }
    }
    throw IOException("too many redirects: $url")
}

/** null on 404, the page otherwise. */
private fun getOrNull(url: String): Document? = try {
    get(url)
} catch (e: HttpStatus) {
    if (e.code == 404) null else throw e
}

/**
 * Public Telegram channel through its web preview, t.me/s/<name>. Private (t.me/c/...) channels are not readable.
 * The preview shows only the last ~20 posts, so on busy news channels the schedule post scrolls away quickly;
 * the channel's search (?q=) is queried as well to reach it.
 */
class TelegramSource(val channel: String) {
    fun parse(doc: Document): List<SourcePost> =
        doc.select("div.tgme_widget_message[data-post]").mapNotNull { m ->
            val text = m.selectFirst("div.tgme_widget_message_text")?.let { el ->
                el.select("br").forEach { it.after("\n") }
                el.wholeText()
            } ?: return@mapNotNull null
            val time = m.selectFirst("a.tgme_widget_message_date time[datetime]")?.attr("datetime")
                ?: m.selectFirst("time[datetime]")?.attr("datetime")
                ?: return@mapNotNull null
            SourcePost("t.me/" + m.attr("data-post"), text, OffsetDateTime.parse(time).toInstant())
        }

    fun fetch(): List<SourcePost> {
        val base = "https://t.me/s/$channel"
        val posts = parse(get(base)).toMutableList()
        for (q in SEARCH) {
            runCatching { posts += parse(get("$base?q=" + URLEncoder.encode(q, "UTF-8"))) }
        }
        return posts.distinctBy { it.id }
    }

    companion object {
        val SEARCH = listOf("графік", "відключень", "4.1")
    }
}

/**
 * A site with one page per date. Placeholders: {yyyy} {mm} {dd} {d}, and the Ukrainian genitive month
 * transliterated two ways: {month} ("grudnya", uapress.info) and {monthH} ("hrudnya", cherkasyoblenergo.com).
 */
class WebTemplateSource(val template: String) {
    fun urlFor(date: LocalDate): String = template
        .replace("{yyyy}", date.year.toString())
        .replace("{mm}", "%02d".format(date.monthValue))
        .replace("{dd}", "%02d".format(date.dayOfMonth))
        .replace("{d}", date.dayOfMonth.toString())
        .replace("{monthH}", MONTH_H[date.monthValue - 1])
        .replace("{month}", MONTH_G[date.monthValue - 1])

    fun fetch(dates: Collection<LocalDate>): List<SourcePost> = dates.mapNotNull { date ->
        val url = urlFor(date)
        getOrNull(url)?.let { WebPage.toPost(url, it, fallback = date.atStartOfDay(KYIV).toInstant()) }
    }

    companion object {
        val MONTH_G = listOf(
            "sichnya", "lyutogo", "bereznya", "kvitnya", "travnya", "chervnya",
            "lypnya", "serpnya", "veresnya", "zhovtnya", "lystopada", "grudnya",
        )
        val MONTH_H = listOf(
            "sichnya", "lyutoho", "bereznya", "kvitnya", "travnya", "chervnya",
            "lypnya", "serpnya", "veresnya", "zhovtnya", "lystopada", "hrudnya",
        )
    }
}

/**
 * A listing page (e.g. the utility's news feed): follows the first [max] links whose address
 * contains [hrefFilter] (regex). Catches extra posts such as "оновлений ГПВ" that a date template misses.
 * Pages without a publication time get the oldest possible time, so any dated post overrides them.
 */
class ListingSource(val url: String, val hrefFilter: Regex, val max: Int = 5) {
    fun fetch(): List<SourcePost> {
        val doc = getOrNull(url) ?: return emptyList()
        val links = doc.select("a[href]").map { it.absUrl("href") }
            .filter { it.isNotEmpty() && hrefFilter.containsMatchIn(it) }
            .distinct().take(max)
        return links.mapNotNull { l -> runCatching { getOrNull(l) }.getOrNull()?.let { WebPage.toPost(l, it, Instant.EPOCH) } }
    }
}

object WebPage {
    private val SHOWN = Regex("""(?<!\d)(\d{2})\.(\d{2})\.(\d{4})\s+(\d{1,2})\:(\d{2})(?!\d)""")

    /** First "05.12.2026 09:28" on the page (the utility prints its publication time like that), Kyiv time. */
    fun shownTime(text: String): Instant? = SHOWN.find(text)?.let { m ->
        val (d, mo, y, h, mi) = m.destructured
        runCatching {
            java.time.LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt()).atZone(KYIV).toInstant()
        }.getOrNull()
    }

    fun toPost(url: String, doc: Document, fallback: Instant): SourcePost {
        val body = doc.selectFirst("article .entry-content, .entry-content, article, main") ?: doc.body()
        val time = doc.selectFirst("meta[property=article:modified_time]")?.attr("content")
            ?: doc.selectFirst("meta[property=article:published_time]")?.attr("content")
        val published = time?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
            ?: shownTime(body.text())
            ?: fallback
        // Title first: the date is taken from the first date mention in the text.
        return SourcePost(url, doc.title() + "\n" + body.wholeText(), published)
    }
}

data class FetchResult(val posts: List<SourcePost>, val errors: List<String>, val at: Instant)

object Fetcher {
    /**
     * [webLines]: one per line, either a date template (see WebTemplateSource) or
     * "list <url> <href-regex>" for a ListingSource.
     */
    fun fetchAll(channels: List<String>, webLines: List<String>, dates: List<LocalDate>): FetchResult {
        val posts = mutableListOf<SourcePost>()
        val errors = mutableListOf<String>()
        for (c in channels) {
            try { posts += TelegramSource(c).fetch() } catch (e: Throwable) { errors += "t.me/$c: ${e.javaClass.simpleName}: ${e.message}" }
        }
        for (line in webLines) {
            try {
                if (line.startsWith("list ")) {
                    val parts = line.removePrefix("list ").trim().split(Regex("\\s+"), limit = 2)
                    posts += ListingSource(parts[0], Regex(parts.getOrElse(1) { "." })).fetch()
                } else {
                    posts += WebTemplateSource(line).fetch(dates)
                }
            } catch (e: Throwable) {
                errors += "$line: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
        return FetchResult(posts, errors, Instant.now())
    }
}
