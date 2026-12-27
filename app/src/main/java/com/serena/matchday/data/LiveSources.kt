package com.serena.matchday.data

import com.serena.matchday.model.Game
import com.serena.matchday.model.GameDetail
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import com.serena.matchday.model.Play
import com.serena.matchday.model.PlayerRow
import com.serena.matchday.model.StatRow
import com.serena.matchday.model.StatTable
import com.serena.matchday.model.objects
import com.serena.matchday.model.optStringOrNull
import com.serena.matchday.model.strings
import org.json.JSONObject

/**
 * Plays and stats for one game, from the same feeds as the schedule.
 *
 * BETTING RULE: these feeds also carry odds, spreads and win probability (ESPN's "pickcenter",
 * "odds", "againstTheSpread", "winprobability"). The parsers never read them.
 */
object LiveSources {
    /** Fight cards have no play log; their bouts update with the list. */
    fun supports(l: League) = !l.isFight

    fun fetch(g: Game): GameDetail? {
        val id = g.id.substringAfter(":")
        return when (g.league) {
            League.NFL -> parseNfl(JSONObject(Http.get("https://site.api.espn.com/apis/site/v2/sports/football/nfl/summary?event=$id")))
            League.NHL -> {
                val base = "https://api-web.nhle.com/v1/gamecenter/$id"
                val pbp = JSONObject(Http.get("$base/play-by-play"))
                // Stats are extra: the plays still show if one of these fails.
                fun extra(path: String) = runCatching { JSONObject(Http.get("$base/$path")) }.getOrNull()
                parseNhl(pbp, extra("boxscore"), extra("right-rail"))
            }
            League.MLB -> parseMlb(JSONObject(Http.get("https://statsapi.mlb.com/api/v1.1/game/$id/feed/live?fields=$MLB_FIELDS")))
            else -> null
        }
    }

    // ------------------------------------------------------------ NFL (ESPN)

    fun parseNfl(j: JSONObject): GameDetail {
        val comp = j.getJSONObject("header").getJSONArray("competitions").getJSONObject(0)
        val status = comp.optJSONObject("status")
        val state = espnState(status)
        val sides = comp.optJSONArray("competitors").objects()
        fun of(ha: String) = sides.firstOrNull { it.optString("homeAway") == ha }

        val drives = j.optJSONObject("drives")
        val all = drives?.optJSONArray("previous").objects() + listOfNotNull(drives?.optJSONObject("current"))
        // The current drive is also the last of "previous", so plays are de-duplicated by id.
        val raw = all.flatMap { d ->
            val team = d.optJSONObject("team")?.optStringOrNull("abbreviation")
            d.optJSONArray("plays").objects().map { it to team }
        }.associateBy { it.first.optString("id") }.values.toList()
        val plays = raw.mapNotNull { (p, team) ->
            val text = p.optStringOrNull("text")?.trim() ?: p.optJSONObject("type")?.optStringOrNull("text") ?: return@mapNotNull null
            val q = p.optJSONObject("period")?.optInt("number") ?: 0
            val down = p.optJSONObject("start")?.optStringOrNull("downDistanceText")
            Play(
                id = p.optString("id"),
                period = when { q > 5 -> "${q - 4}OT"; q == 5 -> "OT"; q > 0 -> "Q$q"; else -> "" },
                clock = p.optJSONObject("clock")?.optString("displayValue").orEmpty(),
                text = if (down != null) "$down: $text" else text,
                team = team,
                away = p.optStringOrNull("awayScore"), home = p.optStringOrNull("homeScore"),
                scoring = p.optBoolean("scoringPlay"),
            )
        }
        val inPlay = status?.optJSONObject("type")?.optString("name") == "STATUS_IN_PROGRESS"
        val situation = if (state == GameState.LIVE && inPlay) {
            val down = raw.lastOrNull()?.first?.optJSONObject("end")?.optStringOrNull("downDistanceText")
            val ball = sides.firstOrNull { it.optBoolean("possession") }?.optJSONObject("team")?.optStringOrNull("abbreviation")?.let { "$it ball" }
            listOfNotNull(down, ball).joinToString(" · ").ifEmpty { null }
        } else null

        val box = j.optJSONObject("boxscore")
        val teams = box?.optJSONArray("teams").objects()
        val awayStats = teams.firstOrNull { it.optString("homeAway") == "away" }?.optJSONArray("statistics").objects()
        val homeStats = teams.firstOrNull { it.optString("homeAway") == "home" }?.optJSONArray("statistics").objects()
            .associate { it.optString("name") to it.optString("displayValue").trim() }
        val teamStats = awayStats.mapNotNull { s ->
            val label = s.optStringOrNull("label") ?: return@mapNotNull null
            StatRow(label, s.optString("displayValue").trim(), homeStats[s.optString("name")] ?: return@mapNotNull null)
        }.distinctBy { it.label }
        fun players(ha: String): List<StatTable> {
            val ab = of(ha)?.optJSONObject("team")?.optString("abbreviation") ?: return emptyList()
            val t = box?.optJSONArray("players").objects().firstOrNull { it.optJSONObject("team")?.optString("abbreviation") == ab }
            return t?.optJSONArray("statistics").objects().mapNotNull { s ->
                val cols = s.optJSONArray("labels").strings()
                val rows = s.optJSONArray("athletes").objects().mapNotNull { a ->
                    val name = a.optJSONObject("athlete")?.optStringOrNull("displayName") ?: return@mapNotNull null
                    PlayerRow(name, a.optJSONArray("stats").strings()).takeIf { it.values.size == cols.size }
                }
                if (rows.isEmpty()) null else StatTable(NFL_TITLES[s.optString("name")] ?: s.optString("name").replaceFirstChar { it.uppercase() }, cols, rows)
            }
        }
        return GameDetail(
            state, status?.optJSONObject("type")?.optString("shortDetail").orEmpty(),
            of("away")?.optStringOrNull("score"), of("home")?.optStringOrNull("score"),
            situation, plays.reversed(), teamStats, players("away"), players("home"), System.currentTimeMillis(),
        )
    }

