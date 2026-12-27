package com.serena.matchday.data

import android.content.Context
import android.util.Log
import com.serena.matchday.alerts.Alerts
import com.serena.matchday.logic.ChangeDetector
import com.serena.matchday.logic.LivePoll
import com.serena.matchday.logic.Snapshot
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameDetail
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import com.serena.matchday.model.Team
import com.serena.matchday.model.objects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A page of the home screen: an NFL week, or a 7-day block when there's no NFL calendar. */
data class WeekRange(val key: String, val label: String, val start: Long, val end: Long, val nfl: NflWeek? = null) {
    operator fun contains(t: Long) = t in start until end
}

/** [scoresAt]: the last live-scores update, which is lighter and more frequent than a full refresh ([fetchedAt]). */
data class FeedStatus(val fetchedAt: Long = 0, val error: String? = null, val loading: Boolean = false, val scoresAt: Long = 0) {
    val updatedAt get() = maxOf(fetchedAt, scoresAt)
}

data class Diagnostics(
    val problems: List<String> = emptyList(),
    val tableSource: String = "bundled",
    val lastRefresh: Map<String, Long> = emptyMap(),
)

class Repository(private val context: Context, val prefs: Prefs) {
    private val tag = "Matchday"
    private val dir = File(context.filesDir, "feeds").apply { mkdirs() }
    val nfl = EspnNfl()
    val nhl = NhlSource()
    val ufc = EspnUfc()
    val mlb = MlbSource()
    val pfl = EspnPfl()
    private val sources: List<ScheduleSource> = listOf(nfl, nhl, mlb, ufc, pfl)

    private val _table = MutableStateFlow(loadBundledTable()).also { t -> mlb.knownName = { t.value.network(it)?.name } }
    val table: StateFlow<ServicesTable> = _table
    private val _weeks = MutableStateFlow<List<WeekRange>>(emptyList())
    val weeks: StateFlow<List<WeekRange>> = _weeks
    /** Week key -> games of every league in it. */
    private val _games = MutableStateFlow<Map<String, List<Game>>>(emptyMap())
    val games: StateFlow<Map<String, List<Game>>> = _games
    private val _status = MutableStateFlow<Map<String, FeedStatus>>(emptyMap())
    val status: StateFlow<Map<String, FeedStatus>> = _status
    /** Pinned events outside the loaded weeks, fetched on their own. */
    private val _pinnedEvents = MutableStateFlow<List<Game>>(emptyList())
    val pinnedEvents: StateFlow<List<Game>> = _pinnedEvents
    private val _teams = MutableStateFlow<List<Team>>(emptyList())
    val teams: StateFlow<List<Team>> = _teams
    private val _upcomingCards = MutableStateFlow<List<Game>>(emptyList())
    val upcomingCards: StateFlow<List<Game>> = _upcomingCards
    /** Pinned team key -> its season (for "What am I missing"), fetched only when that screen opens. */
    private val _seasons = MutableStateFlow<Map<String, List<Game>>>(emptyMap())
    val seasons: StateFlow<Map<String, List<Game>>> = _seasons
    /** Plays and stats of games opened since the app started, by game id. In memory only. */
    private val _details = MutableStateFlow<Map<String, GameDetail>>(emptyMap())
    val details: StateFlow<Map<String, GameDetail>> = _details
    private val _diag = MutableStateFlow(Diagnostics())
    val diagnostics: StateFlow<Diagnostics> = _diag

    private val alertLock = Mutex()
    @Volatile private var loaded = false

    // ------------------------------------------------------------ start-up from cache

