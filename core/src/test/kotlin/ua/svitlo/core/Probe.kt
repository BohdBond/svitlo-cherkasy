package ua.svitlo.core

import java.net.HttpURLConnection
import java.net.URL

/** Dumps what a page contains (one GitHub annotation per URL). Run: ./gradlew :core:probe */
fun main() {
    val urls = listOf(
        "https://t.me/s/pat_cherkasyoblenergo?q=%D0%93%D0%9F%D0%92",
        "https://www.cherkasyoblenergo.com/media/hrafik-pohodynnykh-vidklyuchen-hpv-na-6-hrudnya",
        "https://www.cherkasyoblenergo.com/media",
    )
    for (u in urls) {
        val info = try {
            val c = URL(u).openConnection() as HttpURLConnection
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) SvitloWidget/1.1")
            c.connectTimeout = 20000; c.readTimeout = 20000
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() }?.toString(Charsets.UTF_8) ?: ""
            val doc = org.jsoup.Jsoup.parse(body, u)
            val text = doc.body()?.text() ?: ""
            val scripts = doc.select("script").map { it.attr("src").ifEmpty { "inline:" + it.data().length } }
            val jsonHints = Regex("""(api|json|fetch|queue|черг|schedule|graph)[^"'\s]{0,60}""", RegexOption.IGNORE_CASE)
                .findAll(doc.select("script").joinToString(" ") { it.data() + " " + it.attr("src") })
                .map { it.value }.distinct().take(25).toList()
            val idx = text.indexOf("4.1")
            val links = doc.select("a[href]").map { it.absUrl("href") }.filter { it.contains("hpv") || it.contains("hrafik") }.distinct().take(12)
            val shown = WebPage.shownTime(text)
            "HTTP $code len=${body.length} title=${doc.title()} | shownTime=$shown | links=$links | " +
                "around4.1=${if (idx >= 0) text.substring((idx - 150).coerceAtLeast(0), (idx + 450).coerceAtMost(text.length)) else "-"} | " +
                "start=${text.take(500)} | parsed=${ScheduleParser.extractAll(doc.title() + " " + text)["4.1"]}"
        } catch (t: Throwable) {
            "ERROR $t"
        }
        println("::notice title=$u::" + info.replace("\n", " ").replace("::", ": :").take(6000))
    }
}