    private val NFL_TITLES = mapOf(
        "defensive" to "Defense", "kickReturns" to "Kick returns", "puntReturns" to "Punt returns",
    )

    // ------------------------------------------------------------ NHL

    fun parseNhl(pbp: JSONObject, box: JSONObject?, rail: JSONObject?): GameDetail {
        val state = nhlState(pbp)
        val awayId = pbp.optJSONObject("awayTeam")?.optInt("id")
        val teamAb = listOf("awayTeam", "homeTeam").mapNotNull { pbp.optJSONObject(it) }.associate { it.optInt("id") to it.optString("abbrev") }
        val names = pbp.optJSONArray("rosterSpots").objects().associate { r ->
            r.optInt("playerId") to listOf("firstName", "lastName").mapNotNull { r.optJSONObject(it)?.optStringOrNull("default") }.joinToString(" ")
        }
        var away = 0
        var home = 0
        val plays = pbp.optJSONArray("plays").objects().sortedBy { it.optInt("sortOrder") }.mapNotNull { p ->
            val d = p.optJSONObject("details") ?: JSONObject()
            val period = p.optJSONObject("periodDescriptor")
            val key = p.optString("typeDescKey")
            val shootout = period?.optString("periodType") == "SO"
            if (key == "goal" && !shootout) {
                away = d.optInt("awayScore", away); home = d.optInt("homeScore", home)
            }
            Play(
                id = p.optString("eventId"),
                period = nhlPeriod(period),
                clock = p.optString("timeRemaining"),
                text = nhlText(key, d) { names[d.optInt(it)]?.takeIf { n -> n.isNotBlank() } } ?: return@mapNotNull null,
                team = teamAb[d.optInt("eventOwnerTeamId")],
                away = away.toString(), home = home.toString(),
                scoring = key == "goal",
            )
        }
        val clock = pbp.optJSONObject("clock")
        val period = nhlPeriod(pbp.optJSONObject("periodDescriptor"))
        val text = when (state) {
            GameState.FINAL -> nhlFinal(pbp)
            GameState.LIVE -> if (clock?.optBoolean("inIntermission") == true) "End of $period"
                else listOfNotNull(clock?.optStringOrNull("timeRemaining"), period.ifEmpty { null }).joinToString(" - ").ifEmpty { "Live" }
            else -> ""
        }
        val teamStats = rail?.optJSONArray("teamGameStats").objects().mapNotNull { s ->
            val cat = s.optString("category")
            val label = NHL_TEAM[cat] ?: return@mapNotNull null
            fun v(k: String) = if (cat == "faceoffWinningPctg") "${Math.round(s.optDouble(k, 0.0) * 100)}%" else s.optString(k)
            StatRow(label, v("awayValue"), v("homeValue"))
        }
        val by = box?.optJSONObject("playerByGameStats")
        return GameDetail(
            state, text,
            pbp.optJSONObject("awayTeam")?.optStringOrNull("score"), pbp.optJSONObject("homeTeam")?.optStringOrNull("score"),
            null, plays.reversed(), teamStats,
            nhlPlayers(by?.optJSONObject("awayTeam")), nhlPlayers(by?.optJSONObject("homeTeam")), System.currentTimeMillis(),
        ).also { check(awayId != null) { "NHL game has no teams" } }
    }