    /** Loads everything cached on the phone. Fast; no network. */
    suspend fun loadCache() = withContext(Dispatchers.IO) {
        if (loaded) return@withContext
        read("services.json")?.let { runCatching { ServicesTable.parse(it) }.getOrNull() }?.let {
            if (it.updated >= _table.value.updated) { _table.value = it; diag { d -> d.copy(tableSource = "downloaded, updated ${it.updated}") } }
        }
        read("weeks.json")?.let { txt -> _weeks.value = buildWeeks(runCatching { nfl.parseCalendar(JSONObject(txt)) }.getOrDefault(emptyList())) }
        if (_weeks.value.isEmpty()) _weeks.value = buildWeeks(emptyList())
        read("teams.json")?.let { txt -> _teams.value = JSONArray(txt).objects().mapNotNull { Team.fromJson(it) } }
        applyNhlMeta()
        read("cards.json")?.let { txt -> _upcomingCards.value = JSONArray(txt).objects().mapNotNull { Game.fromJson(it) } }
        read("pinned-events.json")?.let { txt -> _pinnedEvents.value = JSONArray(txt).objects().mapNotNull { Game.fromJson(it) } }
        val map = mutableMapOf<String, List<Game>>()
        val st = mutableMapOf<String, FeedStatus>()
        for (w in _weeks.value) {
            val all = mutableListOf<Game>()
            var fetched = Long.MAX_VALUE
            for (s in sources) {
                val txt = read("week-${w.key}-${s.league.key}.json") ?: continue
                val o = JSONObject(txt)
                fetched = minOf(fetched, o.optLong("fetchedAt"))
                all += o.optJSONArray("games").objects().mapNotNull { Game.fromJson(it) }
            }
            if (all.isNotEmpty() || fetched != Long.MAX_VALUE) {
                map[w.key] = all.sortedBy { it.start }
                st[w.key] = FeedStatus(fetchedAt = if (fetched == Long.MAX_VALUE) 0 else fetched)
            }
        }
        _games.value = map
        _status.value = st
        loaded = true
    }

    // ------------------------------------------------------------ refresh

    /** Week containing now (or the next one). */
    fun currentWeekIndex(now: Long = System.currentTimeMillis()): Int {
        val ws = _weeks.value
        val i = ws.indexOfFirst { now in it }
        if (i >= 0) return i
        val next = ws.indexOfFirst { it.start > now }
        return if (next >= 0) next else (ws.size - 1).coerceAtLeast(0)
    }

    /**
     * Refreshes the services table, the week list, this week and next week, pinned events, then
     * re-checks alerts. [force] skips the 10-minute politeness window (pull-to-refresh).
     */
    suspend fun refresh(force: Boolean, extraWeek: WeekRange? = null) = withContext(Dispatchers.IO) {
        loadCache()
        coroutineScope {
            val a = async { refreshTable() }
            val b = async { refreshWeeks() }
            val c = async { refreshTeams() }
            a.await(); b.await(); c.await()
        }
        val ws = _weeks.value
        val i = currentWeekIndex()
        val targets = (listOfNotNull(ws.getOrNull(i), ws.getOrNull(i + 1), extraWeek)).distinctBy { it.key }
        coroutineScope { targets.map { async { refreshWeek(it, force) } }.awaitAll() }
        refreshPinnedEvents()
        checkAlerts()
    }

