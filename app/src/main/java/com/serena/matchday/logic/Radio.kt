package com.serena.matchday.logic

import com.serena.matchday.data.RadioOption
import com.serena.matchday.data.ServicesTable
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.Market
import com.serena.matchday.model.Side

/** One team's own broadcast: where it is on the air, and free ways to stream it. */
data class TeamBroadcast(val side: Side, val stations: List<String>, val options: List<RadioOption>)

data class RadioGuide(
    /** The home team's broadcast, then the away team's. */
    val teams: List<TeamBroadcast>,
    /** Options that carry both teams' broadcasts. */
    val both: List<RadioOption>,
) {
    val isEmpty get() = teams.isEmpty() && both.isEmpty()
}

object Radio {
    fun guide(g: Game, table: ServicesTable): RadioGuide {
        if (g.league.isFight || g.state == GameState.FINAL || g.state == GameState.POSTPONED) return RadioGuide(emptyList(), emptyList())
        val gameId = g.id.substringAfter(":")
        fun fill(o: RadioOption) = o.copy(url = o.url.replace("{id}", gameId))
        val teams = listOf(g.home to Market.HOME, g.away to Market.AWAY).mapNotNull { (side, market) ->
            val t = table.radio.teams["${g.league.key}:${side.id}"]
            // The feed's stations for this very game (MLB) beat the table's.
            val stations = g.radio.filter { it.market == market }.map { it.name }.ifEmpty { t?.stations.orEmpty() }
            val options = t?.options.orEmpty().map(::fill)
            if (stations.isEmpty() && options.isEmpty()) null else TeamBroadcast(side, stations, options)
        }
        return RadioGuide(teams, table.radio.bothTeams[g.league].orEmpty().map(::fill))
    }

    /** "Works in: ..." in plain words. Never claims "anywhere" unless the source does. */
    fun where(o: RadioOption): String = when {
        o.region == null -> "Region: no limit stated, but it may only work in the team's local area"
        !o.exactAreaPublished -> "Region: ${o.region} (exact area not published)"
        else -> "Region: ${o.region}"
    }

    fun device(o: RadioOption): String? = when (o.device) {
        "computer" -> "On a computer only"
        "phone" -> "Not on a computer"
        else -> null
    }
}
