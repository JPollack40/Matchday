package com.serena.matchday.alerts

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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.serena.matchday.MainActivity
import com.serena.matchday.MatchdayApp
import com.serena.matchday.R
import com.serena.matchday.data.Pin
import com.serena.matchday.data.Prefs
import com.serena.matchday.data.ServicesTable
import com.serena.matchday.data.Settings
import com.serena.matchday.logic.CoverageEngine
import com.serena.matchday.logic.ScheduleChange
import com.serena.matchday.model.Game
import com.serena.matchday.ui.Launch
import com.serena.matchday.ui.Fmt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Notifications never show scores, results or records, so they're safe with hide-scores on.
 * Everything is scheduled on the phone; there is no server.
 */
object Alerts {
    const val CH_SOON = "starting_soon"
    const val CH_CHANGED = "schedule_changed"
    const val EXTRA_GAME = "game"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SOON, "Starting soon", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A pinned team's game or a pinned event is about to start"
        })
        nm.createNotificationChannel(NotificationChannel(CH_CHANGED, "Schedule changed", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A pinned game's start time or network changed"
        })
    }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canExact(ctx: Context): Boolean = Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun requestCode(gameId: String) = gameId.hashCode()

    private fun reminderIntent(ctx: Context, gameId: String) = PendingIntent.getBroadcast(
        ctx, requestCode(gameId),
        Intent(ctx, AlertReceiver::class.java).setAction("soon").putExtra(EXTRA_GAME, gameId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sets one alarm per upcoming pinned game at start minus the lead time; cancels the rest. */
    fun scheduleReminders(ctx: Context, pinned: List<Pair<Game, Pin>>, s: Settings, prefs: Prefs) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val want = if (!s.startingSoon) emptyList() else pinned.filter { (g, p) ->
            p.alerts && g.start - s.leadMinutes * 60_000L > now && g.start - now < 15L * 86_400_000L
        }.map { it.first }
        val wantIds = want.map { it.id }.toSet()
        (prefs.alarmIds - wantIds).forEach { am.cancel(reminderIntent(ctx, it)) }
        for (g in want) {
            val at = g.start - s.leadMinutes * 60_000L
            val pi = reminderIntent(ctx, g.id)
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setWindow(AlarmManager.RTC_WAKEUP, at - 5 * 60_000L, 5 * 60_000L, pi)
        }
        prefs.alarmIds = wantIds
    }

    private fun openGame(ctx: Context, g: Game) = PendingIntent.getActivity(
        ctx, requestCode(g.id) + 1,
        Intent(ctx, MainActivity::class.java).putExtra(EXTRA_GAME, g.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notifySoon(ctx: Context, g: Game, table: ServicesTable, s: Settings) {
        if (!canNotify(ctx)) return
        val cov = CoverageEngine.evaluate(g, table, s.user)
        val best = cov.options.firstOrNull { it.mine && it.serviceId != "antenna" }
        val where = Fmt.networks(g)
        val text = buildString {
            append(Fmt.time(g.start))
            if (where.isNotEmpty()) append(" on ").append(where)
            append(" · ")
            append(cov.headline)
        }
        val b = NotificationCompat.Builder(ctx, CH_SOON)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFCA311.toInt())
            .setContentTitle("Starting soon: ${g.displayTitle()}")
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setContentIntent(openGame(ctx, g))
            .setAutoCancel(true)
        val service = best?.let { table.service(it.serviceId) }
        if (service != null && service.kind != com.serena.matchday.data.ServiceKind.ANTENNA) {
            Launch.intent(ctx, service)?.let { intent ->
                val pi = PendingIntent.getActivity(ctx, requestCode(g.id) + 2, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                b.addAction(0, "Watch on ${service.name}", pi)
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(ctx).notify(requestCode(g.id), b.build()) }
    }

    fun notifyChange(ctx: Context, c: ScheduleChange, table: ServicesTable, s: Settings) {
        if (!canNotify(ctx)) return
        val parts = mutableListOf<String>()
        if (c.timeChanged) parts += "Time: ${Fmt.dayTime(c.old.start)} → ${Fmt.dayTime(c.new.start)}"
        if (c.networkChanged) parts += "Network: ${c.old.networks.ifEmpty { "none" }} → ${c.new.networks.ifEmpty { "none" }}"
        val text = parts.joinToString("\n")
        val b = NotificationCompat.Builder(ctx, CH_CHANGED)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFCA311.toInt())
            .setContentTitle("Schedule changed: ${c.game.displayTitle()}")
            .setContentText(parts.firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openGame(ctx, c.game))
            .setAutoCancel(true)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(ctx).notify(requestCode(c.game.id) + 7, b.build()) }
    }

    fun scheduleBackgroundRefresh(ctx: Context, on: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!on) { wm.cancelUniqueWork("refresh"); return }
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(Alerts.EXTRA_GAME) ?: return
        val app = context.applicationContext as MatchdayApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = app.repo
                repo.loadCache()
                val s = repo.prefs.settings.value
                val g = repo.game(id)
                if (g != null && s.startingSoon && repo.isPinnedGame(g, s)?.alerts == true) {
                    Alerts.notifySoon(context, g, repo.table.value, s)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Puts the reminders back after a restart or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MatchdayApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.repo.loadCache()
                app.repo.checkAlerts()
            } finally {
                pending.finish()
            }
        }
    }
}

/** Slow background refresh (every 6 hours, on any network) so change alerts work without opening the app. */
class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as MatchdayApp).repo
        return runCatching { repo.refresh(force = false); Result.success() }.getOrElse { Result.retry() }
    }
}
