package ua.svitlo.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.widget.RemoteViews
import ua.svitlo.core.DaySchedule
import ua.svitlo.core.KYIV
import ua.svitlo.core.PowerState
import ua.svitlo.core.Status
import ua.svitlo.core.StatusCalc
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class SmallWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = Widgets.updateAll(ctx)
    override fun onEnabled(ctx: Context) {
        Refresher.ensurePeriodic(ctx)
        Refresher.refreshNow(ctx)
    }
    override fun onDisabled(ctx: Context) = Widgets.updateAll(ctx)
}

class WideWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = Widgets.updateAll(ctx)
    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) =
        Widgets.updateAll(ctx)
    override fun onEnabled(ctx: Context) {
        Refresher.ensurePeriodic(ctx)
        Refresher.refreshNow(ctx)
    }
    override fun onDisabled(ctx: Context) = Widgets.updateAll(ctx)
}

/** Everything a widget shows, independent of size. */
data class Look(
    val bg: Int,
    val fg: Int,
    val dim: Int,
    val big: Int,
    val icon: Int,
    val label: String,
    val bigText: String,
    val bigSp: Float,
    val sub: String,
    val barBase: Int,
    val barOff: Int,
)

object Widgets {
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY = DateTimeFormatter.ofPattern("EEE, d MMMM", Locale.forLanguageTag("uk"))

    private const val YELLOW = 0xFFFFD23F.toInt()
    private const val PALE = 0xFFFFF3C4.toInt()
    private const val INK = 0xFF14161B.toInt()
    private const val INK_DIM = 0xFF3A3200.toInt()
    private const val NIGHT = 0xFF1F2430.toInt()
    private const val NIGHT_BAR = 0xFF4A5060.toInt()
    private const val SNOW = 0xFFF2F3F5.toInt()
    private const val SNOW_DIM = 0xFFC9CCD4.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val GREY_TXT = 0xFF333844.toInt()
    private const val GREY_BAR = 0xFFDADDE3.toInt()

