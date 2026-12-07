package ua.svitlo.app

import android.app.Application
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.svitlo.core.Fetcher
import ua.svitlo.core.KYIV
import ua.svitlo.core.Selector
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class SvitloApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannel(this)
        Refresher.ensurePeriodic(this)
    }
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Refresher.run(applicationContext)
        Result.success()
    }
}

object Refresher {
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun ensurePeriodic(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.HOURS)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("refresh-hourly", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun refreshNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(network).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("refresh-now", ExistingWorkPolicy.REPLACE, req)
    }

    /** Blocking: fetch all sources, rebuild schedules, reschedule alarms, redraw widgets. */
    fun run(ctx: Context) {
        val st = Store(ctx)
        try {
            runInner(ctx, st)
        } catch (t: Throwable) {
            st.lastCheck = Instant.now()
            st.lastErrors = "Збій перевірки: ${t.javaClass.name}: ${t.message}\n" +
                t.stackTrace.take(4).joinToString("\n") { "  at $it" }
        }
    }

    private fun runInner(ctx: Context, st: Store) {
        val today = LocalDate.now(KYIV)
        val dates = listOf(today, today.plusDays(1))
        val res = Fetcher.fetchAll(st.channels(), st.templates(), dates)
        val fresh = Selector.build(res.posts, st.queue, dates.toSet())
        val merged = Selector.mergeWithStored(fresh, st.loadDays())
            .filterKeys { !it.isBefore(today.minusDays(1)) }
        st.saveDays(merged)
        st.lastCheck = Instant.now()
        if (res.posts.isNotEmpty()) st.lastSuccess = Instant.now()
        st.lastErrors = (listOf("Отримано постів/сторінок: ${res.posts.size}") + res.errors).joinToString("\n")
        Alarms.rescheduleNotifications(ctx)
        Widgets.updateAll(ctx)
    }
}