    private val NHL_TEAM = mapOf(
        "sog" to "Shots on goal", "faceoffWinningPctg" to "Faceoffs won", "powerPlay" to "Power play", "pim" to "Penalty minutes",
        "hits" to "Hits", "blockedShots" to "Blocked shots", "giveaways" to "Giveaways", "takeaways" to "Takeaways",
    )

    private fun nhlPlayers(t: JSONObject?): List<StatTable> {
        t ?: return emptyList()
        fun table(title: String, key: String, cols: List<Pair<String, String>>, keep: (JSONObject) -> Boolean = { true }): StatTable? {
            val rows = t.optJSONArray(key).objects().filter(keep).map { p ->
                PlayerRow(p.optJSONObject("name")?.optString("default").orEmpty(), cols.map { p.optString(it.second, "-") })
            }
            return if (rows.isEmpty()) null else StatTable(title, cols.map { it.first }, rows)
        }
        val skater = listOf("G" to "goals", "A" to "assists", "P" to "points", "+/-" to "plusMinus", "SOG" to "sog",
            "HIT" to "hits", "BLK" to "blockedShots", "PIM" to "pim", "TOI" to "toi")
        return listOfNotNull(
            table("Forwards", "forwards", skater), table("Defense", "defense", skater),
            table("Goalies", "goalies", listOf("SV" to "saves", "SA" to "shotsAgainst", "GA" to "goalsAgainst", "TOI" to "toi")) {
                it.optString("toi", "00:00") != "00:00"
            },
        )
    }

    private fun nhlText(key: String, d: JSONObject, who: (String) -> String?): String? {
        fun plain(s: String?) = s?.replace('-', ' ')
        val shot = d.optStringOrNull("shotType")?.let { " ($it)" }.orEmpty()
        fun by(k: String) = who(k)?.let { " by $it" }.orEmpty()
        return when (key) {
            "goal" -> {
                val assists = listOfNotNull(who("assist1PlayerId"), who("assist2PlayerId"))
                "GOAL" + by("scoringPlayerId") + shot + if (assists.isEmpty()) "" else ". Assists: ${assists.joinToString(", ")}"
            }
            "shot-on-goal" -> "Shot on goal" + by("shootingPlayerId") + shot
            "missed-shot" -> "Missed shot" + by("shootingPlayerId") + shot
            "blocked-shot" -> "Shot" + by("shootingPlayerId") + " blocked" + by("blockingPlayerId")
            "faceoff" -> "Faceoff won" + by("winningPlayerId") + who("losingPlayerId")?.let { " over $it" }.orEmpty()
            "hit" -> "Hit" + by("hittingPlayerId") + who("hitteePlayerId")?.let { " on $it" }.orEmpty()
            "giveaway" -> "Giveaway" + by("playerId")
            "takeaway" -> "Takeaway" + by("playerId")
            "penalty" -> "Penalty" + (who("committedByPlayerId") ?: who("servedByPlayerId"))?.let { " on $it" }.orEmpty() +
                d.optStringOrNull("descKey")?.let { ": ${plain(it)}" }.orEmpty() +
                (d.optInt("duration").takeIf { it > 0 }?.let { ", $it min" } ?: "")
            "stoppage" -> "Stoppage" + d.optStringOrNull("reason")?.let { ": ${plain(it)}" }.orEmpty()
            "period-start" -> "Start of period"
            "period-end" -> "End of period"
            "game-end" -> "End of game"
            "" -> null
            else -> plain(key)?.replaceFirstChar { it.uppercase() }
        }
    }

