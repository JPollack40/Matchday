package com.serena.matchday.data

import com.serena.matchday.model.Bout
import com.serena.matchday.model.Broadcast
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import com.serena.matchday.model.Market
import com.serena.matchday.model.Side
import com.serena.matchday.model.Team
import com.serena.matchday.model.objects
import com.serena.matchday.model.optStringOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The feeds are unofficial and undocumented. Every source sits behind this interface, parses
 * defensively (a missing field drops that game or field, never the whole list) and reports
 * problems as [FeedResult.problems] for the diagnostics screen.
 *
 * BETTING RULE: parsers never read odds, lines, "oddsPartners", "tickets" or anything similar,
 * so that data is never stored or shown.
 */
interface ScheduleSource {
    val league: League
    /** Games that start in [start, end). */
    fun fetch(start: Instant, end: Instant): FeedResult
}

data class FeedResult(val games: List<Game>, val problems: List<String> = emptyList())

object Http {
    private const val AGENT = "Matchday/1 (personal Android app)"

    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", AGENT)
        c.setRequestProperty("Accept", "application/json")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code for ${URL(url).host}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

private val espnDate: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

/** ESPN times look like "2026-12-20T18:00Z" (no seconds), which Instant.parse rejects before Java 19. */
internal fun parseTime(s: String?): Long? {
    if (s.isNullOrBlank()) return null
    return runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(s.replace("Z", ":00Z")).toEpochMilli() }.getOrNull()
}

private fun espnState(status: JSONObject?): GameState {
    val type = status?.optJSONObject("type")
    val name = type?.optString("name").orEmpty()
    return when {
        name.contains("POSTPONED") || name.contains("CANCELED") || name.contains("SUSPENDED") -> GameState.POSTPONED
        type?.optString("state") == "in" -> GameState.LIVE
        type?.optString("state") == "post" || type?.optBoolean("completed") == true -> GameState.FINAL
        else -> GameState.SCHEDULED
    }
}

/** geoBroadcasts has TV vs streaming and market; plain broadcasts is the fallback. */
private fun espnBroadcasts(comp: JSONObject): List<Broadcast> {
    val geo = comp.optJSONArray("geoBroadcasts").objects().mapNotNull { g ->
        val name = g.optJSONObject("media")?.optStringOrNull("shortName") ?: return@mapNotNull null
        if (g.optString("region", "us").lowercase() != "us") return@mapNotNull null
        val market = when (g.optJSONObject("market")?.optString("type")?.lowercase()) {
            "home" -> Market.HOME
            "away" -> Market.AWAY
            else -> Market.NATIONAL
        }
        Broadcast(name, market, g.optJSONObject("type")?.optString("shortName") == "Streaming")
    }
    if (geo.isNotEmpty()) return geo.distinctBy { it.name.lowercase() to it.market }
    return comp.optJSONArray("broadcasts").objects().flatMap { b ->
        val market = when (b.optString("market").lowercase()) { "home" -> Market.HOME; "away" -> Market.AWAY; else -> Market.NATIONAL }
        val names = b.optJSONArray("names")
        (0 until (names?.length() ?: 0)).mapNotNull { names?.optString(it)?.takeIf { s -> s.isNotBlank() } }
            .map { Broadcast(it, market) }
    }.distinctBy { it.name.lowercase() to it.market }
}

private fun venueText(v: JSONObject?): String? {
    v ?: return null
    val name = v.optStringOrNull("fullName") ?: return null
    val a = v.optJSONObject("address")
    val place = listOfNotNull(a?.optStringOrNull("city"), a?.optStringOrNull("state") ?: a?.optStringOrNull("country"))
    return if (place.isEmpty()) name else "$name, ${place.joinToString(", ")}"
}

private fun totalRecord(o: JSONObject): String? =
    o.optJSONArray("records").objects().firstOrNull { it.optString("type") == "total" || it.optString("name") == "overall" }
        ?.optStringOrNull("summary")

// ---------------------------------------------------------------- NFL (ESPN)

data class NflWeek(val seasonType: Int, val week: Int, val label: String, val start: Long, val end: Long)

class EspnNfl : ScheduleSource {
    override val league = League.NFL
    private val base = "https://site.api.espn.com/apis/site/v2/sports/football/nfl/scoreboard"

    /** The season calendar, for week navigation. */
    fun weeks(): List<NflWeek> {
        val j = JSONObject(Http.get(base))
        return parseCalendar(j)
    }

