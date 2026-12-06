package ua.svitlo.core

import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

private const val UA = "Mozilla/5.0 (Linux; Android 14) SvitloWidget/1.0"
private const val TIMEOUT_MS = 20_000

/** Public Telegram channel through its web preview, t.me/s/<name>. Private (t.me/c/...) channels are not readable. */
class TelegramSource(val channel: String) {
    fun fetch(): List<SourcePost> {
        val doc = Jsoup.connect("https://t.me/s/$channel").userAgent(UA).timeout(TIMEOUT_MS).get()
        return doc.select("div.tgme_widget_message[data-post]").mapNotNull { m ->
            val text = m.selectFirst("div.tgme_widget_message_text")?.let { el ->
                el.select("br").forEach { it.after("\n") }
                el.wholeText()
            } ?: return@mapNotNull null
            val time = m.selectFirst("a.tgme_widget_message_date time[datetime]")?.attr("datetime")
                ?: m.selectFirst("time[datetime]")?.attr("datetime")
                ?: return@mapNotNull null
            SourcePost("t.me/" + m.attr("data-post"), text, OffsetDateTime.parse(time).toInstant())
        }
    }
}

/**
 * A news site with one article per date. Placeholders: {yyyy} {mm} {dd} {d} {month}
 * ({month} = transliterated Ukrainian genitive, e.g. "grudnya").
 */
class WebTemplateSource(val template: String) {
    fun urlFor(date: LocalDate): String = template
        .replace("{yyyy}", date.year.toString())
        .replace("{mm}", "%02d".format(date.monthValue))
        .replace("{dd}", "%02d".format(date.dayOfMonth))
        .replace("{d}", date.dayOfMonth.toString())
        .replace("{month}", MONTH_TRANSLIT[date.monthValue - 1])

    fun fetch(dates: Collection<LocalDate>): List<SourcePost> = dates.mapNotNull { date ->
        val url = urlFor(date)
        try {
            val doc = Jsoup.connect(url).userAgent(UA).timeout(TIMEOUT_MS).get()
            val body = doc.selectFirst("article .entry-content, .entry-content, article") ?: doc.body()
            val time = doc.selectFirst("meta[property=article:modified_time]")?.attr("content")
                ?: doc.selectFirst("meta[property=article:published_time]")?.attr("content")
            val published = time?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
                ?: date.atStartOfDay(KYIV).toInstant()
            val title = doc.title()
            SourcePost(url, title + "\n" + body.wholeText(), published)
        } catch (e: HttpStatusException) {
            if (e.statusCode == 404) null else throw e
        }
    }

    companion object {
        val MONTH_TRANSLIT = listOf(
            "sichnya", "lyutogo", "bereznya", "kvitnya", "travnya", "chervnya",
            "lypnya", "serpnya", "veresnya", "zhovtnya", "lystopada", "grudnya",
        )
    }
}

data class FetchResult(val posts: List<SourcePost>, val errors: List<String>, val at: Instant)

object Fetcher {
    fun fetchAll(channels: List<String>, templates: List<String>, dates: List<LocalDate>): FetchResult {
        val posts = mutableListOf<SourcePost>()
        val errors = mutableListOf<String>()
        for (c in channels) {
            try { posts += TelegramSource(c).fetch() } catch (e: Exception) { errors += "t.me/$c: ${e.message}" }
        }
        for (t in templates) {
            try { posts += WebTemplateSource(t).fetch(dates) } catch (e: Exception) { errors += "$t: ${e.message}" }
        }
        return FetchResult(posts, errors, Instant.now())
    }
}
