package com.serena.matchday.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.serena.matchday.data.Settings
import com.serena.matchday.data.ServicesTable
import com.serena.matchday.data.WeekRange
import com.serena.matchday.logic.CoverStatus
import com.serena.matchday.logic.CoverageEngine
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.League
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeList(
    vm: MainViewModel,
    selectedId: String?,
    snackbar: SnackbarHostState,
    onOpen: (Game) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onMissing: () -> Unit = {},
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val weeks by vm.weeks.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val pinnedEvents by vm.pinnedEvents.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val revealed by vm.revealed.collectAsStateWithLifecycle()
    val leagues by vm.leagues.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    if (weeks.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { repeat(4) { PlaceholderCard() } }
        return
    }
    val startIndex = remember(weeks.size) { vm.repo.currentWeekIndex() }
    val pager = rememberPagerState(initialPage = startIndex) { weeks.size }
    // The first launch starts on plain 7-day blocks, then the NFL calendar replaces them: go to this
    // week again when the list of weeks changes, but not when coming back from another screen.
    var weeksShown by rememberSaveable { mutableStateOf(weeks.first().key) }
    LaunchedEffect(weeks) {
        if (weeksShown != weeks.first().key) { weeksShown = weeks.first().key; pager.scrollToPage(vm.repo.currentWeekIndex()) }
    }
    LaunchedEffect(pager, weeks) {
        snapshotFlow { pager.currentPage }.collect { p -> weeks.getOrNull(p)?.let { vm.loadWeek(it) } }
    }
    val week = weeks.getOrNull(pager.currentPage) ?: weeks.first()
    val st = status[week.key]

    // All known games, so pinned games show whatever week they're in.
    val allGames = remember(games, pinnedEvents, cards) { (games.values.flatten() + pinnedEvents + cards).distinctBy { it.id } }
    val pinned = remember(allGames, settings) {
        val now = System.currentTimeMillis()
        allGames.filter { it.state != GameState.FINAL && it.start > now - 5 * 3600_000L && vm.isPinned(it, settings) }
            .sortedBy { it.start }
            // The next game per pin.
            .distinctBy { g -> vm.repo.isPinnedGame(g, settings)?.key }
    }

    fun undoable(g: Game) {
        val (msg, undo) = vm.togglePin(g)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(msg, actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
        }
    }

    fun actionsFor(g: Game): List<QuickAction> {
        val cov = CoverageEngine.evaluate(g, table, settings.user)
        val list = mutableListOf<QuickAction>()
        val pin = vm.repo.isPinnedGame(g, settings)
        list += QuickAction(if (pin != null) "Unpin ${pin.label}" else "Pin this game") { undoable(g) }
        if (!g.league.isFight) g.sides.forEach { s ->
            val key = "${g.league.key}:${s.id}"
            if (!settings.isPinned(key)) list += QuickAction("Pin ${s.name}") {
                vm.teams.value.firstOrNull { it.key == key }?.let { vm.pinTeam(it, true) }
                    ?: vm.pinTeam(com.serena.matchday.model.Team(g.league, s.id, s.abbrev, s.name, s.logo, s.color, s.altColor), true)
            }
        }
        val mineOption = cov.mine.firstOrNull()
        val service = (mineOption ?: cov.options.firstOrNull())?.let { table.service(it.serviceId) }
        list += QuickAction("Add to calendar") { Launch.addToCalendar(ctx, g, service?.name) }
        if (service != null && service.kind != com.serena.matchday.data.ServiceKind.ANTENNA) {
            list += QuickAction(Launch.label(ctx, service, mine = mineOption != null)) { Launch.open(ctx, service) }
        }
        return list
    }

    Column(Modifier.fillMaxSize()) {
        // Compact header, so the cover screen shows more games: a 56 dp title row, then one
        // scrolling row with "Can watch" (only what I can watch) and the sports.
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Matchday", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, contentDescription = "Search teams and events") }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = settings.onlyWatchable,
                onClick = { vm.update { it.copy(onlyWatchable = !settings.onlyWatchable) } },
                label = { Text("Can watch") },
                leadingIcon = if (settings.onlyWatchable) { { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) } } else null,
                modifier = Modifier.semantics { contentDescription = "Only what I can watch" },
            )
            Box(Modifier.width(1.dp).height(24.dp).background(Palette.muted.copy(alpha = 0.4f)))
            League.entries.forEach { l ->
                FilterChip(
                    selected = l in leagues,
                    onClick = { vm.toggleLeague(l) },
                    label = { Text(l.label) },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }, enabled = pager.currentPage > 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous week")
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(week.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${Fmt.day(week.start)} – ${Fmt.day(week.end - 1)}" + freshness(st),
                    style = MaterialTheme.typography.labelSmall, color = if (st?.error != null) Palette.maybe else Palette.muted,
                    textAlign = TextAlign.Center,
                )
            }
            IconButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(weeks.size - 1)) } }, enabled = pager.currentPage < weeks.size - 1) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next week")
            }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh(force = true, week = week) }, modifier = Modifier.fillMaxSize()) {
            HorizontalPager(state = pager, beyondViewportPageCount = 0, modifier = Modifier.fillMaxSize(), key = { weeks[it].key }) { page ->
                val w = weeks[page]
                WeekPage(
                    vm = vm, w = w, weekGames = games[w.key], loading = status[w.key]?.loading == true || (games[w.key] == null && status[w.key]?.error == null),
                    error = status[w.key]?.error, pinned = pinned, settings = settings, table = table, revealed = revealed,
                    leagues = leagues, selectedId = selectedId, onOpen = onOpen, onSwipe = ::undoable, actionsFor = ::actionsFor,
                    onMissing = onMissing,
                )
            }
        }
    }
}

