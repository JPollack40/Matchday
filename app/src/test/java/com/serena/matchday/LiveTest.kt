package com.serena.matchday

import com.serena.matchday.data.LiveSources
import com.serena.matchday.data.ServicesTable
import com.serena.matchday.logic.LivePoll
import com.serena.matchday.logic.Radio
import com.serena.matchday.model.Broadcast
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import com.serena.matchday.model.Market
import com.serena.matchday.model.Side
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiveTest {
    private fun fixture(name: String) = JSONObject(File("src/test/resources/$name").readText())
    private val table = ServicesTable.parse(File("../data/services.json").readText())
    private fun game(l: League, away: String, home: String, state: GameState = GameState.SCHEDULED, id: String = "1") =
        Game("${l.key}:$id", l, 0, state, "", Side(home, home, home, home), Side(away, away, away, away), null, emptyList())

    @Test fun nflPlaysAndStats() {
        val d = LiveSources.parseNfl(fixture("espn-nfl-summary.json"))
        assertEquals(GameState.LIVE, d.state)
        assertEquals("1:21 - 1st", d.statusText)
        assertEquals("7" to "3", d.awayScore to d.homeScore)
        // Newest first, and the current drive isn't counted twice.
        assertEquals("1:21", d.plays.first().clock)
        assertEquals(d.plays.size, d.plays.map { it.id }.distinct().size)
        assertEquals("2nd & 6 at TB 46: S.Tucker right guard to 50 for 4 yards (K.Daniels).", d.plays.first().text)
        assertTrue(d.situation!!.startsWith("3rd & 2 at 50"))
        assertEquals("TB", d.plays.first { it.scoring && it.text.contains("TOUCHDOWN") }.team)
        val yards = d.teamStats.first { it.label == "Total Yards" }
        assertEquals("97" to "63", yards.away to yards.home)
        assertEquals("Baker Mayfield", d.awayPlayers.first { it.title == "Passing" }.rows.single().name)
        (d.awayPlayers + d.homePlayers).forEach { t -> t.rows.forEach { assertEquals(t.columns.size, it.values.size) } }
        assertFalse(d.toString().contains("ExampleBook"))
    }

    @Test fun nhlPlaysAndStats() {
        val f = fixture("nhl-game.json")
        val d = LiveSources.parseNhl(f.getJSONObject("pbp"), f.getJSONObject("box"), f.getJSONObject("rail"))
        assertEquals(GameState.FINAL, d.state)
        assertEquals("Final", d.statusText)
        val goals = d.plays.filter { it.scoring }
        assertEquals(4, goals.size)
        assertEquals("1" to "3", goals.first().away to goals.first().home)
        assertTrue(goals.all { it.text.startsWith("GOAL by ") })
        assertEquals("24" to "30", d.teamStats.first().let { it.away to it.home })
        assertEquals("58%", d.teamStats.first { it.label == "Faceoffs won" }.away)
        // A goalie who didn't play isn't listed.
        assertEquals(1, d.homePlayers.first { it.title == "Goalies" }.rows.size)
        // Plays still show when the stats requests fail.
        assertEquals(d.plays.size, LiveSources.parseNhl(f.getJSONObject("pbp"), null, null).plays.size)
    }

    @Test fun mlbPlaysAndStats() {
        val d = LiveSources.parseMlb(fixture("mlb-live.json"))
        assertEquals(GameState.FINAL, d.state)
        assertEquals("4" to "0", d.awayScore to d.homeScore)
        assertEquals("Top 1", d.plays.last().period)
        assertEquals("away", d.plays.last().team)
        assertEquals("8" to "3", d.teamStats.first { it.label == "Hits" }.let { it.away to it.home })
        assertEquals(listOf("Batting", "Pitching"), d.homePlayers.map { it.title })
        val g = d.applyTo(game(League.MLB, "LAD", "CIN", GameState.LIVE))
        assertTrue(g.away.winner && !g.home.winner)
        assertEquals("4", g.away.score)
    }

    @Test fun pollingFollowsTheGame() {
        val start = 100_000_000L
        assertEquals(LivePoll.LIVE_MS, LivePoll.nextDelay(GameState.LIVE, start, start, 0))
        assertNull("stops at the end", LivePoll.nextDelay(GameState.FINAL, start, start, 0))
        // Hours ahead: sleeps until just before the start, and fetches nothing.
        assertEquals(3600_000L - 600_000L, LivePoll.nextDelay(GameState.SCHEDULED, start, start - 3600_000L, 0))
        assertFalse(LivePoll.worthFetching(GameState.SCHEDULED, start, start - 3600_000L))
        assertTrue(LivePoll.worthFetching(GameState.SCHEDULED, start, start - 60_000L))
        assertEquals(listOf(10_000L, 20_000L, 40_000L, 60_000L, 60_000L), (1..5).map { LivePoll.nextDelay(GameState.LIVE, start, start, it) })
        val g = game(League.NFL, "NE", "NYJ").copy(start = start)
        assertTrue(LivePoll.maybeLive(g, start + 1))
        assertFalse(LivePoll.maybeLive(g, start - 1))
    }

    @Test fun radioNamesTheRegion() {
        val r = Radio.guide(game(League.NFL, "NE", "NYJ"), table)
        assertEquals(listOf("NYJ", "NE"), r.teams.map { it.side.id })
        val ne = r.teams[1]
        assertEquals("Region: Anywhere in the US", Radio.where(ne.options.first { it.device == "computer" }))
        assertEquals("Region: Patriots local market (exact area not published)", Radio.where(ne.options.first { it.device == "phone" }))
        assertTrue(Radio.where(r.teams[0].options.first()).contains("New York metro area"))
        // A source that states no limit is never shown as "anywhere".
        val kc = Radio.guide(game(League.NFL, "SF", "KC"), table).teams[0].options.first()
        assertTrue(Radio.where(kc).contains("no limit stated"))
    }

    @Test fun radioTableIsComplete() {
        val nfl = table.radio.teams.filterKeys { it.startsWith("nfl:") }
        assertEquals(32, nfl.size)
        assertTrue(nfl.values.all { it.stations.isNotEmpty() })
        assertTrue(Radio.guide(game(League.NHL, "PIT", "ANA", id = "2026020612"), table).both.any { it.url.endsWith("/gamecenter/2026020612") })
        val mlb = game(League.MLB, "SD", "NYM").copy(radio = listOf(Broadcast("WHSQ 880", Market.HOME)))
        assertEquals(listOf("WHSQ 880"), Radio.guide(mlb, table).teams[0].stations)
        assertTrue(Radio.guide(game(League.UFC, "a", "b"), table).isEmpty)
        assertTrue("nothing to hear once it's over", Radio.guide(game(League.NFL, "NE", "NYJ", GameState.FINAL), table).isEmpty)
    }

    @Test fun nflRangesAskForWholeMonths() {
        val nfl = com.serena.matchday.data.EspnNfl()
        fun at(s: String) = java.time.Instant.parse(s)
        assertEquals(listOf("202612", "202701"), nfl.months(at("2026-12-30T17:00:00Z"), at("2027-01-06T17:00:00Z")))
        // 8 PM Eastern on Dec 31 is already January in UTC.
        assertEquals(listOf("202612"), nfl.months(at("2027-01-01T01:00:00Z"), at("2027-01-01T04:00:00Z")))
    }

    /** Run by hand while games are on: LIVE=1 gradlew testDebugUnitTest --tests '*liveFeeds*' */
    @Test fun liveFeeds() {
        org.junit.Assume.assumeTrue(System.getenv("LIVE") == "1")
        val now = java.time.Instant.now()
        val games = com.serena.matchday.data.EspnNfl().fetch(now.minusSeconds(86_400), now.plusSeconds(3_600)).games + com.serena.matchday.data.EspnNfl().currentWeek().games.also { println("week: ${it.size}") } +
            com.serena.matchday.data.NhlSource().fetch(now.minusSeconds(86_400), now.plusSeconds(3_600)).games
        val live = games.filter { it.state == GameState.LIVE }
        println("${games.size} games, ${live.size} live")
        (live.take(3) + games.filter { it.state == GameState.LIVE && it.league == League.NHL }.take(1) + games.filter { it.involves("NE") }).distinct().forEach { g ->
            val d = LiveSources.fetch(g)!!
            println("${g.displayTitle()}: ${g.statusText} -> ${d.statusText} ${d.awayScore}-${d.homeScore} | ${d.situation} | ${d.plays.size} plays, ${d.teamStats.size} team stats, ${d.awayPlayers.size}/${d.homePlayers.size} tables | ${d.plays.firstOrNull()}")
            assertTrue(d.plays.isNotEmpty())
        }
    }
}
