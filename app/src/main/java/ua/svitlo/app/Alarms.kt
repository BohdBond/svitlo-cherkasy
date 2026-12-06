package ua.svitlo.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.app.Notification
import ua.svitlo.core.KYIV
import ua.svitlo.core.StatusCalc
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object Alarms {
    const val ACTION_NOTIFY = "ua.svitlo.app.NOTIFY"
    const val ACTION_TICK = "ua.svitlo.app.TICK"
    const val LEAD_MIN = 30L
    private const val TICK_CODE = 1

    private fun am(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am(ctx).canScheduleExactAlarms()

    private fun notifyIntent(ctx: Context, code: Int, start: LocalDateTime?, end: LocalDateTime?): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_NOTIFY)
        if (start != null) i.putExtra("start", start.toString())
        if (end != null) i.putExtra("end", end.toString())
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** One alarm LEAD_MIN before each upcoming outage start; immediate notice if we are already inside that window. */
    fun rescheduleNotifications(ctx: Context) {
        val st = Store(ctx)
        val am = am(ctx)
        st.alarmCodes.forEach { am.cancel(notifyIntent(ctx, it.toInt(), null, null)) }

        val now = LocalDateTime.now(KYIV)
        val outages = StatusCalc.outagesAbsolute(st.loadDays(), now.toLocalDate())
            .filter { it.start.isAfter(now) }
        val codes = mutableSetOf<String>()
        val exact = canExact(ctx)
        for (o in outages) {
            val key = o.start.toString()
            val fireAt = o.start.minusMinutes(LEAD_MIN)
            if (!fireAt.isAfter(now)) {
                if (key !in st.notified) Notifier.show(ctx, o.start, o.end)
                continue
            }
            val code = 1000 + (o.start.atZone(KYIV).toEpochSecond() / 60 % 1_000_000).toInt()
            val pi = notifyIntent(ctx, code, o.start, o.end)
            val at = fireAt.atZone(KYIV).toInstant().toEpochMilli()
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            codes += code.toString()
        }
        st.alarmCodes = codes
        // Forget notifications for outages that already started.
        st.notified = st.notified.filter { runCatching { LocalDateTime.parse(it).isAfter(now) }.getOrDefault(false) }.toSet()
    }

    /** Non-wakeup alarm at the next minute so "ще N хв" stays current while the screen is on. */
    fun scheduleTick(ctx: Context) {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_TICK)
        val pi = PendingIntent.getBroadcast(ctx, TICK_CODE, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val now = Instant.now()
        val next = now.toEpochMilli() - now.toEpochMilli() % 60_000 + 60_000
        am(ctx).setWindow(AlarmManager.RTC, next, 15_000, pi)
    }

    fun cancelTick(ctx: Context) {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_TICK)
        val pi = PendingIntent.getBroadcast(ctx, TICK_CODE, i, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pi != null) am(ctx).cancel(pi)
    }
}

object Notifier {
    private const val CHANNEL = "outage"
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun createChannel(ctx: Context) {
        val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH)
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    fun show(ctx: Context, start: LocalDateTime, end: LocalDateTime?) {
        val st = Store(ctx)
        st.notified = st.notified + start.toString()
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val now = LocalDateTime.now(KYIV)
        val mins = Duration.between(now, start).toMinutes().coerceAtLeast(0)
        val title = if (mins > 0) "Через ${StatusCalc.humanDuration(mins)} відключення світла" else "Відключення світла"
        val text = buildString {
            append("Черга ${st.queue}: без світла з ${start.format(HM)}")
            if (end != null) append(" до ${end.format(HM)}")
        }
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_bulb_off)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java)
            .notify((start.atZone(KYIV).toEpochSecond() / 60 % 1_000_000).toInt(), n)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Alarms.ACTION_NOTIFY -> {
                val start = intent.getStringExtra("start")?.let(LocalDateTime::parse) ?: return
                val end = intent.getStringExtra("end")?.let(LocalDateTime::parse)
                Notifier.show(ctx, start, end)
                Widgets.updateAll(ctx)
            }
            Alarms.ACTION_TICK -> Widgets.updateAll(ctx)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Refresher.ensurePeriodic(ctx)
        Alarms.rescheduleNotifications(ctx)
        Widgets.updateAll(ctx)
    }
}