    fun updateAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val small = mgr.getAppWidgetIds(ComponentName(ctx, SmallWidget::class.java))
        val wide = mgr.getAppWidgetIds(ComponentName(ctx, WideWidget::class.java))
        if (small.isEmpty() && wide.isEmpty()) {
            Alarms.cancelTick(ctx)
            return
        }
        val st = Store(ctx)
        val days = st.loadDays()
        val now = LocalDateTime.now(KYIV)
        val status = StatusCalc.compute(now, days)
        val look = look(now, status, st)
        small.forEach { mgr.updateAppWidget(it, small(ctx, look, st)) }
        wide.forEach { mgr.updateAppWidget(it, wide(ctx, mgr, it, look, st, days, now)) }
        Alarms.scheduleTick(ctx)
    }

    private fun fmtUntil(now: LocalDateTime, t: LocalDateTime): String =
        if (t.toLocalDate().isAfter(now.toLocalDate())) "завтра ${t.format(HM)}" else t.format(HM)

    private fun stale(st: Store): Boolean {
        val s = st.lastSuccess ?: return true
        return Duration.between(s, Instant.now()).toHours() >= 3
    }

    fun look(now: LocalDateTime, s: Status, st: Store): Look {
        val staleNote = if (stale(st)) " · дані застаріли" else ""
        return when (s.state) {
            PowerState.ON -> {
                val until = s.until
                if (until == null) Look(
                    R.drawable.bg_on, INK, INK_DIM, INK, R.drawable.ic_bulb,
                    "Світло є", "весь день", 30f, "відключень не заплановано$staleNote", PALE, NIGHT,
                ) else Look(
                    R.drawable.bg_on, INK, INK_DIM, INK, R.drawable.ic_bulb,
                    if (until.toLocalDate().isAfter(now.toLocalDate())) "Світло є до завтра" else "Світло є до",
                    until.format(HM), 46f, "ще ${StatusCalc.humanDuration(s.minutesLeft ?: 0)}$staleNote", PALE, NIGHT,
                )
            }
            PowerState.OFF -> {
                val until = s.until
                Look(
                    R.drawable.bg_off, SNOW, SNOW_DIM, YELLOW, R.drawable.ic_bulb_off,
                    if (until != null && until.toLocalDate().isAfter(now.toLocalDate())) "Світла немає, буде завтра о" else "Світла немає, буде о",
                    until?.format(HM) ?: "?", 46f,
                    (if (until != null) "через ${StatusCalc.humanDuration(s.minutesLeft ?: 0)}" else "кінець ще не опубліковано") + staleNote,
                    YELLOW, NIGHT_BAR,
                )
            }
            PowerState.EMERGENCY -> Look(
                R.drawable.bg_emergency, WHITE, WHITE, WHITE, R.drawable.ic_warning,
                "Черкащина", "Аварійні відключення", 22f, "графіки не діють$staleNote", 0x66FFFFFF, WHITE,
            )
            PowerState.UNKNOWN -> Look(
                R.drawable.bg_unknown, INK, GREY_TXT, INK, R.drawable.ic_bulb,
                "Графік на сьогодні", "немає", 34f,
                (if (st.lastCheck == null) "ще не перевіряли" else "не знайдено в джерелах") + staleNote,
                GREY_BAR, NIGHT,
            )
        }
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun common(ctx: Context, rv: RemoteViews, l: Look, st: Store) {
        rv.setInt(R.id.root, "setBackgroundResource", l.bg)
        rv.setImageViewResource(R.id.icon, l.icon)
        rv.setInt(R.id.icon, "setColorFilter", l.fg)
        rv.setTextViewText(R.id.queue, st.queue)
        rv.setTextColor(R.id.queue, l.fg)
        rv.setTextViewText(R.id.label, l.label)
        rv.setTextColor(R.id.label, l.dim)
        rv.setTextViewText(R.id.big, l.bigText)
        rv.setTextColor(R.id.big, l.big)
        rv.setTextViewTextSize(R.id.big, TypedValue.COMPLEX_UNIT_SP, l.bigSp)
        rv.setTextViewText(R.id.sub, l.sub)
        rv.setTextColor(R.id.sub, l.dim)
        rv.setOnClickPendingIntent(R.id.root, openApp(ctx))
    }

    private fun small(ctx: Context, l: Look, st: Store): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.widget_small).also { common(ctx, it, l, st) }

    private fun wide(
        ctx: Context, mgr: AppWidgetManager, id: Int, l: Look, st: Store,
        days: Map<LocalDate, DaySchedule>, now: LocalDateTime,
    ): RemoteViews {
        val rv = RemoteViews(ctx.packageName, R.layout.widget_wide)
        common(ctx, rv, l, st)
        val today = now.toLocalDate()
        rv.setTextViewText(R.id.place, "Черкаси · ${st.queue}")
        rv.setTextColor(R.id.place, l.fg)
        rv.setTextViewText(R.id.date, today.format(DAY))
        rv.setTextColor(R.id.date, l.dim)
        rv.setTextViewText(R.id.checked, st.lastCheck?.let { "перевірено " + it.atZone(KYIV).format(HM) } ?: "")
        rv.setTextColor(R.id.checked, l.dim)

        val tomorrow = days[today.plusDays(1)]
        val tText = when {
            tomorrow == null || !tomorrow.hasSchedule -> "Графік на завтра ще не вийшов"
            tomorrow.emergency -> "Завтра: аварійні відключення"
            tomorrow.outages.isEmpty() -> "Завтра: без відключень"
            else -> "Завтра без світла: " + tomorrow.outages.joinToString(", ")
        }
        rv.setTextViewText(R.id.tomorrow, tText)
        rv.setTextColor(R.id.tomorrow, l.fg)

        val opts = mgr.getAppWidgetOptions(id)
        val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            .takeIf { it > 0 } ?: opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
        val density = ctx.resources.displayMetrics.density
        val wPx = ((wDp - 32).coerceIn(120, 600) * density).toInt()
        val hPx = (34 * density).toInt()
        val todaySched = days[today]
        val outs = if (todaySched?.hasSchedule == true) todaySched.outages.map { it.start to it.end } else emptyList()
        rv.setImageViewBitmap(R.id.bar, bar(wPx, hPx, density, outs, now.hour * 60 + now.minute, l))
        return rv
    }

    /** 24 h strip: outage segments, hour labels, red "now" marker. */
    private fun bar(w: Int, h: Int, d: Float, outs: List<Pair<Int, Int>>, nowMin: Int, l: Look): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val barH = 18 * d
        val r = 6 * d
        p.color = l.barBase
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), barH), r, r, p)
        p.color = l.barOff
        c.save()
        val clip = android.graphics.Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), barH), r, r, android.graphics.Path.Direction.CW) }
        c.clipPath(clip)
        outs.forEach { (s, e) -> c.drawRect(w * s / 1440f, 0f, w * e / 1440f, barH, p) }
        c.restore()
        p.color = 0xFFE04F2E.toInt()
        val x = w * nowMin / 1440f
        c.drawRect(x - 1.5f * d, 0f, x + 1.5f * d, barH, p)

        p.color = l.dim
        p.textSize = 10 * d
        p.typeface = Typeface.DEFAULT_BOLD
        for (hh in 0..24 step 3) {
            val tx = w * hh / 24f
            val label = "%02d".format(hh)
            val tw = p.measureText(label)
            val pos = (tx - tw / 2).coerceIn(0f, w - tw)
            c.drawText(label, pos, h - 2 * d, p)
        }
        return bmp
    }
}