    // ------------------------------------------------------------ MLB

    /** Only what is read below: about 7 KB per update compressed, instead of the full 800 KB feed. */
    private const val MLB_FIELDS = "gameData,status,abstractGameState,detailedState,liveData,plays,allPlays,result,description,awayScore," +
        "homeScore,about,atBatIndex,halfInning,inning,isComplete,isScoringPlay,linescore,currentInning,currentInningOrdinal,inningState," +
        "scheduledInnings,balls,strikes,outs,offense,batter,fullName,boxscore,teams,away,home,runs,hits,errors,teamStats,batting,pitching," +
        "batters,pitchers,players,person,stats,atBats,rbi,baseOnBalls,strikeOuts,homeRuns,leftOnBase,inningsPitched,earnedRuns,numberOfPitches,stolenBases"

    fun parseMlb(j: JSONObject): GameDetail {
        val live = j.getJSONObject("liveData")
        val st = j.optJSONObject("gameData")?.optJSONObject("status")
        val state = mlbState(st)
        val ls = live.optJSONObject("linescore")
        val plays = live.optJSONObject("plays")?.optJSONArray("allPlays").objects().mapNotNull { p ->
            val about = p.optJSONObject("about") ?: return@mapNotNull null
            val r = p.optJSONObject("result")
            val text = r?.optStringOrNull("description")?.trim() ?: return@mapNotNull null
            val top = about.optString("halfInning") == "top"
            Play(
                id = about.optString("atBatIndex"), period = "${if (top) "Top" else "Bot"} ${about.optInt("inning")}", clock = "",
                text = text, team = if (top) "away" else "home",
                away = r.optStringOrNull("awayScore"), home = r.optStringOrNull("homeScore"), scoring = about.optBoolean("isScoringPlay"),
            )
        }
        val box = live.optJSONObject("boxscore")?.optJSONObject("teams")
        fun team(ha: String) = box?.optJSONObject(ha)
        fun runs(ha: String) = ls?.optJSONObject("teams")?.optJSONObject(ha)
        fun stat(ha: String, group: String, key: String) = team(ha)?.optJSONObject("teamStats")?.optJSONObject(group)?.optStringOrNull(key)
        val teamStats = listOf(
            Triple("Hits", "batting", "hits"), Triple("Home runs", "batting", "homeRuns"), Triple("Walks", "batting", "baseOnBalls"),
            Triple("Strikeouts (batting)", "batting", "strikeOuts"), Triple("Stolen bases", "batting", "stolenBases"),
        ).mapNotNull { (l, g, k) -> StatRow(l, stat("away", g, k) ?: return@mapNotNull null, stat("home", g, k) ?: return@mapNotNull null) } +
            listOf("Errors" to "errors", "Left on base" to "leftOnBase").mapNotNull { (l, k) ->
                StatRow(l, runs("away")?.optStringOrNull(k) ?: return@mapNotNull null, runs("home")?.optStringOrNull(k) ?: return@mapNotNull null)
            }
        fun players(ha: String): List<StatTable> {
            val t = team(ha) ?: return emptyList()
            fun table(title: String, ids: String, group: String, cols: List<Pair<String, String>>): StatTable? {
                val rows = t.optJSONArray(ids).strings().mapNotNull { id ->
                    val p = t.optJSONObject("players")?.optJSONObject("ID$id") ?: return@mapNotNull null
                    val s = p.optJSONObject("stats")?.optJSONObject(group)?.takeIf { it.length() > 0 } ?: return@mapNotNull null
                    PlayerRow(p.optJSONObject("person")?.optString("fullName").orEmpty(), cols.map { s.optString(it.second, "-") })
                }
                return if (rows.isEmpty()) null else StatTable(title, cols.map { it.first }, rows)
            }
            return listOfNotNull(
                table("Batting", "batters", "batting", listOf("AB" to "atBats", "R" to "runs", "H" to "hits", "RBI" to "rbi",
                    "HR" to "homeRuns", "BB" to "baseOnBalls", "SO" to "strikeOuts")),
                table("Pitching", "pitchers", "pitching", listOf("IP" to "inningsPitched", "H" to "hits", "R" to "runs", "ER" to "earnedRuns",
                    "BB" to "baseOnBalls", "SO" to "strikeOuts", "P" to "numberOfPitches")),
            )
        }
        val half = ls?.optString("inningState").orEmpty()
        val situation = if (state == GameState.LIVE && ls != null && (half == "Top" || half == "Bottom")) {
            val outs = ls.optInt("outs")
            listOfNotNull(
                "${ls.optInt("balls")}-${ls.optInt("strikes")}, $outs ${if (outs == 1) "out" else "outs"}",
                ls.optJSONObject("offense")?.optJSONObject("batter")?.optStringOrNull("fullName")?.let { "$it batting" },
            ).joinToString(" · ")
        } else null
        return GameDetail(
            state, mlbText(state, st?.optString("detailedState").orEmpty(), ls),
            runs("away")?.optStringOrNull("runs"), runs("home")?.optStringOrNull("runs"),
            situation, plays.reversed(), teamStats, players("away"), players("home"), System.currentTimeMillis(),
        )
    }
}