    fun parseCalendar(j: JSONObject): List<NflWeek> =
        j.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("calendar").objects().flatMap { section ->
            val type = section.optString("value").toIntOrNull() ?: return@flatMap emptyList()
            if (type !in 1..3) return@flatMap emptyList()
            section.optJSONArray("entries").objects().mapNotNull { e ->
                NflWeek(
                    type, e.optString("value").toIntOrNull() ?: return@mapNotNull null,
                    e.optString("label"),
                    parseTime(e.optString("startDate")) ?: return@mapNotNull null,
                    parseTime(e.optString("endDate")) ?: return@mapNotNull null,
                )
            }
        }

    fun fetchWeek(w: NflWeek): FeedResult =
        parse(JSONObject(Http.get("$base?seasontype=${w.seasonType}&week=${w.week}")))

    override fun fetch(start: Instant, end: Instant): FeedResult =
        parse(JSONObject(Http.get("$base?dates=${espnDate.format(start)}-${espnDate.format(end.minusSeconds(1))}"))).let { r ->
            r.copy(games = r.games.filter { it.start >= start.toEpochMilli() && it.start < end.toEpochMilli() })
        }

    fun parse(j: JSONObject): FeedResult {
        val problems = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val games = j.optJSONArray("events").objects().mapNotNull { e ->
            runCatching {
                val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: error("no competition")
                val sides = comp.optJSONArray("competitors").objects()
                fun side(ha: String): Side {
                    val c = sides.first { it.optString("homeAway") == ha }
                    val t = c.getJSONObject("team")
                    return Side(
                        id = t.getString("abbreviation"),
                        abbrev = t.getString("abbreviation"),
                        name = t.optString("displayName"),
                        shortName = t.optString("shortDisplayName", t.optString("name")),
                        logo = t.optStringOrNull("logo"),
                        color = t.optStringOrNull("color"),
                        altColor = t.optStringOrNull("alternateColor"),
                        record = totalRecord(c),
                        score = c.optStringOrNull("score"),
                        winner = c.optBoolean("winner"),
                    )
                }
                val status = e.optJSONObject("status") ?: comp.optJSONObject("status")
                val state = espnState(status)
                Game(
                    id = "nfl:${e.getString("id")}",
                    league = League.NFL,
                    start = parseTime(e.optString("date")) ?: error("no date"),
                    state = state,
                    statusText = status?.optJSONObject("type")?.optString("shortDetail").orEmpty(),
                    home = side("home"),
                    away = side("away"),
                    venue = venueText(comp.optJSONObject("venue")),
                    broadcasts = espnBroadcasts(comp),
                    fetchedAt = now,
                )
            }.onFailure { problems += "NFL event ${e.optString("id")}: ${it.message}" }.getOrNull()
        }
        if (j.optJSONArray("events") == null) problems += "NFL: feed had no events list"
        return FeedResult(games, problems)
    }

    fun teams(): List<Team> = espnTeams("football/nfl", League.NFL)
}

internal fun espnTeams(path: String, league: League): List<Team> {
    val j = JSONObject(Http.get("https://site.api.espn.com/apis/site/v2/sports/$path/teams"))
    return j.optJSONArray("sports")?.optJSONObject(0)?.optJSONArray("leagues")?.optJSONObject(0)
        ?.optJSONArray("teams").objects().mapNotNull { it.optJSONObject("team") }.map { t ->
            Team(
                league, t.getString("abbreviation"), t.getString("abbreviation"), t.optString("displayName"),
                t.optJSONArray("logos").objects().firstOrNull()?.optStringOrNull("href"),
                t.optStringOrNull("color"), t.optStringOrNull("alternateColor"),
            )
        }
}

// ---------------------------------------------------------------- NHL (api-web.nhle.com)

class NhlSource : ScheduleSource {
    override val league = League.NHL

    /** NHL abbreviation -> ESPN abbreviation, for team colors. */
    private val espnAlias = mapOf("LAK" to "LA", "NJD" to "NJ", "SJS" to "SJ", "TBL" to "TB", "UTA" to "UTAH")

    /** Filled by [Repository] from ESPN's team list and the NHL standings (both cached). */
    @Volatile var colors: Map<String, Pair<String?, String?>> = emptyMap()
    @Volatile var records: Map<String, String> = emptyMap()

