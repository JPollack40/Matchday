package com.serena.matchday.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import com.serena.matchday.data.Service
import com.serena.matchday.model.Game
import com.serena.matchday.model.Market
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Opens a service: its app if installed, else its Play Store page, else its website. No deep links into games. */
object Launch {
    fun installed(ctx: Context, pkg: String?): Boolean =
        pkg != null && ctx.packageManager.getLaunchIntentForPackage(pkg) != null

    fun intent(ctx: Context, s: Service): Intent? {
        s.pkg?.let { pkg ->
            ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            return Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                .setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return s.web?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    fun open(ctx: Context, s: Service) {
        val i = intent(ctx, s) ?: return
        try {
            ctx.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            // No Play Store: fall back to the web page.
            val web = s.pkg?.let { "https://play.google.com/store/apps/details?id=$it" } ?: s.web ?: return
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.web ?: web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Opens a radio page: the app that handles the link if there is one, else the browser. */
    fun openUrl(ctx: Context, url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /**
     * "Watch on X" only for a service you have and whose app is installed. An installed app is not a
     * subscription (NFL Sunday Ticket lives in the YouTube app), so services you don't have say "Get".
     */
    fun label(ctx: Context, s: Service, mine: Boolean): String = when {
        mine && installed(ctx, s.pkg) -> "Watch on ${s.name}"
        s.pkg != null -> "Get ${s.name}"
        else -> "Open ${s.name} website"
    }

    /** "Add to calendar": the system calendar's new-event screen, prefilled. Needs no permission. */
    fun addToCalendar(ctx: Context, g: Game, serviceName: String?) {
        val hours = if (g.league.isFight) 5 else 3
        val title = g.displayTitle() + (serviceName?.let { " on $it" } ?: "")
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, g.start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, g.start + hours * 3600_000L)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, g.venue.orEmpty())
            .putExtra(CalendarContract.Events.DESCRIPTION, "${g.league.label}. Where to watch: ${serviceName ?: Fmt.networks(g)}. Added by Matchday.")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }
}

object Fmt {
    private val zone get() = ZoneId.systemDefault()
    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val clock = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US)
    private val dayTime = DateTimeFormatter.ofPattern("EEE MMM d, h:mm a", Locale.US)
    private val day = DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)
    private val full = DateTimeFormatter.ofPattern("EEEE, MMMM d 'at' h:mm a", Locale.US)

    fun time(t: Long): String = time.format(Instant.ofEpochMilli(t).atZone(zone))
    /** With seconds, for "Updated 2:31:05 PM". */
    fun clock(t: Long): String = clock.format(Instant.ofEpochMilli(t).atZone(zone))
    fun dayTime(t: Long): String = dayTime.format(Instant.ofEpochMilli(t).atZone(zone))
    fun day(t: Long): String = day.format(Instant.ofEpochMilli(t).atZone(zone))
    fun full(t: Long): String = full.format(Instant.ofEpochMilli(t).atZone(zone))

    /** "CBS", "ESPN, ABC"; national networks first, then regional ones. */
    fun networks(g: Game): String {
        val nat = g.broadcasts.filter { it.market == Market.NATIONAL }.map { it.name }
        return (nat.ifEmpty { g.broadcasts.map { it.name } }).distinct().joinToString(", ")
    }

    fun ago(t: Long, now: Long = System.currentTimeMillis()): String {
        if (t <= 0) return "never"
        val m = (now - t) / 60_000
        return when {
            m < 1 -> "just now"
            m < 60 -> "$m min ago"
            m < 48 * 60 -> "${m / 60} h ago"
            else -> "${m / 1440} days ago"
        }
    }
}