    suspend fun refreshWeek(w: WeekRange, force: Boolean) = withContext(Dispatchers.IO) {
        val old = _status.value[w.key]
        if (old?.loading == true) return@withContext
        val age = System.currentTimeMillis() - (old?.fetchedAt ?: 0)
        if (!force && age < 10 * 60_000L) return@withContext
        _status.update { it + (w.key to (old ?: FeedStatus()).copy(loading = true)) }
        val errors: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        val problems: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        val fresh = coroutineScope {
            sources.map { s ->
                async {
                    runCatching {
                        val r = if (s is EspnNfl && w.nfl != null) s.fetchWeek(w.nfl) else s.fetch(Instant.ofEpochMilli(w.start), Instant.ofEpochMilli(w.end))
                        problems += r.problems
                        val games = r.games.filter { it.start in w || (s is EspnNfl && w.nfl != null) }
                        write("week-${w.key}-${s.league.key}.json",
                            JSONObject().put("fetchedAt", System.currentTimeMillis())
                                .put("games", JSONArray().apply { games.forEach { put(it.toJson()) } }).toString())
                        stamp(s.league.label)
                        s.league to games
                    }.onFailure {
                        Log.w(tag, "${s.league} refresh failed", it)
                        errors += "${s.league.label}: ${it.message ?: it.javaClass.simpleName}"
                    }.getOrNull()
                }
            }.awaitAll()
        }
        val okLeagues = fresh.filterNotNull().toMap()
        _games.update { m ->
            val kept = m[w.key].orEmpty().filter { it.league !in okLeagues }
            m + (w.key to (kept + okLeagues.values.flatten()).sortedBy { it.start })
        }
        _status.update {
            it + (w.key to FeedStatus(
                fetchedAt = if (okLeagues.isNotEmpty()) System.currentTimeMillis() else (old?.fetchedAt ?: 0),
                error = errors.takeIf { e -> e.isNotEmpty() }?.joinToString("; "),
                loading = false,
            ))
        }
        if (problems.isNotEmpty() || errors.isNotEmpty()) diag { d -> d.copy(problems = (errors + problems + d.problems).distinct().take(50)) }
    }

    // ------------------------------------------------------------ live

    /**
     * Plays, stats, score and clock of one game. The new score also goes into every list the game
     * is in, so cards and the game page always agree. Throws when the feed can't be reached.
     */
    suspend fun refreshDetail(g: Game): GameDetail? = withContext(Dispatchers.IO) {
        val d = LiveSources.fetch(g) ?: return@withContext null
        _details.update { m -> (m - g.id).entries.toList().takeLast(4).associate { it.key to it.value } + (g.id to d) }
        fun merge(l: List<Game>) = if (l.any { it.id == g.id }) l.map { if (it.id == g.id) d.applyTo(it) else it } else l
        _games.update { m -> m.mapValues { merge(it.value) } }
        _pinnedEvents.update(::merge)
        _seasons.update { m -> m.mapValues { merge(it.value) } }
        d
    }

