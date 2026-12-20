package com.serena.matchday.logic

import com.serena.matchday.model.Bout
import com.serena.matchday.model.Game

data class Segment(val name: String, val start: Long, val bouts: List<Bout>)

object FightCard {
    /**
     * The feed doesn't label main card and prelims, so bouts are grouped by start time: the latest
     * group is the main card, the one before the prelims, anything earlier the early prelims.
     * Returned main card first; inside each segment the top bout first (the main event leads).
     */
    fun segments(bouts: List<Bout>): List<Segment> {
        if (bouts.isEmpty()) return emptyList()
        val groups = bouts.groupBy { it.start }.toSortedMap().values.toList()
        val names = groups.indices.map { i ->
            when (groups.size - 1 - i) {
                0 -> "Main card"
                1 -> "Prelims"
                else -> "Early prelims"
            }
        }
        // Several "Early prelims" groups merge into one.
        return groups.zip(names).groupBy({ it.second }, { it.first }).map { (name, gs) ->
            val all = gs.flatten()
            Segment(name, all.minOf { it.start }, all.sortedByDescending { it.order })
        }.sortedByDescending { it.start }
    }
}

/** What a pinned game looked like last time, for "schedule changed" alerts. */
data class Snapshot(val start: Long, val networks: String) {
    companion object {
        fun of(g: Game) = Snapshot(g.start, networksOf(g))
        fun networksOf(g: Game) = g.broadcasts.filter { it.market == com.serena.matchday.model.Market.NATIONAL }
            .map { it.name }.ifEmpty { g.broadcasts.map { it.name } }.distinct().sorted().joinToString(", ")
    }
}

data class ScheduleChange(val game: Game, val old: Snapshot, val new: Snapshot) {
    val timeChanged get() = old.start != new.start
    val networkChanged get() = old.networks != new.networks
}

object ChangeDetector {
    /**
     * Compares fresh games with the stored snapshots. Games never seen before produce no change
     * (no alert on first load); finished games are ignored.
     */
    fun detect(fresh: List<Game>, stored: Map<String, Snapshot>): List<ScheduleChange> = fresh.mapNotNull { g ->
        val old = stored[g.id] ?: return@mapNotNull null
        val new = Snapshot.of(g)
        if (g.state == com.serena.matchday.model.GameState.FINAL) return@mapNotNull null
        if (old.start != new.start || (old.networks != new.networks && new.networks.isNotEmpty())) ScheduleChange(g, old, new) else null
    }
}

/** Hide-scores decision for one game. */
object Spoilers {
    fun hidden(game: Game, global: Boolean, keys: Set<String>, revealed: Set<String>): Boolean {
        if (game.id in revealed) return false
        return global || game.teamKeys().any { it in keys }
    }
}
