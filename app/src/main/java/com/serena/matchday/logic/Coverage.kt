package com.serena.matchday.logic

import com.serena.matchday.data.Carrier
import com.serena.matchday.data.NetworkKind
import com.serena.matchday.data.ServiceKind
import com.serena.matchday.data.ServicesTable
import com.serena.matchday.model.Game
import com.serena.matchday.model.League
import com.serena.matchday.model.Market
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** What the user has: ticked service ids ("antenna" for the antenna) and local team keys ("nhl:PIT"). */
data class UserSetup(val services: Set<String>, val localTeams: Set<String>)

enum class CoverStatus { COVERED, MAYBE, NOT_COVERED, NO_LISTING }

data class WatchOption(
    val serviceId: String,
    val serviceName: String,
    val plan: String?,
    /** The network this comes through, e.g. "CBS". */
    val network: String,
    val note: String? = null,
    /** True for Sunday regional CBS/Fox: only if the local station carries this game. */
    val ifCarriedLocally: Boolean = false,
    val trial: String? = null,
    val mine: Boolean = false,
)

data class Coverage(
    val status: CoverStatus,
    /** Every way to watch, the user's own first. */
    val options: List<WatchOption>,
    val unknownNetworks: List<String>,
    /** Set for Sunday regional NFL games: "CBS, if carried locally; otherwise NFL Sunday Ticket". */
    val regionalNote: String? = null,
) {
    val mine get() = options.filter { it.mine }
    val headline: String
        get() = when (status) {
            CoverStatus.COVERED -> "You're covered: " + mine.filter { !it.ifCarriedLocally }.map { it.serviceName }.distinct().take(2).joinToString(", ")
            CoverStatus.MAYBE -> mine.first().network + ", if carried locally"
            CoverStatus.NOT_COVERED -> "Not covered"
            CoverStatus.NO_LISTING -> if (unknownNetworks.isNotEmpty()) "Check listing" else "No listing yet"
        }
}

object CoverageEngine {
    private val eastern = ZoneId.of("America/New_York")

    /** Sunday, kickoff from noon to before 6 PM Eastern: the regional CBS/Fox windows. */
    fun isSundayAfternoon(start: Long): Boolean {
        val t = Instant.ofEpochMilli(start).atZone(eastern)
        return t.dayOfWeek == DayOfWeek.SUNDAY && t.hour in 12..17
    }

    fun evaluate(game: Game, table: ServicesTable, user: UserSetup): Coverage {
        val options = mutableListOf<WatchOption>()
        val unknown = mutableListOf<String>()
        var regionalNote: String? = null
        val lg = game.league.key
        val localGame = game.sides.any { "$lg:${it.id}" in user.localTeams }

        fun add(c: Carrier, network: String, note: String? = null, ifLocal: Boolean = false) {
            val s = table.service(c.service) ?: return
            options += WatchOption(
                serviceId = s.id, serviceName = s.name, plan = c.plan, network = network, note = note,
                ifCarriedLocally = ifLocal, trial = s.trial?.text,
                mine = s.id in user.services,
            )
        }

        var regionalSeen = false
        var regionalLocal = false
        val national = game.broadcasts.filter { it.market == Market.NATIONAL }

        for (b in game.broadcasts) {
            val n = table.network(b.name)
            if (n == null) {
                unknown += b.name
                continue
            }
            val regional = b.market != Market.NATIONAL || n.kind == NetworkKind.RSN
            if (regional) {
                regionalSeen = true
                val teamId = when (b.market) {
                    Market.HOME -> game.home.id
                    Market.AWAY -> game.away.id
                    Market.NATIONAL -> game.sides.firstOrNull { it.id in n.rsnTeams(game.league) }?.id
                }
                val inMarket = teamId != null && "$lg:$teamId" in user.localTeams
                if (inMarket) {
                    regionalLocal = true
                    n.carriers.filter { it.appliesTo(game.league) }.forEach { add(it, n.name, note = "In your market") }
                }
                continue
            }
            val sundayRegional = game.league == League.NFL && n.id in setOf("cbs", "fox") &&
                isSundayAfternoon(game.start) && !localGame
            if (sundayRegional) {
                regionalNote = "${n.name}, if carried locally; otherwise NFL Sunday Ticket"
                n.carriers.filter { it.appliesTo(game.league) }.forEach { add(it, n.name, note = "If your local ${n.name} station shows this game", ifLocal = true) }
                table.outOfMarket[League.NFL].orEmpty().forEach { add(it, "NFL Sunday Ticket", note = "Every out-of-market Sunday afternoon game") }
            } else {
                n.carriers.filter { it.appliesTo(game.league) }.forEach { add(it, n.name) }
                // A local NFL team's streaming or cable exclusive is also on a local station in its home market.
                if (game.league == League.NFL && localGame && n.kind != NetworkKind.BROADCAST) {
                    val note = "Also on a local station in the team's home market"
                    table.service("antenna")?.let { add(Carrier(it.id, null), "Local TV", note) }
                    table.services.values.filter { it.kind == ServiceKind.BUNDLE }
                        .forEach { add(Carrier(it.id, "Includes local stations in most areas"), "Local TV", note) }
                }
            }
        }

        // Out of market: a regional-only game is on the league's out-of-market service.
        if (regionalSeen && !regionalLocal && national.none { table.network(it.name) != null }) {
            table.outOfMarket[game.league].orEmpty().filter { it.appliesTo(game.league) }.forEach { add(it, "Out-of-market package", note = "Out of market for you") }
        }

        // One row per service: keep a firm option over an "if carried locally" one.
        val merged = options.groupBy { it.serviceId }.map { (_, list) ->
            list.firstOrNull { !it.ifCarriedLocally } ?: list.first()
        }.sortedWith(compareByDescending<WatchOption> { it.mine }.thenBy { it.ifCarriedLocally }.thenBy { it.serviceName.lowercase() })

        val status = when {
            merged.any { it.mine && !it.ifCarriedLocally } -> CoverStatus.COVERED
            merged.any { it.mine } -> CoverStatus.MAYBE
            merged.isEmpty() && (game.broadcasts.isEmpty() || unknown.isNotEmpty()) && !regionalSeen -> CoverStatus.NO_LISTING
            else -> CoverStatus.NOT_COVERED
        }
        return Coverage(status, merged, unknown.distinct(), regionalNote)
    }
}
