package com.serena.matchday.logic

import com.serena.matchday.data.ServicesTable
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState

/** One pinned team's remaining games, sorted into what you can and can't watch. */
data class TeamMissing(
    val key: String,
    val name: String,
    val covered: List<Game>,
    /** "If carried locally" games (Sunday regional CBS/Fox). */
    val maybe: List<Game>,
    val notCovered: List<Game>,
    /** No network announced yet. */
    val notListed: List<Game>,
) {
    val total get() = covered.size + maybe.size + notCovered.size + notListed.size
}

/** A service you don't have, and the not-covered games it would add. */
data class ServiceGain(val serviceId: String, val serviceName: String, val games: List<Game>)

data class MissingReport(val teams: List<TeamMissing>, val gains: List<ServiceGain>) {
    val best get() = gains.firstOrNull()
}

/**
 * "What am I missing": for each pinned team, its remaining scheduled games by coverage, and which
 * one service would add the most not-covered games. Only as good as the current schedule: later
 * games often have no network yet.
 */
object MissingReportBuilder {
    fun build(
        teams: List<Pair<String, String>>,
        games: Map<String, List<Game>>,
        table: ServicesTable,
        user: UserSetup,
        now: Long = System.currentTimeMillis(),
    ): MissingReport {
        val out = teams.map { (key, name) ->
            val upcoming = games[key].orEmpty().filter { it.state == GameState.SCHEDULED && it.start > now }.distinctBy { it.id }.sortedBy { it.start }
            val by = upcoming.groupBy { CoverageEngine.evaluate(it, table, user).status }
            TeamMissing(
                key, name,
                by[CoverStatus.COVERED].orEmpty(), by[CoverStatus.MAYBE].orEmpty(),
                by[CoverStatus.NOT_COVERED].orEmpty(), by[CoverStatus.NO_LISTING].orEmpty(),
            )
        }
        // Games you can't watch for sure (maybe counts too: a service can make it certain).
        val missing = out.flatMap { it.notCovered + it.maybe }.distinctBy { it.id }
        val gains = table.services.values.filter { it.id !in user.services }.mapNotNull { s ->
            val plus = user.copy(services = user.services + s.id)
            val added = missing.filter { CoverageEngine.evaluate(it, table, plus).status == CoverStatus.COVERED }
            if (added.isEmpty()) null else ServiceGain(s.id, s.name, added)
        }.sortedWith(compareByDescending<ServiceGain> { it.games.size }.thenBy { it.serviceName.lowercase() })
        return MissingReport(out, gains)
    }
}