    fun espnAbbrev(nhl: String) = espnAlias[nhl] ?: nhl
    fun nhlAbbrev(espn: String) = espnAlias.entries.firstOrNull { it.value == espn }?.key ?: espn

    override fun fetch(start: Instant, end: Instant): FeedResult {
        val problems = mutableListOf<String>()
        val games = mutableListOf<Game>()
        // One call returns 7 days starting at the date.
        var day = LocalDate.ofInstant(start, ZoneOffset.UTC)
        val last = LocalDate.ofInstant(end, ZoneOffset.UTC)
        while (!day.isAfter(last)) {
            val r = parse(JSONObject(Http.get("https://api-web.nhle.com/v1/schedule/$day")))
            games += r.games
            problems += r.problems
            day = day.plusDays(7)
        }
        return FeedResult(
            games.distinctBy { it.id }.filter { it.start >= start.toEpochMilli() && it.start < end.toEpochMilli() },
            problems,
        )
    }

    fun parse(j: JSONObject): FeedResult {
        val problems = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val games = j.optJSONArray("gameWeek").objects().flatMap { it.optJSONArray("games").objects() }.mapNotNull { g ->
            runCatching {
                val schedule = g.optString("gameScheduleState")
                val gs = g.optString("gameState")
                val state = when {
                    schedule == "PPD" || schedule == "CNCL" || schedule == "SUSP" -> GameState.POSTPONED
                    gs == "LIVE" || gs == "CRIT" -> GameState.LIVE
                    gs == "FINAL" || gs == "OFF" -> GameState.FINAL
                    else -> GameState.SCHEDULED
                }
                val period = g.optJSONObject("periodDescriptor")
                val outcome = g.optJSONObject("gameOutcome")?.optString("lastPeriodType")
                val text = when (state) {
                    GameState.FINAL -> if (outcome == "OT" || outcome == "SO") "Final/$outcome" else "Final"
                    GameState.LIVE -> period?.optInt("number")?.takeIf { it > 0 }?.let { p ->
                        if (period.optString("periodType") == "OT") "OT" else "Period $p"
                    } ?: "Live"
                    GameState.POSTPONED -> if (schedule == "CNCL") "Canceled" else "Postponed"
                    GameState.SCHEDULED -> ""
                }
                fun side(key: String): Side {
                    val t = g.getJSONObject(key)
                    val ab = t.getString("abbrev")
                    val place = t.optJSONObject("placeName")?.optString("default").orEmpty()
                    val common = t.optJSONObject("commonName")?.optString("default").orEmpty()
                    val c = colors[espnAbbrev(ab)]
                    return Side(
                        id = ab, abbrev = ab,
                        name = "$place $common".trim(),
                        shortName = common.ifEmpty { ab },
                        logo = t.optStringOrNull("darkLogo") ?: t.optStringOrNull("logo"),
                        color = c?.first, altColor = c?.second,
                        record = records[ab],
                        score = if (t.has("score")) t.optInt("score").toString() else null,
                    )
                }
                var home = side("homeTeam")
                var away = side("awayTeam")
                if (state == GameState.FINAL) {
                    val h = home.score?.toIntOrNull() ?: 0
                    val a = away.score?.toIntOrNull() ?: 0
                    home = home.copy(winner = h > a); away = away.copy(winner = a > h)
                }
                // US broadcasts only, for now (the services table is US-only).
                val bc = g.optJSONArray("tvBroadcasts").objects()
                    .filter { it.optString("countryCode", "US") == "US" }
                    .mapNotNull { b ->
                        val name = b.optStringOrNull("network") ?: return@mapNotNull null
                        val m = when (b.optString("market")) { "H" -> Market.HOME; "A" -> Market.AWAY; else -> Market.NATIONAL }
                        Broadcast(name.trim(), m)
                    }.distinctBy { it.name.lowercase() to it.market }
                Game(
                    id = "nhl:${g.get("id")}",
                    league = League.NHL,
                    start = parseTime(g.optString("startTimeUTC")) ?: error("no start"),
                    state = state, statusText = text,
                    home = home, away = away,
                    venue = g.optJSONObject("venue")?.optStringOrNull("default"),
                    broadcasts = bc,
                    fetchedAt = now,
                )
            }.onFailure { problems += "NHL game ${g.opt("id")}: ${it.message}" }.getOrNull()
        }
        if (j.optJSONArray("gameWeek") == null) problems += "NHL: feed had no gameWeek"
        return FeedResult(games, problems)
    }

