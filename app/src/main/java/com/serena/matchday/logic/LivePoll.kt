package com.serena.matchday.logic

import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState

/** How often the open game, and the scores on the list, are fetched. Only while the app is on screen. */
object LivePoll {
    /** The feeds themselves change every 5 to 10 seconds, so faster would only waste data. */
    const val LIVE_MS = 10_000L
    const val SOON_MS = 30_000L
    const val LIST_MS = 60_000L
    private const val EARLY_MS = 10 * 60_000L
    /** A game this long past its start that still isn't live or final is not worth following. */
    private const val STALE_MS = 8 * 3600_000L

    /** Whether to fetch the open game now. A far-off game has nothing to show yet. */
    fun worthFetching(state: GameState, start: Long, now: Long): Boolean = when (state) {
        GameState.LIVE, GameState.FINAL -> true
        GameState.SCHEDULED -> now in (start - EARLY_MS)..(start + STALE_MS)
        GameState.POSTPONED -> false
    }

    /** Wait before the next look, or null to stop. Failures back off up to a minute. */
    fun nextDelay(state: GameState, start: Long, now: Long, failures: Int): Long? = when {
        failures > 0 && state != GameState.POSTPONED -> (LIVE_MS shl (failures - 1).coerceAtMost(3)).coerceAtMost(60_000L)
        state == GameState.LIVE -> LIVE_MS
        state == GameState.SCHEDULED && now < start - EARLY_MS -> start - EARLY_MS - now
        state == GameState.SCHEDULED && now <= start + STALE_MS -> SOON_MS
        else -> null
    }

    /** Games whose score on the list may be changing: live, or past the start but not yet marked live. */
    fun maybeLive(g: Game, now: Long): Boolean =
        g.state == GameState.LIVE || (g.state == GameState.SCHEDULED && now in g.start..(g.start + STALE_MS))
}
