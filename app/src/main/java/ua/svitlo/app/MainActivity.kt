package ua.svitlo.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import ua.svitlo.core.DaySchedule
import ua.svitlo.core.KYIV
import ua.svitlo.core.StatusCalc
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val dt = DateTimeFormatter.ofPattern("d.MM HH:mm")

    private lateinit var st: Store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        st = Store(this)

        findViewById<EditText>(R.id.edit_queue).setText(st.queue)
        findViewById<EditText>(R.id.edit_channels).setText(st.channelsRaw)
        findViewById<EditText>(R.id.edit_templates).setText(st.templatesRaw)

        findViewById<Button>(R.id.btn_refresh).setOnClickListener { refresh() }
        findViewById<Button>(R.id.btn_save).setOnClickListener { save() }
        findViewById<Button>(R.id.btn_notif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        findViewById<Button>(R.id.btn_exact).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun refresh() {
        findViewById<TextView>(R.id.status).text = "Перевіряю джерела…"
        io.execute {
            runCatching { Refresher.run(applicationContext) }
            runOnUiThread { render() }
        }
    }

    private fun save() {
        val q = findViewById<EditText>(R.id.edit_queue).text.toString().trim()
        if (!Regex("""[1-6]\.[12]""").matches(q)) {
            Toast.makeText(this, "Черга має бути у форматі 4.1", Toast.LENGTH_SHORT).show()
            return
        }
        if (q != st.queue) st.clearDays()
        st.queue = q
        st.channelsRaw = findViewById<EditText>(R.id.edit_channels).text.toString()
        st.templatesRaw = findViewById<EditText>(R.id.edit_templates).text.toString()
        Toast.makeText(this, "Збережено", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun dayText(title: String, d: DaySchedule?): String = buildString {
        append(title).append(": ")
        when {
            d == null || !d.hasSchedule -> append(if (d?.emergency == true) "аварійні відключення" else "графіка ще немає")
            else -> {
                if (d.emergency) append("аварійні відключення; за графіком ")
                append(if (d.outages.isEmpty()) "без відключень" else "без світла " + d.outages.joinToString(", "))
                append("\n   джерело: ").append(d.sourceId)
                append(", ").append(d.publishedAt.atZone(KYIV).format(dt))
            }
        }
    }

    private fun render() {
        val now = LocalDateTime.now(KYIV)
        val days = st.loadDays()
        val s = StatusCalc.compute(now, days)
        val look = Widgets.look(now, s, st)
        findViewById<TextView>(R.id.status).text = "${look.label} ${look.bigText}\n${look.sub}"
        findViewById<View>(R.id.status_card).setBackgroundResource(look.bg)
        findViewById<TextView>(R.id.status).setTextColor(look.fg)

        val today = now.toLocalDate()
        findViewById<TextView>(R.id.days).text =
            dayText("Сьогодні", days[today]) + "\n\n" + dayText("Завтра", days[today.plusDays(1)])

        val info = buildString {
            append("Остання перевірка: ").append(st.lastCheck?.atZone(KYIV)?.format(dt) ?: "—")
            append("\nОстанні отримані дані: ").append(st.lastSuccess?.atZone(KYIV)?.format(dt) ?: "—")
            append("\nОновлення у фоні: щогодини. Сповіщення: за ${Alarms.LEAD_MIN} хв до відключення.")
            if (!Alarms.canExact(this@MainActivity)) append("\nТочні будильники вимкнені — сповіщення може запізнитися на кілька хвилин.")
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) append("\nСповіщення не дозволені.")
            val priv = st.privateChannelLines()
            if (priv.isNotEmpty()) append("\nПриватні канали не читаються без входу в Telegram: ").append(priv.joinToString(", "))
            if (st.lastErrors.isNotBlank()) append("\nДіагностика:\n").append(st.lastErrors)
        }
        findViewById<TextView>(R.id.info).text = info
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }
}