// ---------------------------------------------------------------- shared with the schedule parsers

internal fun nhlState(g: JSONObject): GameState {
    val schedule = g.optString("gameScheduleState")
    val gs = g.optString("gameState")
    return when {
        schedule == "PPD" || schedule == "CNCL" || schedule == "SUSP" -> GameState.POSTPONED
        gs == "LIVE" || gs == "CRIT" -> GameState.LIVE
        gs == "FINAL" || gs == "OFF" -> GameState.FINAL
        else -> GameState.SCHEDULED
    }
}

internal fun nhlFinal(g: JSONObject): String =
    g.optJSONObject("gameOutcome")?.optString("lastPeriodType").let { if (it == "OT" || it == "SO") "Final/$it" else "Final" }

private fun nhlPeriod(p: JSONObject?): String = when {
    p == null -> ""
    p.optString("periodType") == "OT" -> "OT"
    p.optString("periodType") == "SO" -> "SO"
    else -> when (val n = p.optInt("number")) { 0 -> ""; 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "P$n" }
}

internal fun mlbState(st: JSONObject?): GameState {
    val abstract = st?.optString("abstractGameState").orEmpty()
    val detailed = st?.optString("detailedState").orEmpty()
    return when {
        detailed.contains("Postponed") || detailed.contains("Cancel") || detailed.contains("Suspended") -> GameState.POSTPONED
        abstract == "Live" -> GameState.LIVE
        abstract == "Final" -> GameState.FINAL
        else -> GameState.SCHEDULED
    }
}

internal fun mlbText(state: GameState, detailed: String, ls: JSONObject?): String {
    val innings = ls?.optInt("currentInning") ?: 0
    return when (state) {
        GameState.FINAL -> if (innings > (ls?.optInt("scheduledInnings", 9) ?: 9)) "Final/$innings" else "Final"
        GameState.LIVE -> ls?.optStringOrNull("currentInningOrdinal")?.let { o ->
            "${ls.optStringOrNull("inningState") ?: ls.optString("inningHalf")} $o".trim()
        } ?: "Live"
        GameState.POSTPONED -> detailed.ifEmpty { "Postponed" }
        GameState.SCHEDULED -> if (detailed.startsWith("Delayed")) "Delayed" else ""
    }
}
