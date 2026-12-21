package com.serena.matchday.logic

import com.serena.matchday.data.ServicesTable
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState

/**
 * The fewest services to add so you can watch every listed game of one team.
 *
 * [add] is the smallest set of services (the antenna counts, and is free) that, together with
 * what you already have, covers every game that has a network. [uncoverable] are games no
 * service in the table covers for you (for example a regional network that isn't in your area
 * and has no out-of-market option). [notListed] have no network yet, so they can't be planned.
 */
data class CoveragePlan(
    val teamKey: String,
    val games: List<Game>,
    val alreadyCovered: List<Game>,
    val add: List<String>,
    /** Service id -> the games it's needed for (each game counted for the first service that covers it). */
    val addsGames: Map<String, List<Game>>,
    val uncoverable: List<Game>,
    val notListed: List<Game>,
    /** False if the search hit its limit and [add] is the best found, not proven smallest. */
    val exact: Boolean = true,
)

object FewestServices {
    fun plan(teamKey: String, season: List<Game>, table: ServicesTable, user: UserSetup, now: Long = System.currentTimeMillis()): CoveragePlan {
        val upcoming = season.filter { it.state == GameState.SCHEDULED && it.start > now }.distinctBy { it.id }.sortedBy { it.start }
        val status = upcoming.associateWith { CoverageEngine.evaluate(it, table, user).status }
        val notListed = upcoming.filter { status[it] == CoverStatus.NO_LISTING }
        val covered = upcoming.filter { status[it] == CoverStatus.COVERED }
        val need = upcoming.filter { status[it] == CoverStatus.NOT_COVERED || status[it] == CoverStatus.MAYBE }

        // For each game you can't watch: the services that would cover it on their own. Coverage
        // is "any one carrier you have", so one service per game is always enough.
        val candidates = table.services.keys.filter { it !in user.services }
        val coversBy: Map<Game, Set<String>> = need.associateWith { g ->
            candidates.filter { s -> CoverageEngine.evaluate(g, table, user.copy(services = user.services + s)).status == CoverStatus.COVERED }.toSet()
        }
        val uncoverable = need.filter { coversBy[it].isNullOrEmpty() }
        val sets = need.filter { !coversBy[it].isNullOrEmpty() }.map { coversBy.getValue(it) }

        val (chosen, exact) = smallestCover(sets)
        // Order: the service that covers the most first; then who covers which game.
        val ordered = chosen.sortedByDescending { s -> sets.count { s in it } }
        val addsGames = linkedMapOf<String, MutableList<Game>>()
        for (g in need) {
            val s = ordered.firstOrNull { it in coversBy[g].orEmpty() } ?: continue
            addsGames.getOrPut(s) { mutableListOf() } += g
        }
        return CoveragePlan(teamKey, upcoming, covered, ordered, addsGames, uncoverable, notListed, exact)
    }

    /**
     * Smallest set of ids hitting every set in [sets] (set cover). Starts from the greedy answer,
     * then searches exhaustively for anything smaller, branching on the game with the fewest
     * options. Real inputs are small (a few dozen services, under 200 games); a step limit keeps
     * it quick regardless, and reports whether the answer is proven smallest.
     */
    fun smallestCover(sets: List<Set<String>>, stepLimit: Int = 200_000): Pair<List<String>, Boolean> {
        if (sets.isEmpty()) return emptyList<String>() to true
        val unique = sets.distinct()
        // Greedy: repeatedly take the id in the most uncovered sets.
        val greedy = mutableListOf<String>()
        var left = unique
        while (left.isNotEmpty()) {
            val best = left.flatten().groupingBy { it }.eachCount().maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }).key
            greedy += best
            left = left.filter { best !in it }
        }
        var best = greedy.toList()
        var steps = 0
        var hitLimit = false

        fun search(chosen: List<String>, remaining: List<Set<String>>) {
            if (hitLimit) return
            if (++steps > stepLimit) { hitLimit = true; return }
            if (remaining.isEmpty()) { if (chosen.size < best.size) best = chosen; return }
            if (chosen.size + 1 >= best.size) return // can't beat best with at least one more
            val pick = remaining.minBy { it.size }
            for (id in pick.sorted()) search(chosen + id, remaining.filter { id !in it })
        }
        search(emptyList(), unique)
        return best.sorted() to !hitLimit
    }
}
