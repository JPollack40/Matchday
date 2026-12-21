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

    /**
     * The rest of the season, week by week: the same league-wide requests as swiping through weeks,
     * so nothing says which team you follow.
     */
    fun seasonRest(weeks: List<NflWeek>, now: Long = System.currentTimeMillis()): FeedResult {
        val rs = weeks.filter { it.end > now }.map { fetchWeek(it) }
        return FeedResult(rs.flatMap { it.games }.distinctBy { it.id }, rs.flatMap { it.problems })
    }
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
        var day = start.atOffset(ZoneOffset.UTC).toLocalDate()
        val last = end.atOffset(ZoneOffset.UTC).toLocalDate()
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

    /**
     * The rest of the season, a league-wide week at a time (following the feed's nextStartDate), so
     * nothing says which team you follow. At most 40 weeks.
     */
    fun seasonRest(): FeedResult {
        val games = mutableListOf<Game>()
        val problems = mutableListOf<String>()
        var day: String? = LocalDate.now(ZoneOffset.UTC).toString()
        var n = 0
        while (day != null && n++ < 40) {
            val j = JSONObject(Http.get("https://api-web.nhle.com/v1/schedule/$day"))
            val r = parse(j)
            games += r.games; problems += r.problems
            day = j.optStringOrNull("nextStartDate")?.takeIf { it > day!! }
        }
        return FeedResult(games.distinctBy { it.id }, problems)
    }

    /** ESPN's NHL team list gives colors and the names; ids are converted to NHL abbreviations. */
    fun teams(): List<Team> = espnTeams("hockey/nhl", League.NHL).map { it.copy(id = nhlAbbrev(it.id), abbrev = nhlAbbrev(it.abbrev)) }
}

// ---------------------------------------------------------------- UFC (ESPN)

class EspnUfc : EspnMma(League.UFC)

/** The PFL, from the same ESPN MMA feed as the UFC. */
class EspnPfl : EspnMma(League.PFL)

/** An MMA promotion on ESPN's feed (sports/mma/<league key>): one Game per fight card. */
open class EspnMma(final override val league: League) : ScheduleSource {
    override fun fetch(start: Instant, end: Instant): FeedResult {
        val url = "https://site.api.espn.com/apis/site/v2/sports/mma/${league.key}/scoreboard?dates=" +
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
                    id = "${league.key}:${e.getString("id")}",
                    league = league,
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
            }.onFailure { problems += "${league.label} event ${e.optString("id")}: ${it.message}" }.getOrNull()
        }
        return FeedResult(games, problems)
    }
}

// ---------------------------------------------------------------- MLB (statsapi.mlb.com)

/**
 * MLB's own schedule feed. Broadcasts come with name, type (TV, AM, FM), language, isNational and
 * homeAway. TV is used for coverage; English radio is kept as a fallback for games you can't watch.
 *
 * Many team networks carry a sponsor in the feed's name ("X.TV presented by ..."), and some of those
 * sponsors are sportsbooks or casinos. Sponsor suffixes are always cut, and a team's local TV is only
 * shown by name when the services table knows it ([knownName]); otherwise it's "<Team> local TV".
 * That way no betting brand reaches the screen from this feed.
 */
class MlbSource : ScheduleSource {
    override val league = League.MLB

    /** MLB abbreviation -> ESPN abbreviation, for team colors. */
    private val espnAlias = mapOf("AZ" to "ARI", "CWS" to "CHW")

    /** Filled by [Repository]: team colors from ESPN's list, and the table's display name for a feed name. */
    @Volatile var colors: Map<String, Pair<String?, String?>> = emptyMap()
    @Volatile var knownName: (String) -> String? = { null }

    fun espnAbbrev(mlb: String) = espnAlias[mlb] ?: mlb
    fun mlbAbbrev(espn: String) = espnAlias.entries.firstOrNull { it.value == espn }?.key ?: espn