private fun freshness(st: com.serena.matchday.data.FeedStatus?): String = when {
    st == null -> ""
    st.error != null && st.updatedAt > 0 -> " · Offline, updated ${Fmt.ago(st.updatedAt)}"
    st.error != null -> " · Offline"
    st.updatedAt > 0 -> " · Updated ${Fmt.ago(st.updatedAt)}"
    else -> ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekPage(
    vm: MainViewModel,
    w: WeekRange,
    weekGames: List<Game>?,
    loading: Boolean,
    error: String?,
    pinned: List<Game>,
    settings: Settings,
    table: ServicesTable,
    revealed: Set<String>,
    leagues: Set<League>,
    selectedId: String?,
    onOpen: (Game) -> Unit,
    onSwipe: (Game) -> Unit,
    actionsFor: (Game) -> List<QuickAction>,
    onMissing: () -> Unit,
) {
    val coverage = remember(weekGames, pinned, table, settings.services, settings.localTeams) {
        ((weekGames.orEmpty()) + pinned).associate { it.id to CoverageEngine.evaluate(it, table, settings.user) }
    }
    fun watchable(g: Game) = coverage[g.id]?.status.let { it == CoverStatus.COVERED || it == CoverStatus.MAYBE }
    val shownPinned = pinned.filter { !settings.onlyWatchable || watchable(it) }
    val list = weekGames.orEmpty().filter { it.league in leagues && (!settings.onlyWatchable || watchable(it)) }
    // Live games first, then what's coming up (soonest first, by day), then finished games
    // (most recent first).
    val live = list.filter { it.state == GameState.LIVE }.sortedBy { it.start }
    val upcoming = list.filter { it.state == GameState.SCHEDULED || it.state == GameState.POSTPONED }.sortedBy { it.start }
    val finished = list.filter { it.state == GameState.FINAL }.sortedByDescending { it.start }
    val byDay = upcoming.groupBy { Fmt.day(it.start) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (shownPinned.isNotEmpty()) {
            item(key = "h-pinned") {
                Row(verticalAlignment = Alignment.Bottom) {
                    SectionHeader("Pinned · next up", color = Palette.amber, modifier = Modifier.weight(1f))
                    if (settings.pins.any { it.kind == com.serena.matchday.data.PinKind.TEAM && !it.key.startsWith("league:") }) {
                        androidx.compose.material3.TextButton(onClick = onMissing) { Text("What am I missing?", style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
            items(shownPinned, key = { "p-" + it.id }) { g -> Card(vm, g, coverage, settings, revealed, selectedId, onOpen, onSwipe, actionsFor) }
        } else if (settings.pins.isEmpty() && w.start <= System.currentTimeMillis() && System.currentTimeMillis() < w.end) {
            item(key = "h-nopins") {
                Text(
                    "Pin teams or events to see their next games here: search, swipe a card, or long-press it.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.muted, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        when {
            loading && weekGames == null -> items(4) { PlaceholderCard() }
            weekGames == null && error != null -> item { EmptyState("Offline", "No saved games for this week yet. Pull down to try again when you're online.") }
            leagues.isEmpty() -> item { EmptyState("No sport picked", "Tap a sport above.") }
            list.isEmpty() -> item {
                EmptyState(
                    if (settings.onlyWatchable && weekGames.orEmpty().any { it.league in leagues }) "Nothing you can watch" else "No games this week",
                    if (settings.onlyWatchable) "Turn off \"Only what I can watch\" to see every game." else "Try another week or another sport.",
                )
            }
            else -> {
                if (live.isNotEmpty()) {
                    item(key = "h-live") { SectionHeader("Live now", color = Palette.covered) }
                    items(live, key = { it.id }) { g -> Card(vm, g, coverage, settings, revealed, selectedId, onOpen, onSwipe, actionsFor) }
                }
                byDay.forEach { (day, dayGames) ->
                    item(key = "d-$day") { SectionHeader(day) }
                    items(dayGames, key = { it.id }) { g -> Card(vm, g, coverage, settings, revealed, selectedId, onOpen, onSwipe, actionsFor) }
                }
                if (finished.isNotEmpty()) {
                    item(key = "h-finished") { SectionHeader("Finished") }
                    items(finished, key = { it.id }) { g -> Card(vm, g, coverage, settings, revealed, selectedId, onOpen, onSwipe, actionsFor) }
                }
            }
        }
    }
}

@Composable
private fun Card(
    vm: MainViewModel, g: Game, coverage: Map<String, com.serena.matchday.logic.Coverage>, settings: Settings, revealed: Set<String>,
    selectedId: String?, onOpen: (Game) -> Unit, onSwipe: (Game) -> Unit, actionsFor: (Game) -> List<QuickAction>,
) {
    val cov = coverage[g.id] ?: return
    val pinned = vm.isPinned(g, settings)
    // A swipe either way toggles the pin (with undo), then the card slides back. A plain drag,
    // not SwipeToDismissBox: that one's reset got lost when the pin change redrew the list, and
    // the card stayed stuck off screen.
    val currentGame by rememberUpdatedState(g)
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentPinned by rememberUpdatedState(pinned)
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 96.dp.toPx() }
    // The label shows what the swipe will do, as it was when the drag started.
    var labelPinned by remember { mutableStateOf(pinned) }
    Box(
        Modifier.draggable(
            orientation = Orientation.Horizontal,
            state = rememberDraggableState { delta -> scope.launch { offset.snapTo(offset.value + delta) } },
            onDragStarted = { labelPinned = currentPinned },
            onDragStopped = {
                val swiped = abs(offset.value) > threshold
                offset.animateTo(0f)
                if (swiped) currentOnSwipe(currentGame)
            },
        ),
    ) {
        if (offset.value != 0f) {
            Box(
                Modifier.matchParentSize().padding(horizontal = 24.dp),
                contentAlignment = if (offset.value > 0f) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Text(if (labelPinned) "Unpin" else "Pin", color = Palette.amber, style = MaterialTheme.typography.titleMedium)
            }
        }
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) {
            GameCard(
                g = g, coverage = cov, hidden = vm.hidden(g, settings, revealed), pinned = pinned, selected = g.id == selectedId,
                onClick = { onOpen(g) }, actions = actionsFor(g), onReveal = { vm.reveal(g) },
            )
        }
    }
}
