package com.serena.matchday

import com.serena.matchday.data.EspnNfl
import com.serena.matchday.data.EspnUfc
import com.serena.matchday.data.NhlSource
import com.serena.matchday.data.ServicesTable
import com.serena.matchday.logic.ChangeDetector
import com.serena.matchday.logic.CoverStatus
import com.serena.matchday.logic.CoverageEngine
import com.serena.matchday.logic.FightCard
import com.serena.matchday.logic.Snapshot
import com.serena.matchday.logic.UserSetup
import com.serena.matchday.model.Bout
import com.serena.matchday.model.Broadcast
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import com.serena.matchday.model.Market
import com.serena.matchday.model.Side
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZonedDateTime
import java.time.ZoneId

class LogicTest {
    private val table = ServicesTable.parse(
        """
        {"schema":1,"version":1,"updated":"2026-12-20",
         "services":[
          {"id":"antenna","name":"Antenna","kind":"antenna"},
          {"id":"paramount_plus","name":"Paramount+","kind":"app","package":"com.cbs.app"},
          {"id":"fox_one","name":"Fox One","kind":"app"},
          {"id":"prime_video","name":"Prime Video","kind":"app"},
          {"id":"espn","name":"ESPN","kind":"app"},
          {"id":"snp360","name":"SNP 360","kind":"app"},
          {"id":"youtube_tv","name":"YouTube TV","kind":"bundle"},
          {"id":"sunday_ticket","name":"NFL Sunday Ticket","kind":"app"}],
         "networks":[
          {"id":"cbs","name":"CBS","aliases":["CBS"],"kind":"broadcast","carriers":[{"service":"antenna"},{"service":"paramount_plus","plan":"Premium"},{"service":"youtube_tv"}]},
          {"id":"fox","name":"FOX","aliases":["Fox"],"kind":"broadcast","carriers":[{"service":"antenna"},{"service":"fox_one"},{"service":"youtube_tv"}]},
          {"id":"prime","name":"Prime Video","aliases":["Prime Video"],"kind":"streaming","carriers":[{"service":"prime_video"}]},
          {"id":"espnplus","name":"ESPN+","aliases":["ESPN+"],"kind":"streaming","carriers":[{"service":"espn"}]},
          {"id":"snpit","name":"SportsNet Pittsburgh","aliases":["SN-PIT","SportsNet Pittsburgh"],"kind":"rsn","rsn":{"league":"nhl","teams":["PIT"]},"carriers":[{"service":"snp360"},{"service":"youtube_tv"}]}],
         "outOfMarket":{"nhl":[{"service":"espn","plan":"ESPN Select"}],"nfl":[{"service":"sunday_ticket"}]}}
        """.trimIndent()
    )

    private fun side(id: String) = Side(id, id, id, id)
    private val eastern = ZoneId.of("America/New_York")
    private val sunday1pm = ZonedDateTime.of(2026, 12, 20, 13, 0, 0, 0, eastern).toInstant().toEpochMilli()
    private val thursdayNight = ZonedDateTime.of(2026, 12, 24, 20, 15, 0, 0, eastern).toInstant().toEpochMilli()

    private fun nfl(home: String, away: String, start: Long, vararg nets: String) = Game(
        "nfl:1", League.NFL, start, GameState.SCHEDULED, "", side(home), side(away), null,
        nets.map { Broadcast(it, Market.NATIONAL) },
    )

