package com.serena.matchday.model

/** One line of the play log. Scores are after the play. */
data class Play(
    val id: String,
    /** "Q1", "2nd", "Top 3". */
    val period: String,
    val clock: String,
    val text: String,
    /** The team the play belongs to (its [Side.id]), when the feed says. */
    val team: String? = null,
    val away: String? = null,
    val home: String? = null,
    val scoring: Boolean = false,
)

data class StatRow(val label: String, val away: String, val home: String)

/** "Passing" with its columns and one row per player. */
data class StatTable(val title: String, val columns: List<String>, val rows: List<PlayerRow>)

data class PlayerRow(val name: String, val values: List<String>)

/**
 * The open game's live details. Kept in memory only, never written to the phone.
 * [plays] is newest first.
 */
data class GameDetail(
    val state: GameState,
    val statusText: String,
    val awayScore: String?,
    val homeScore: String?,
    /** "2nd & 6 at TB 46 · TB ball", or "2-1, 1 out · Batter". */
    val situation: String? = null,
    val plays: List<Play> = emptyList(),
    val teamStats: List<StatRow> = emptyList(),
    val awayPlayers: List<StatTable> = emptyList(),
    val homePlayers: List<StatTable> = emptyList(),
    val fetchedAt: Long = 0,
) {
    /** The game with this newer score and clock. */
    fun applyTo(g: Game): Game {
        fun score(new: String?, old: String?) = if (state == GameState.SCHEDULED) old else new ?: old
        val a = score(awayScore, g.away.score)
        val h = score(homeScore, g.home.score)
        val an = a?.toIntOrNull()
        val hn = h?.toIntOrNull()
        val final = state == GameState.FINAL && an != null && hn != null
        return g.copy(
            state = state,
            statusText = statusText.ifEmpty { g.statusText },
            away = g.away.copy(score = a, winner = if (final) an!! > hn!! else g.away.winner),
            home = g.home.copy(score = h, winner = if (final) hn!! > an!! else g.home.winner),
        )
    }
}