    override fun fetch(start: Instant, end: Instant): FeedResult {
        // Dates are the ballpark's local date: ask for a day either side, then filter by start time.
        val from = start.atOffset(ZoneOffset.UTC).toLocalDate().minusDays(1)
        val to = end.atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1)
        val url = "https://statsapi.mlb.com/api/v1/schedule?sportId=1&startDate=$from&endDate=$to" +
            "&hydrate=broadcasts(all),team,linescore"
        val r = parse(JSONObject(Http.get(url)))
        return FeedResult(r.games.filter { it.start >= start.toEpochMilli() && it.start < end.toEpochMilli() }, r.problems)
    }

    fun parse(j: JSONObject): FeedResult {
        val problems = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val games = j.optJSONArray("dates").objects().flatMap { it.optJSONArray("games").objects() }.mapNotNull { g ->
            runCatching {
                if (g.optString("gameType") == "E") return@runCatching null // exhibitions
                val st = g.optJSONObject("status")
                val abstract = st?.optString("abstractGameState").orEmpty()
                val detailed = st?.optString("detailedState").orEmpty()
                val state = when {
                    detailed.contains("Postponed") || detailed.contains("Cancel") || detailed.contains("Suspended") -> GameState.POSTPONED
                    abstract == "Live" -> GameState.LIVE
                    abstract == "Final" -> GameState.FINAL
                    else -> GameState.SCHEDULED
                }
                val ls = g.optJSONObject("linescore")
                val innings = ls?.optInt("currentInning") ?: 0
                val text = when (state) {
                    GameState.FINAL -> if (innings > (ls?.optInt("scheduledInnings", 9) ?: 9)) "Final/$innings" else "Final"
                    GameState.LIVE -> ls?.optStringOrNull("currentInningOrdinal")?.let { o ->
                        "${ls.optStringOrNull("inningState") ?: ls.optString("inningHalf")} $o".trim()
                    } ?: "Live"
                    GameState.POSTPONED -> detailed.ifEmpty { "Postponed" }
                    GameState.SCHEDULED -> if (detailed == "Delayed Start" || detailed.startsWith("Delayed")) "Delayed" else ""
                }
                fun side(key: String): Side {
                    val o = g.getJSONObject("teams").getJSONObject(key)
                    val t = o.getJSONObject("team")
                    val ab = t.getString("abbreviation")
                    val c = colors[espnAbbrev(ab)]
                    val rec = o.optJSONObject("leagueRecord")?.let { r -> "${r.optInt("wins")}-${r.optInt("losses")}" }
                    return Side(
                        id = ab, abbrev = ab,
                        name = t.optString("name"),
                        shortName = t.optStringOrNull("teamName") ?: t.optStringOrNull("clubName") ?: ab,
                        logo = "https://www.mlbstatic.com/team-logos/team-cap-on-dark/${t.getInt("id")}.svg",
                        color = c?.first, altColor = c?.second,
                        record = rec,
                        score = if (state != GameState.SCHEDULED && o.has("score")) o.optInt("score").toString() else null,
                        winner = state == GameState.FINAL && o.optBoolean("isWinner"),
                    )
                }
                val home = side("home")
                val away = side("away")
                val tv = mutableListOf<Broadcast>()
                val radio = mutableListOf<Broadcast>()
                for (b in g.optJSONArray("broadcasts").objects()) {
                    if (b.optString("language", "en") != "en") continue
                    val raw = cleanName(b.optString("name"))
                    if (raw.isEmpty()) continue
                    val national = b.optBoolean("isNational")
                    val market = when {
                        national -> Market.NATIONAL
                        b.optString("homeAway") == "away" -> Market.AWAY
                        else -> Market.HOME
                    }
                    val team = if (market == Market.AWAY) away else home
                    when (b.optString("type")) {
                        "TV" -> tv += Broadcast(
                            if (national) (knownName(raw) ?: raw) else (knownName(raw) ?: "${team.shortName} local TV"),
                            market,
                        )
                        "AM", "FM" -> radio += Broadcast(raw, market)
                    }
                }
                Game(
                    id = "mlb:${g.get("gamePk")}",
                    league = League.MLB,
                    start = parseTime(g.optString("gameDate")) ?: error("no start"),
                    state = state, statusText = text,
                    home = home, away = away,
                    venue = g.optJSONObject("venue")?.optStringOrNull("name"),
                    broadcasts = tv.distinctBy { it.name.lowercase() to it.market },
                    fetchedAt = now,
                    radio = radio.distinctBy { it.name.lowercase() to it.market },
                )
            }.onFailure { problems += "MLB game ${g.opt("gamePk")}: ${it.message}" }.getOrNull()
        }
        if (j.optJSONArray("dates") == null) problems += "MLB: feed had no dates"
        return FeedResult(games, problems)
    }

    /**
     * The next ~10 months, league-wide, a month per request with only the fields Matchday reads
     * (about 25 KB a month compressed), so nothing says which team you follow. Stops at the first
     * empty month after the season.
     */
    fun seasonRest(): FeedResult {
        val fields = "dates,games,gamePk,gameType,gameDate,status,abstractGameState,detailedState,teams,home,away,team,id," +
            "name,abbreviation,teamName,clubName,leagueRecord,wins,losses,score,isWinner,venue,broadcasts,type,language,isNational,homeAway"
        val games = mutableListOf<Game>()
        val problems = mutableListOf<String>()
        var from = LocalDate.now(ZoneOffset.UTC)
        var seen = false
        for (i in 0 until 10) {
            val to = from.plusMonths(1)
            val r = parse(JSONObject(Http.get("https://statsapi.mlb.com/api/v1/schedule?sportId=1&startDate=$from&endDate=$to" +
                "&hydrate=broadcasts(all),team&fields=$fields")))
            games += r.games; problems += r.problems
            if (r.games.isEmpty() && seen) break
            if (r.games.isNotEmpty()) seen = true
            from = to.plusDays(1)
        }
        return FeedResult(games.distinctBy { it.id }, problems)
    }

    /** ESPN's MLB team list gives colors and names; ids are converted to MLB abbreviations. */
    fun teams(): List<Team> = espnTeams("baseball/mlb", League.MLB).map { it.copy(id = mlbAbbrev(it.id), abbrev = mlbAbbrev(it.abbrev)) }

    companion object {
        private val sponsor = Regex("(?i)[,\\s]*\\b(presented|powered|brought to you)\\s+by\\b.*$")

        /** Cuts a sponsor suffix: "Twins.TV Presented by X" -> "Twins.TV". */
        fun cleanName(s: String): String = s.replace(sponsor, "").trim().trimEnd(',', '-').trim()
    }
}