    @Test fun nationalNetworkCovered() {
        val g = nfl("PHI", "HOU", thursdayNight, "Prime Video")
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("prime_video"), emptySet()))
        assertEquals(CoverStatus.COVERED, c.status)
        assertEquals("You're covered: Prime Video", c.headline)
    }

    @Test fun notCoveredListsEveryService() {
        val g = nfl("PHI", "HOU", thursdayNight, "CBS")
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("prime_video"), emptySet()))
        assertEquals(CoverStatus.NOT_COVERED, c.status)
        assertEquals(setOf("antenna", "paramount_plus", "youtube_tv"), c.options.map { it.serviceId }.toSet())
    }

    @Test fun sundayRegionalIsOnlyIfCarriedLocally() {
        val g = nfl("PIT", "BAL", sunday1pm, "CBS")
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("paramount_plus"), emptySet()))
        assertEquals(CoverStatus.MAYBE, c.status)
        assertEquals("CBS, if carried locally; otherwise NFL Sunday Ticket", c.regionalNote)
        assertTrue(c.options.any { it.serviceId == "sunday_ticket" })
    }

    @Test fun sundayRegionalWithSundayTicketIsCovered() {
        val g = nfl("PIT", "BAL", sunday1pm, "CBS")
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("sunday_ticket"), emptySet()))
        assertEquals(CoverStatus.COVERED, c.status)
    }

    @Test fun sundayRegionalWithLocalTeamIsCarried() {
        val g = nfl("PIT", "BAL", sunday1pm, "CBS")
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("antenna"), setOf("nfl:PIT")))
        assertEquals(CoverStatus.COVERED, c.status)
        assertEquals(null, c.regionalNote)
    }

    @Test fun localTeamStreamingExclusiveIsOnLocalStation() {
        val g = nfl("PIT", "CLE", thursdayNight, "Prime Video")
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("antenna"), setOf("nfl:PIT")))
        assertEquals(CoverStatus.COVERED, c.status)
    }

    private fun nhl(vararg bc: Broadcast) = Game("nhl:2", League.NHL, thursdayNight, GameState.SCHEDULED, "", side("PIT"), side("BUF"), null, bc.toList())

    @Test fun rsnInMarket() {
        val g = nhl(Broadcast("SN-PIT", Market.HOME), Broadcast("MSG-B", Market.AWAY))
        val c = CoverageEngine.evaluate(g, table, UserSetup(setOf("snp360"), setOf("nhl:PIT")))
        assertEquals(CoverStatus.COVERED, c.status)
        assertEquals(listOf("MSG-B"), c.unknownNetworks)
    }

    @Test fun rsnOutOfMarketUsesLeaguePackage() {
        val g = nhl(Broadcast("SN-PIT", Market.HOME))
        val user = UserSetup(setOf("snp360", "espn"), setOf("nhl:NYR"))
        val c = CoverageEngine.evaluate(g, table, user)
        assertEquals(CoverStatus.COVERED, c.status)
        assertEquals(listOf("espn"), c.mine.map { it.serviceId })
    }

    @Test fun nationalGameHasNoOutOfMarketOption() {
        val g = nhl(Broadcast("SN-PIT", Market.HOME), Broadcast("ESPN+", Market.NATIONAL))
        val c = CoverageEngine.evaluate(g, table, UserSetup(emptySet(), emptySet()))
        assertEquals(listOf("espn"), c.options.map { it.serviceId })
        assertEquals("Out of market", null, c.options.first().note)
    }

    @Test fun unknownNetworkIsReported() {
        val g = nfl("PHI", "HOU", thursdayNight, "Mystery TV")
        val c = CoverageEngine.evaluate(g, table, UserSetup(emptySet(), emptySet()))
        assertEquals(CoverStatus.NO_LISTING, c.status)
        assertEquals(listOf("Mystery TV"), c.unknownNetworks)
    }

    @Test fun fightCardSegmentsFromStartTimes() {
        fun b(o: Int, t: Long) = Bout(o, t, "LW", side("a$o"), side("b$o"), GameState.SCHEDULED)
        val bouts = listOf(b(0, 100), b(1, 100), b(2, 200), b(3, 200), b(4, 300), b(5, 300), b(6, 300))
        val segs = FightCard.segments(bouts)
        assertEquals(listOf("Main card", "Prelims", "Early prelims"), segs.map { it.name })
        assertEquals(6, segs.first().bouts.first().order) // main event first
    }

    @Test fun changeDetection() {
        val g = nfl("PIT", "BAL", sunday1pm, "CBS")
        assertTrue("no alert on first load", ChangeDetector.detect(listOf(g), emptyMap()).isEmpty())
        val same = mapOf(g.id to Snapshot.of(g))
        assertTrue(ChangeDetector.detect(listOf(g), same).isEmpty())
        val moved = g.copy(start = g.start + 7 * 3600_000L, broadcasts = listOf(Broadcast("NBC", Market.NATIONAL)))
        val ch = ChangeDetector.detect(listOf(moved), same).single()
        assertTrue(ch.timeChanged && ch.networkChanged)
        assertEquals("CBS", ch.old.networks)
        assertEquals("NBC", ch.new.networks)
    }

    @Test fun parsersNeverKeepOdds() {
        val nfl = EspnNfl().parse(JSONObject(fixture("espn-nfl.json")))
        assertEquals(1, nfl.games.size)
        val g = nfl.games.single()
        assertEquals("CBS", g.broadcasts.single().name)
        assertEquals("8-5-1", g.away.record)
        val stored = g.toJson().toString()
        assertFalse(stored.contains("ExampleBook", ignoreCase = true))
        assertFalse(stored.contains("spread", ignoreCase = true))
        assertFalse(stored.contains("overUnder", ignoreCase = true))

        val nhl = NhlSource().parse(JSONObject(fixture("nhl-week.json")))
        val h = nhl.games.single()
        assertEquals(listOf("SN-PIT" to Market.HOME), h.broadcasts.map { it.name to it.market })
        assertFalse(h.toJson().toString().contains("odds", ignoreCase = true))

        val ufc = EspnUfc().parse(JSONObject(fixture("espn-ufc.json")))
        val card = ufc.games.single()
        assertEquals(3, card.bouts.size)
        assertEquals("Paramount+", card.broadcasts.single().name)
        assertNotNull(card.title)
    }

    private fun fixture(name: String) = File("src/test/resources/$name").readText()
}
