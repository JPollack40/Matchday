package com.serena.matchday.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.serena.matchday.MatchdayApp
import com.serena.matchday.alerts.Alerts
import com.serena.matchday.data.LiveSources
import com.serena.matchday.data.Pin
import com.serena.matchday.data.PinKind
import com.serena.matchday.data.Settings
import com.serena.matchday.data.WeekRange
import com.serena.matchday.logic.LivePoll
import com.serena.matchday.logic.Spoilers
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import com.serena.matchday.model.Team
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repo = (app as MatchdayApp).repo
    val settings: StateFlow<Settings> = repo.prefs.settings
    val table = repo.table
    val weeks = repo.weeks
    val games = repo.games
    val status = repo.status
    val pinnedEvents = repo.pinnedEvents
    val teams = repo.teams
    val cards = repo.upcomingCards
    val diagnostics = repo.diagnostics
    val seasons = repo.seasons
    val seasonsLoading = MutableStateFlow(false)
    val seasonsFailed = MutableStateFlow<List<String>>(emptyList())

    /** Games revealed with a tap while hide-scores is on. Until the app closes. */
    val revealed = MutableStateFlow<Set<String>>(emptySet())
    /**
     * Sport filter chips. Pinned games always show. Remembered once you tap one; until then, the
     * sports of your local and pinned teams.
     */
    val leagues = MutableStateFlow(
        settings.value.leagues?.mapNotNull { League.of(it) }?.toSet() ?: (settings.value.localTeams + settings.value.pins.map { it.key }).mapNotNull { League.of(it.substringBefore(":")) }
            .toSet().ifEmpty { setOf(League.NFL) }
    )
    val refreshing = MutableStateFlow(false)
    val details = repo.details
    /** The open game's last update failed (it keeps trying). */
    val liveFailed = MutableStateFlow(false)
    /** A game to open, from a notification tap. */
    val openGame = MutableStateFlow<String?>(null)
    val message = MutableStateFlow<String?>(null)

    private var lastOpenRefresh = 0L

    init {
        viewModelScope.launch {
            repo.loadCache()
            refresh(force = false)
        }
    }

    fun refresh(force: Boolean, week: WeekRange? = null) {
        viewModelScope.launch {
            if (force) refreshing.value = true
            try {
                repo.refresh(force, week)
            } finally {
                refreshing.value = false
            }
        }
    }

    /** On resume: at most every 10 minutes (the repository also enforces this per week). */
    fun onResume() {
        val now = System.currentTimeMillis()
        if (now - lastOpenRefresh > 10 * 60_000L) {
            lastOpenRefresh = now
            refresh(force = false)
        }
    }

    fun toggleLeague(l: League) {
        val now = leagues.value.let { if (l in it) it - l else it + l }
        leagues.value = now
        repo.prefs.update { it.copy(leagues = now.map { x -> x.key }.toSet()) }
    }

    /** Keeps the open game current until cancelled (the screen closes or the app leaves the screen). */
    suspend fun follow(gameId: String) {
        var failures = 0
        liveFailed.value = false
        while (true) {
            val g = repo.game(gameId)
            // Still loading from the cache.
            if (g == null) { delay(1_000); continue }
            if (!LiveSources.supports(g.league)) return
            if (LivePoll.worthFetching(g.state, g.start, System.currentTimeMillis())) {
                try {
                    repo.refreshDetail(g)
                    failures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failures++
                }
                liveFailed.value = failures > 0
            }
            val now = repo.game(gameId) ?: g
            delay(LivePoll.nextDelay(now.state, now.start, System.currentTimeMillis(), failures) ?: return)
        }
    }

    /** Keeps the scores on the list current while the app is on screen. */
    suspend fun followScores() {
        while (true) {
            delay(LivePoll.LIST_MS)
            repo.refreshLiveScores()
        }
    }

    /** The game to show in an otherwise empty second pane: the next pinned game, or what's live or next. */
    fun firstGameId(now: Long = System.currentTimeMillis()): String? {
        repo.pinnedUpcoming(settings.value, now).firstOrNull()?.let { return it.first.id }
        val week = repo.weeks.value.getOrNull(repo.currentWeekIndex(now)) ?: return null
        val list = repo.games.value[week.key].orEmpty().filter { it.league in leagues.value }
        return (list.filter { it.state == GameState.LIVE } + list.filter { it.state == GameState.SCHEDULED && it.start > now }.sortedBy { it.start })
            .firstOrNull()?.id
    }

    /** Pinned teams' seasons for "What am I missing". */
    /** Teams picked on the "What am I missing" screen for a fewest-services plan (not pinned). */
    val planTeams = MutableStateFlow<List<String>>(emptyList())

    fun loadSeasons(force: Boolean) {
        if (seasonsLoading.value) return
        viewModelScope.launch {
            seasonsLoading.value = true
            try { seasonsFailed.value = repo.refreshSeasons(force, planTeams.value) } finally { seasonsLoading.value = false }
        }
    }

    /** Picks a team for a fewest-services plan and loads its league's season if needed. */
    fun planFor(teamKey: String) {
        planTeams.value = listOf(teamKey)
        viewModelScope.launch {
            seasonsLoading.value = true
            try { seasonsFailed.value = repo.refreshSeasons(false, planTeams.value) } finally { seasonsLoading.value = false }
        }
    }

    fun loadWeek(w: WeekRange) {
        viewModelScope.launch { repo.refreshWeek(w, force = false) }
    }

    fun hidden(g: Game, s: Settings = settings.value, r: Set<String> = revealed.value) = Spoilers.hidden(g, s.hideAll, s.hideKeys, r)

    fun reveal(g: Game) { revealed.value = revealed.value + g.id }

    fun update(f: (Settings) -> Settings) {
        repo.prefs.update(f)
        viewModelScope.launch { repo.checkAlerts() }
    }

    // ---- pins

    fun pinTeam(t: Team, on: Boolean) = update { s ->
        if (on) s.copy(pins = s.pins.filterNot { it.key == t.key } + Pin(PinKind.TEAM, t.key, t.name))
        else s.copy(pins = s.pins.filterNot { it.key == t.key })
    }

    fun pinEvent(g: Game, on: Boolean) = update { s ->
        if (on) s.copy(pins = s.pins.filterNot { it.key == g.id } + Pin(PinKind.EVENT, g.id, g.displayTitle(), start = g.start))
        else s.copy(pins = s.pins.filterNot { it.key == g.id })
    }

    /** What pinning a game means: a fight card pins the event; a team game pins... the event itself. */
    fun isPinned(g: Game, s: Settings = settings.value) = repo.isPinnedGame(g, s) != null

    /**
     * Swipe or menu on a game card. A team game toggles a pin for that single game; if a team pin
     * covers it, the swipe removes that team pin (undo puts it back).
     */
    fun togglePin(g: Game): Pair<String, () -> Unit> {
        val before = settings.value.pins
        val s = settings.value
        val pin = repo.isPinnedGame(g, s)
        val msg = if (pin != null) {
            update { it.copy(pins = it.pins.filterNot { p -> p.key == pin.key }) }
            "Unpinned ${pin.label}"
        } else {
            pinEvent(g, true)
            "Pinned ${g.displayTitle()}"
        }
        return msg to { update { it.copy(pins = before) } }
    }

    fun setPinAlerts(key: String, on: Boolean) = update { s ->
        s.copy(pins = s.pins.map { if (it.key == key) it.copy(alerts = on) else it })
    }

    fun setBackgroundRefresh(on: Boolean) {
        update { it.copy(backgroundRefresh = on) }
        Alerts.scheduleBackgroundRefresh(getApplication(), on)
    }

    // ---- test aids (Diagnostics, debug builds)

    fun simulateChange() {
        viewModelScope.launch { message.value = repo.simulateScheduleChange() }
    }

    /** Sets the real reminder alarm for the next pinned game to fire in one minute. */
    fun reminderInAMinute() {
        val next = repo.pinnedUpcoming(settings.value).firstOrNull()
        if (next == null) { message.value = "Pin a team or event with an upcoming game first."; return }
        val ctx = getApplication<Application>()
        val fake = next.first.copy(start = System.currentTimeMillis() + 60_000L + settings.value.leadMinutes * 60_000L)
        Alerts.scheduleReminders(ctx, listOf(fake to next.second), settings.value, repo.prefs)
        message.value = "Reminder for ${next.first.displayTitle()} set for one minute from now."
    }
}
