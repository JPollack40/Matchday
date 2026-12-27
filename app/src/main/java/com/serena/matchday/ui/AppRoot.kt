package com.serena.matchday.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.MutableThreePaneScaffoldState
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.serena.matchday.model.Game
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun AppRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val openGame by vm.openGame.collectAsStateWithLifecycle()
    // Simple screen stack on top of home; saved across folding/unfolding.
    var screen by rememberSaveable { mutableStateOf("home") }
    val snackbar = remember { SnackbarHostState() }
    val navigator = rememberListDetailPaneScaffoldNavigator<String>()
    val scope = rememberCoroutineScope()

    // A game to open once the home panes are on screen. Navigating in the same frame that
    // switches back from search (or a notification) to home gets lost, so it waits here.
    var pendingOpen by rememberSaveable { mutableStateOf<String?>(null) }
    /** A game opened only to fill the second pane (see below), not by a tap. */
    var autoPicked by rememberSaveable { mutableStateOf<String?>(null) }
    fun open(g: Game) {
        pendingOpen = g.id
        screen = "home"
    }
    LaunchedEffect(openGame) {
        openGame?.let { id -> pendingOpen = id; screen = "home"; vm.openGame.value = null }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.followScores() } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = Palette.bg,
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        // No bars in this Scaffold, so padding is zero; the screen pads for the system bars itself.
        Box(Modifier.fillMaxSize().padding(padding).windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (!settings.setupDone) {
                SetupScreen(vm)
                return@Box
            }
            BackHandler(enabled = screen != "home") { screen = if (screen == "diagnostics") "settings" else "home" }
            AnimatedContent(targetState = screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
                when (s) {
                    "settings" -> SettingsScreen(vm, onBack = { screen = "home" }, onDiagnostics = { screen = "diagnostics" }, onMissing = { screen = "missing" })
                    "diagnostics" -> DiagnosticsScreen(vm, onBack = { screen = "settings" })
                    "search" -> SearchScreen(vm, onBack = { screen = "home" }, onOpen = { open(it) })
                    "missing" -> MissingScreen(vm, onBack = { screen = "home" }, onOpen = { open(it) })
                    else -> {
                        val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Expanded &&
                            navigator.scaffoldValue[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Expanded
                        val selected = navigator.currentDestination?.contentKey
                        // Folding or unfolding changes the layout the navigator wants (one pane or two),
                        // but the panes on screen only follow it when you navigate. Move them now.
                        LaunchedEffect(navigator.scaffoldValue) {
                            (navigator.scaffoldState as? MutableThreePaneScaffoldState)?.snapTo(navigator.scaffoldValue)
                        }
                        LaunchedEffect(pendingOpen) {
                            pendingOpen?.let { id -> navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id); pendingOpen = null; autoPicked = null }
                        }
                        // With room for two panes and nothing picked, show the next game instead of an empty
                        // half. A game picked this way goes away again when the phone is folded.
                        val roomForTwo = navigator.scaffoldDirective.maxHorizontalPartitions > 1
                        val allGames by vm.games.collectAsStateWithLifecycle()
                        val firstId = remember(allGames, settings) { vm.firstGameId() }
                        LaunchedEffect(roomForTwo, firstId, selected) {
                            if (selected != null && selected != autoPicked) autoPicked = null
                            if (roomForTwo && selected == null && firstId != null && pendingOpen == null) {
                                // Note it first: navigating changes `selected`, which restarts this effect.
                                autoPicked = firstId
                                navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, firstId)
                            } else if (!roomForTwo && autoPicked != null && selected == autoPicked) {
                                autoPicked = null
                                navigator.navigateBack()
                            }
                        }
                        // Predictive back from the detail pane is handled by the navigable scaffold.
                        NavigableListDetailPaneScaffold(
                            navigator = navigator,
                            listPane = {
                                AnimatedPane {
                                    HomeList(
                                        vm, selectedId = if (twoPane) selected else null, snackbar = snackbar,
                                        onOpen = { open(it) }, onSearch = { screen = "search" }, onSettings = { screen = "settings" },
                                        onMissing = { screen = "missing" },
                                    )
                                }
                            },
                            detailPane = {
                                AnimatedPane {
                                    val id = navigator.currentDestination?.contentKey
                                    if (id != null) {
                                        DetailPane(vm, id, showBack = !twoPane, onBack = { scope.launch { navigator.navigateBack() } })
                                    } else {
                                        EmptyState("Pick a game", "Its channels, your coverage and the watch buttons show here.")
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