    /** Team abbreviation -> "W-L-OT". */
    fun fetchRecords(): Map<String, String> {
        val j = JSONObject(Http.get("https://api-web.nhle.com/v1/standings/now"))
        return j.optJSONArray("standings").objects().mapNotNull { t ->
            val ab = t.optJSONObject("teamAbbrev")?.optStringOrNull("default") ?: return@mapNotNull null
            ab to "${t.optInt("wins")}-${t.optInt("losses")}-${t.optInt("otLosses")}"
        }.toMap()
    }

    /** ESPN's NHL team list gives colors and the names; ids are converted to NHL abbreviations. */
    fun teams(): List<Team> = espnTeams("hockey/nhl", League.NHL).map { it.copy(id = nhlAbbrev(it.id), abbrev = nhlAbbrev(it.abbrev)) }
}

// ---------------------------------------------------------------- UFC (ESPN)

class EspnUfc : ScheduleSource {
    override val league = League.UFC

    override fun fetch(start: Instant, end: Instant): FeedResult {
        val url = "https://site.api.espn.com/apis/site/v2/sports/mma/ufc/scoreboard?dates=" +
            "${espnDate.format(start)}-${espnDate.format(end.minusSeconds(1))}"
        return parse(JSONObject(Http.get(url)))
    }

    fun parse(j: JSONObject): FeedResult {
        val problems = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val games = j.optJSONArray("events").objects().mapNotNull { e ->
            runCatching {
                val bouts = e.optJSONArray("competitions").objects().mapIndexedNotNull { i, b ->
                    val cs = b.optJSONArray("competitors").objects()
                    if (cs.size < 2) return@mapIndexedNotNull null
                    fun fighter(c: JSONObject): Side {
                        val a = c.optJSONObject("athlete")
                        val name = a?.optString("displayName").orEmpty().ifEmpty { "TBA" }
                        return Side(
                            id = c.optString("id"), abbrev = a?.optString("shortName").orEmpty().ifEmpty { name },
                            name = name, shortName = a?.optString("shortName").orEmpty().ifEmpty { name },
                            logo = a?.optJSONObject("flag")?.optStringOrNull("href"),
                            record = totalRecord(c), winner = c.optBoolean("winner"),
                        )
                    }
                    // Fighter order in the feed: 1 is listed first.
                    val sorted = cs.sortedBy { it.optInt("order", 0) }
                    val st = b.optJSONObject("status")
                    val state = espnState(st)
                    val result = if (state == GameState.FINAL && st != null) {
                        val p = st.optInt("period"); val clk = st.optString("displayClock")
                        if (p > 0) "R$p $clk" else "Final"
                    } else null
                    Bout(
                        order = i,
                        start = parseTime(b.optString("date")) ?: parseTime(e.optString("date")) ?: 0L,
                        weightClass = b.optJSONObject("type")?.optString("abbreviation").orEmpty(),
                        a = fighter(sorted[0]), b = fighter(sorted[1]),
                        state = state, result = result,
                    )
                }
                if (bouts.isEmpty()) error("no bouts")
                val comps = e.optJSONArray("competitions").objects()
                val bc = comps.flatMap { espnBroadcasts(it) }.distinctBy { it.name.lowercase() }
                val main = bouts.last()
                val states = bouts.map { it.state }
                val state = when {
                    states.all { it == GameState.FINAL } -> GameState.FINAL
                    states.any { it == GameState.LIVE } || (states.any { it == GameState.FINAL }) -> GameState.LIVE
                    states.all { it == GameState.POSTPONED } -> GameState.POSTPONED
                    else -> GameState.SCHEDULED
                }
                Game(
                    id = "ufc:${e.getString("id")}",
                    league = League.UFC,
                    start = bouts.minOf { it.start },
                    state = state,
                    statusText = when (state) { GameState.FINAL -> "Final"; GameState.LIVE -> "Live"; else -> "" },
                    home = main.a.copy(score = null), away = main.b.copy(score = null),
                    venue = venueText(comps.firstOrNull()?.optJSONObject("venue")),
                    broadcasts = bc,
                    title = e.optString("name"),
                    bouts = bouts,
                    fetchedAt = now,
                )
            }.onFailure { problems += "UFC event ${e.optString("id")}: ${it.message}" }.getOrNull()
        }
        return FeedResult(games, problems)
    }
}
