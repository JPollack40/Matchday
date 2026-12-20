package com.serena.matchday.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.serena.matchday.MainActivity
import com.serena.matchday.MatchdayApp
import com.serena.matchday.R
import com.serena.matchday.alerts.Alerts
import com.serena.matchday.data.Repository
import com.serena.matchday.logic.CoverStatus
import com.serena.matchday.logic.CoverageEngine
import com.serena.matchday.logic.Spoilers
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.ui.Fmt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Small widget: the next pinned game. Sized for the cover screen. */
class NextGameSmall : NextGameWidget(wide = false)

/** Wide widget: the next pinned game, its network and the game after it. For the inner screen. */
class NextGameWide : NextGameWidget(wide = true)

/**
 * Both widgets draw from the saved data only (no network): the app and the background refresh
 * keep it current and call [Widgets.updateAll] after every refresh and settings change. The
 * 30-minute system update moves "Today 7 PM" on to "LIVE" without a refresh.
 */
abstract class NextGameWidget(private val wide: Boolean) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val repo = (context.applicationContext as MatchdayApp).repo
        CoroutineScope(Dispatchers.IO).launch {
            try {
                repo.loadCache()
                val views = Widgets.render(context, repo, wide)
                ids.forEach { manager.updateAppWidget(it, views) }
            } finally {
                pending.finish()
            }
        }
    }
}

object Widgets {
    private const val COVERED = 0xFF3DDC84.toInt()
    private const val MAYBE = 0xFFFCC24B.toInt()
    private const val NOT_COVERED = 0xFFFF7A6B.toInt()
    private const val MUTED = 0xFFA6B0C3.toInt()

    /** Redraws every placed widget from the repository's current data. */
    fun updateAll(context: Context, repo: Repository) {
        val m = AppWidgetManager.getInstance(context)
        for ((cls, wide) in listOf(NextGameSmall::class.java to false, NextGameWide::class.java to true)) {
            val ids = m.getAppWidgetIds(ComponentName(context, cls))
            if (ids.isEmpty()) continue
            val views = render(context, repo, wide)
            ids.forEach { m.updateAppWidget(it, views) }
        }
    }

    fun render(context: Context, repo: Repository, wide: Boolean): RemoteViews {
        val v = RemoteViews(context.packageName, if (wide) R.layout.widget_wide else R.layout.widget_small)
        val s = repo.prefs.settings.value
        val table = repo.table.value
        val upcoming = repo.pinnedUpcoming(s).map { it.first }
        val g = upcoming.firstOrNull()
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (g == null) {
            v.setTextViewText(R.id.w_when, "MATCHDAY")
            v.setTextViewText(R.id.w_matchup, if (s.pins.isEmpty()) "Pin a team to see its next game here" else "No pinned games coming up")
            v.setTextViewText(R.id.w_cover, "Open Matchday")
            v.setTextColor(R.id.w_cover, MUTED)
            if (wide) { v.setTextViewText(R.id.w_network, ""); v.setTextViewText(R.id.w_next, "") }
            v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 9000, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            return v
        }
        val hidden = Spoilers.hidden(g, s.hideAll, s.hideKeys, emptySet())
        val cov = CoverageEngine.evaluate(g, table, s.user)
        v.setTextViewText(R.id.w_when, "${g.league.label} · ${whenText(g, hidden)}")
        v.setTextViewText(R.id.w_matchup, matchup(g, hidden, wide))
        val (label, color) = when (cov.status) {
            CoverStatus.COVERED -> (cov.mine.firstOrNull { !it.ifCarriedLocally }?.serviceName ?: "Covered") to COVERED
            CoverStatus.MAYBE -> "${cov.mine.first().network}, if local" to MAYBE
            CoverStatus.NOT_COVERED -> "Not covered" to NOT_COVERED
            CoverStatus.NO_LISTING -> "No listing yet" to MUTED
        }
        v.setTextViewText(R.id.w_cover, label)
        v.setTextColor(R.id.w_cover, color)
        if (wide) {
            v.setTextViewText(R.id.w_network, Fmt.networks(g).ifEmpty { "Network not announced yet" })
            val next = upcoming.getOrNull(1)
            v.setTextViewText(R.id.w_next, next?.let { "Then: ${it.displayTitle()} · ${Fmt.dayTime(it.start)}" } ?: "")
        }
        v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
            context, 9001 + (if (wide) 1 else 0),
            Intent(open).putExtra(Alerts.EXTRA_GAME, g.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ))
        return v
    }

    private fun whenText(g: Game, hidden: Boolean): String = when (g.state) {
        GameState.LIVE -> if (hidden || g.statusText.isBlank()) "LIVE" else "LIVE · ${g.statusText}"
        GameState.POSTPONED -> g.statusText.ifBlank { "Postponed" }
        GameState.FINAL -> "Ended"
        GameState.SCHEDULED -> {
            val zone = ZoneId.systemDefault()
            val day = Instant.ofEpochMilli(g.start).atZone(zone).toLocalDate()
            val today = LocalDate.now(zone)
            when (day) {
                today -> "Today ${Fmt.time(g.start)}"
                today.plusDays(1) -> "Tomorrow ${Fmt.time(g.start)}"
                else -> Fmt.dayTime(g.start)
            }
        }
    }

    /** Scores only for a live game that isn't hidden. */
    private fun matchup(g: Game, hidden: Boolean, wide: Boolean): String {
        if (g.league.isFight) return g.title ?: "${g.home.name} vs ${g.away.name}"
        val showScore = g.state == GameState.LIVE && !hidden && g.home.score != null && g.away.score != null
        fun name(side: com.serena.matchday.model.Side) = if (wide) side.shortName else side.abbrev
        return if (showScore) "${name(g.away)} ${g.away.score}  at  ${name(g.home)} ${g.home.score}"
        else "${name(g.away)} at ${name(g.home)}"
    }
}