    /**
     * New scores for the games that may be live right now: one request per league that has any, and
     * none at all when nothing is on. Runs only while the app is on screen.
     */
    suspend fun refreshLiveScores() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val live = allGames().filter { LivePoll.maybeLive(it, now) }
        val fresh = coroutineScope {
            live.groupBy { it.league }.map { (lg, gs) ->
                async {
                    val src = sources.first { it.league == lg }
                    // A day early: feeds file evening games under the US date, which is the day before in UTC.
                    val from = Instant.ofEpochMilli(gs.minOf { it.start } - 86_400_000L)
                    runCatching { (if (src is EspnNfl) src.currentWeek() else src.fetch(from, Instant.ofEpochMilli(now + 3600_000L))).games }
                        .onFailure { Log.w(tag, "live $lg failed", it) }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().associateBy { it.id }
        }
        if (fresh.isEmpty()) return@withContext
        // A game that is open has a newer score than this request.
        val recent = _details.value.filterValues { System.currentTimeMillis() - it.fetchedAt < LivePoll.LIVE_MS * 2 }.keys
        fun merge(l: List<Game>) = l.map { old -> fresh[old.id]?.takeIf { old.id !in recent } ?: old }
        _games.update { m -> m.mapValues { merge(it.value) } }
        _pinnedEvents.update(::merge)
        val done = System.currentTimeMillis()
        val touched = _games.value.filterValues { gs -> gs.any { it.id in fresh } }.keys
        _status.update { m -> m.mapValues { (k, v) -> if (k in touched) v.copy(scoresAt = done) else v } }
    }

    private fun refreshTable() {
        runCatching {
            val txt = Http.get(TABLE_URL)
            val t = ServicesTable.parse(txt)
            // Keep whichever copy is newer: a fresh install can be ahead of GitHub.
            if (t.updated < _table.value.updated) return
            write("services.json", txt)
            _table.value = t
            diag { it.copy(tableSource = "downloaded, updated ${t.updated}") }
        }.onFailure { e -> diag { it.copy(problems = (listOf("Services table: ${e.message}") + it.problems).distinct().take(50)) } }
    }

    private fun refreshWeeks() {
        val f = File(dir, "weeks.json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 24 * 3600_000L && _weeks.value.any { it.nfl != null }) return
        runCatching {
            val txt = Http.get("https://site.api.espn.com/apis/site/v2/sports/football/nfl/scoreboard")
            val cal = nfl.parseCalendar(JSONObject(txt))
            if (cal.isNotEmpty()) {
                // Only the calendar is kept, not the whole scoreboard.
                val slim = JSONObject().put("leagues", JSONArray().put(JSONObject().put("calendar",
                    JSONObject(txt).getJSONArray("leagues").getJSONObject(0).getJSONArray("calendar"))))
                write("weeks.json", slim.toString())
                _weeks.value = buildWeeks(cal)
            }
        }.onFailure { Log.w(tag, "calendar failed", it) }
    }

    private fun refreshTeams() {
        val f = File(dir, "teams.json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 7 * 24 * 3600_000L
        if (!fresh || _teams.value.isEmpty() || _teams.value.none { it.league == League.MLB }) runCatching {
            val all = nfl.teams() + nhl.teams() + mlb.teams()
            if (all.isNotEmpty()) {
                write("teams.json", JSONArray().apply { all.forEach { put(it.toJson()) } }.toString())
                _teams.value = all
            }
        }.onFailure { Log.w(tag, "teams failed", it) }
        val meta = File(dir, "nhl-records.json")
        if (!meta.exists() || System.currentTimeMillis() - meta.lastModified() > 12 * 3600_000L) runCatching {
            val rec = nhl.fetchRecords()
            write("nhl-records.json", JSONObject(rec as Map<*, *>).toString())
        }.onFailure { Log.w(tag, "NHL records failed", it) }
        applyNhlMeta()
        // Upcoming UFC cards for search: the next ~90 days, at most once a day.
        val cards = File(dir, "cards.json")
        if (!cards.exists() || System.currentTimeMillis() - cards.lastModified() > 24 * 3600_000L) runCatching {
            val now = Instant.now()
            val from = now.minusSeconds(86_400); val to = now.plusSeconds(90L * 86_400)
            val all = ufc.fetch(from, to).games + runCatching { pfl.fetch(from, to).games }.getOrDefault(emptyList())
            write("cards.json", JSONArray().apply { all.sortedBy { it.start }.forEach { put(it.toJson()) } }.toString())
            _upcomingCards.value = all.sortedBy { it.start }
        }.onFailure { Log.w(tag, "UFC cards failed", it) }
    }

    private fun applyNhlMeta() {
        nhl.colors = _teams.value.filter { it.league == League.NHL }.associate { nhl.espnAbbrev(it.id) to (it.color to it.altColor) }
        mlb.colors = _teams.value.filter { it.league == League.MLB }.associate { mlb.espnAbbrev(it.id) to (it.color to it.altColor) }
        read("nhl-records.json")?.let { txt ->
            runCatching { val o = JSONObject(txt); nhl.records = o.keys().asSequence().associateWith { o.getString(it) } }
        }
    }

    /** Pinned single events (a UFC card) that fall outside the loaded weeks. */
    private suspend fun refreshPinnedEvents() {
        val pins = prefs.settings.value.pins.filter { it.kind == PinKind.EVENT }
        val inWeeks = _games.value.values.flatten().map { it.id }.toSet()
        val out = pins.filter { it.key !in inWeeks && it.start > System.currentTimeMillis() - 2 * 86_400_000L }
        val got = out.mapNotNull { p ->
            val src = sources.firstOrNull { p.key.startsWith(it.league.key + ":") } ?: return@mapNotNull null
            val day = Instant.ofEpochMilli(p.start)
            runCatching { src.fetch(day.minusSeconds(86_400), day.plusSeconds(2 * 86_400)).games.firstOrNull { it.id == p.key } }.getOrNull()
                ?: _pinnedEvents.value.firstOrNull { it.id == p.key }
        }
        _pinnedEvents.value = got
        write("pinned-events.json", JSONArray().apply { got.forEach { put(it.toJson()) } }.toString())
    }

    // ------------------------------------------------------------ queries

    fun allGames(): List<Game> = (_games.value.values.flatten() + _pinnedEvents.value + _upcomingCards.value).distinctBy { it.id }

    fun game(id: String): Game? = allGames().firstOrNull { it.id == id } ?: _seasons.value.values.flatten().firstOrNull { it.id == id }

    /**
     * The rest of the season for each league with a pinned team, from the cache (12 hours) or the
     * network. Downloads are league-wide, the same as browsing weeks: the pinned teams are picked
     * out on the phone. Returns the leagues that failed to load.
     */
    suspend fun refreshSeasons(force: Boolean = false, extra: List<String> = emptyList()): List<String> = withContext(Dispatchers.IO) {
        val keys = (prefs.settings.value.pins.filter { it.kind == PinKind.TEAM && !it.key.startsWith("league:") }.map { it.key } + extra).distinct()
        val leagues = keys.mapNotNull { League.of(it.substringBefore(":")) }.distinct()
        val failed = java.util.Collections.synchronizedList(mutableListOf<String>())
        val byLeague = coroutineScope {
            leagues.map { lg ->
                async {
                    val file = "season-${lg.key}.json"
                    val f = File(dir, file)
                    val cached = read(file)?.let { txt -> runCatching { JSONArray(txt).objects().mapNotNull { Game.fromJson(it) } }.getOrNull() }
                    if (!force && cached != null && System.currentTimeMillis() - f.lastModified() < 12 * 3600_000L) return@async lg to cached
                    runCatching {
                        val r = when (lg) {
                            League.NFL -> nfl.seasonRest(_weeks.value.mapNotNull { it.nfl })
                            League.NHL -> nhl.seasonRest()
                            League.MLB -> mlb.seasonRest()
                            else -> return@async null
                        }
                        write(file, JSONArray().apply { r.games.forEach { put(it.toJson()) } }.toString())
                        lg to r.games
                    }.onFailure { Log.w(tag, "season ${lg.label} failed", it); failed += lg.label }.getOrNull()
                        ?: cached?.let { lg to it }
                }
            }.awaitAll().filterNotNull().toMap()
        }
        _seasons.value = keys.associateWith { key ->
            val lg = League.of(key.substringBefore(":"))
            val team = key.substringAfter(":")
            byLeague[lg].orEmpty().filter { it.involves(team) }
        }
        failed.toList()
    }

    fun isPinnedGame(g: Game, s: Settings): Pin? =
        s.pinFor(g.id) ?: g.teamKeys().firstNotNullOfOrNull { s.pins.firstOrNull { p -> p.kind == PinKind.TEAM && p.key == it } }

    /** Upcoming games of pinned teams and events, soonest first. */
    fun pinnedUpcoming(s: Settings, now: Long = System.currentTimeMillis()): List<Pair<Game, Pin>> =
        allGames().filter { it.state != GameState.FINAL && it.start > now - 6 * 3600_000L }
            .mapNotNull { g -> isPinnedGame(g, s)?.let { g to it } }
            .sortedBy { it.first.start }

    // ------------------------------------------------------------ alerts

    /** Schedule-change check and reminder alarms. Runs after every refresh, in the app or in the background. */
    suspend fun checkAlerts() = alertLock.withLock {
        val s = prefs.settings.value
        val pinned = pinnedUpcoming(s).map { it.first }
        val stored = prefs.snapshots()
        if (s.scheduleChanged) {
            ChangeDetector.detect(pinned, stored).forEach { Alerts.notifyChange(context, it, _table.value, s) }
        }
        val now = System.currentTimeMillis()
        val keep = stored.filterValues { it.start > now - 3 * 86_400_000L }
        prefs.saveSnapshots(keep + pinned.associate { it.id to Snapshot.of(it) })
        Alerts.scheduleReminders(context, pinnedUpcoming(s), s, prefs)
        runCatching { com.serena.matchday.widget.Widgets.updateAll(context, this) }.onFailure { Log.w(tag, "widgets failed", it) }
    }

    /**
     * Test aid (debug builds, Diagnostics screen): makes the stored snapshot of the next pinned game
     * look as if it used to start 2 hours earlier on another network, then runs the check.
     */
    suspend fun simulateScheduleChange(): String = withContext(Dispatchers.IO) {
        val g = pinnedUpcoming(prefs.settings.value).firstOrNull()?.first ?: return@withContext "Pin a team or event with an upcoming game first."
        prefs.saveSnapshots(prefs.snapshots() + (g.id to Snapshot(g.start - 2 * 3600_000L, "Old Network")))
        checkAlerts()
        "Simulated a change for ${g.displayTitle()}."
    }

    // ------------------------------------------------------------ helpers

    private fun buildWeeks(cal: List<NflWeek>): List<WeekRange> {
        val zone = ZoneId.systemDefault()
        val fromCal = cal.sortedBy { it.start }.map {
            val kind = when (it.seasonType) { 1 -> "Preseason "; 3 -> ""; else -> "" }
            WeekRange("n${it.seasonType}-${it.week}-${Instant.ofEpochMilli(it.start).atOffset(ZoneOffset.UTC).toLocalDate().year}",
                (kind + it.label).trim(), it.start, it.end, it)
        }
        // Outside the NFL season: plain 7-day blocks (Wednesday to Tuesday), from 4 weeks back to 12 ahead.
        val now = System.currentTimeMillis()
        val lastEnd = fromCal.lastOrNull()?.end ?: 0L
        val blocks = mutableListOf<WeekRange>()
        var d = LocalDate.now(zone).minusWeeks(4)
        while (d.dayOfWeek != java.time.DayOfWeek.WEDNESDAY) d = d.minusDays(1)
        val stop = LocalDate.now(zone).plusWeeks(12)
        while (d.isBefore(stop)) {
            val s = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val e = d.plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            if (s >= lastEnd && fromCal.none { s < it.end && e > it.start }) {
                blocks += WeekRange("d$d", "Week of ${d.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)} ${d.dayOfMonth}", s, e)
            }
            d = d.plusDays(7)
        }
        val all = (fromCal + blocks).sortedBy { it.start }
        // Keep a window around now so the pager stays small.
        val i = all.indexOfFirst { now < it.end }.let { if (it < 0) all.size - 1 else it }
        return all.subList((i - 8).coerceAtLeast(0), (i + 14).coerceAtMost(all.size))
    }

    private fun loadBundledTable(): ServicesTable =
        context.assets.open("services.json").bufferedReader().use { ServicesTable.parse(it.readText()) }

    private fun read(name: String): String? = File(dir, name).takeIf { it.exists() }?.runCatching { readText() }?.getOrNull()

    private fun write(name: String, text: String) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        tmp.renameTo(File(dir, name))
    }

    private fun stamp(feed: String) = diag { it.copy(lastRefresh = it.lastRefresh + (feed to System.currentTimeMillis())) }

    private fun diag(f: (Diagnostics) -> Diagnostics) = _diag.update(f)

    companion object {
        const val TABLE_URL = "https://raw.githubusercontent.com/JPollack40/Matchday/main/data/services.json"
    }
}
