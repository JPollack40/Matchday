package com.serena.matchday.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import com.serena.matchday.logic.FewestServices
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.serena.matchday.data.PinKind
import com.serena.matchday.logic.CoverStatus
import com.serena.matchday.logic.MissingReportBuilder
import com.serena.matchday.logic.TeamMissing
import com.serena.matchday.model.Game

/**
 * "What am I missing": the rest of each pinned team's schedule by coverage, and the one service
 * that would add the most games. Based on the current schedule only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissingScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (Game) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val seasons by vm.seasons.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val teams by vm.teams.collectAsStateWithLifecycle()
    val loading by vm.seasonsLoading.collectAsStateWithLifecycle()
    val failed by vm.seasonsFailed.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    val teamPins = settings.pins.filter { it.kind == PinKind.TEAM && !it.key.startsWith("league:") }
    LaunchedEffect(teamPins.map { it.key }) { vm.loadSeasons(force = false) }

    val report = remember(seasons, games, table, settings.services, settings.localTeams, teamPins) {
        // The week lists are refreshed more often than the season cache: prefer their copy of a game.
        val fresh = games.values.flatten().associateBy { it.id }
        val byTeam = seasons.mapValues { (_, list) -> list.map { fresh[it.id] ?: it } }
        val names = teamPins.map { p -> p.key to (teams.firstOrNull { it.key == p.key }?.name ?: p.label) }
        MissingReportBuilder.build(names, byTeam, table, settings.user)
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("What am I missing") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { IconButton(onClick = { vm.loadSeasons(force = true) }) { Icon(Icons.Filled.Refresh, "Refresh schedules") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg),
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        "The rest of your pinned teams' schedules, checked against your services. Based on the current " +
                            "schedule: networks for later games are often announced only a few weeks ahead.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.muted,
                    )
                }
                item(key = "plan") { TeamPlanCard(vm, teamPins.firstOrNull()?.key) }
                if (teamPins.isEmpty()) {
                    item { EmptyState("No pinned teams", "Pin a team (search, swipe a card or long-press it) to see what you'd miss this season.") }
                    return@LazyColumn
                }
                if (loading && seasons.isEmpty()) {
                    items(3) { PlaceholderCard() }
                    return@LazyColumn
                }
                if (failed.isNotEmpty()) item {
                    Text("Couldn't load: ${failed.joinToString(", ") { k -> teams.firstOrNull { it.key == k }?.name ?: k }}. Showing what's saved.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.maybe)
                }

                // Totals across every pinned team (a game between two pinned teams counts once).
                item {
                    val all = report.teams
                    fun count(f: (TeamMissing) -> List<Game>) = all.flatMap(f).distinctBy { it.id }.size
                    Surface(color = Palette.surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Remaining games", style = MaterialTheme.typography.titleMedium)
                            CountRow(CoverStatus.COVERED, "Covered", count { it.covered })
                            CountRow(CoverStatus.MAYBE, "If carried locally", count { it.maybe })
                            CountRow(CoverStatus.NOT_COVERED, "Not covered", count { it.notCovered })
                            CountRow(CoverStatus.NO_LISTING, "No network yet", count { it.notListed })
                        }
                    }
                }

                item {
                    val best = report.best
                    Surface(color = Palette.surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Adds the most", style = MaterialTheme.typography.labelLarge, color = Palette.amber)
                            if (best == null) {
                                Text(
                                    if (report.teams.all { it.notCovered.isEmpty() && it.maybe.isEmpty() }) "Nothing to add: every listed game is covered."
                                    else "No single service Matchday knows would cover the games you're missing.",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else {
                                Text(best.serviceName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Text("would add ${games(best.games.size)} you can't watch now", style = MaterialTheme.typography.bodyMedium)
                                table.service(best.serviceId)?.let { s ->
                                    s.trial?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = Palette.covered) }
                                    if (s.kind == com.serena.matchday.data.ServiceKind.ANTENNA) Text("Free with an antenna", style = MaterialTheme.typography.bodySmall, color = Palette.covered)
                                    else OutlinedButton(onClick = { Launch.open(ctx, s) }, modifier = Modifier.fillMaxWidth()) { Text(Launch.label(ctx, s, mine = false), maxLines = 1) }
                                }
                                val rest = report.gains.drop(1).take(3)
                                if (rest.isNotEmpty()) Text(
                                    "Next: " + rest.joinToString(", ") { "${it.serviceName} (${it.games.size})" },
                                    style = MaterialTheme.typography.bodySmall, color = Palette.muted,
                                )
                            }
                        }
                    }
                }

                report.teams.forEach { t ->
                    item(key = "t-${t.key}") {
                        Column {
                            SectionHeader(t.name, color = Palette.amber)
                            Text(
                                if (t.total == 0) "No games left on the current schedule."
                                else "${t.covered.size} of ${games(t.total)} covered" +
                                    (if (t.notListed.isNotEmpty()) " · ${t.notListed.size} with no network yet" else ""),
                                style = MaterialTheme.typography.bodyMedium, color = Palette.muted,
                            )
                        }
                    }
                    val missing = (t.notCovered + t.maybe).sortedBy { it.start }
                    if (missing.isNotEmpty()) item(key = "m-${t.key}") {
                        var all by rememberSaveable(t.key) { mutableStateOf(false) }
                        Surface(color = Palette.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(vertical = 6.dp)) {
                                (if (all) missing else missing.take(5)).forEach { g ->
                                    MissingRow(g, if (g in t.maybe) CoverStatus.MAYBE else CoverStatus.NOT_COVERED, t.key) { onOpen(g) }
                                }
                                if (missing.size > 5) TextButton(onClick = { all = !all }, modifier = Modifier.padding(horizontal = 4.dp)) {
                                    Text(if (all) "Show fewer" else "Show all ${missing.size} you'd miss")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun games(n: Int) = if (n == 1) "1 game" else "$n games"

@Composable
private fun Dot(color: Color) {
    Surface(color = color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
}

@Composable
private fun CountRow(s: CoverStatus, label: String, n: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(statusColor(s)); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text("$n", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MissingRow(g: Game, s: CoverStatus, teamKey: String, onClick: () -> Unit) {
    val team = teamKey.substringAfter(":")
    val home = g.home.id == team
    val opp = if (home) g.away else g.home
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(statusColor(s)); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text((if (home) "vs " else "at ") + opp.shortName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Fmt.dayTime(g.start) + Fmt.networks(g).takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty(),
                style = MaterialTheme.typography.bodySmall, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * "Fewest services for one team": pick any team (a pinned one to start), and see the smallest set
 * of services that, with what you have, shows every listed game.
 */
@Composable
private fun TeamPlanCard(vm: MainViewModel, defaultKey: String?) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val seasons by vm.seasons.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val teams by vm.teams.collectAsStateWithLifecycle()
    val loading by vm.seasonsLoading.collectAsStateWithLifecycle()
    val picked by vm.planTeams.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    val key = picked.firstOrNull() ?: defaultKey
    val team = teams.firstOrNull { it.key == key }
    val season = key?.let { seasons[it] }
    val plan = remember(key, season, games, table, settings.services, settings.localTeams) {
        if (key == null || season == null) null else {
            val fresh = games.values.flatten().associateBy { it.id }
            FewestServices.plan(key, season.map { fresh[it.id] ?: it }, table, settings.user)
        }
    }

    Surface(color = Palette.surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Fewest services for one team", style = MaterialTheme.typography.labelLarge, color = Palette.amber)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(team?.name ?: "No team picked", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { choosing = true }) { Text(if (key == null) "Choose a team" else "Change") }
            }
            when {
                key == null -> Text("Pick any team to see the smallest set of services that shows every game on its schedule.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                plan == null -> Text(if (loading) "Loading the schedule…" else "Couldn't load this team's schedule.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                plan.games.isEmpty() -> Text("No games left on the current schedule.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                else -> {
                    val listed = plan.games.size - plan.notListed.size
                    Text("${plan.games.size} games left, $listed with a network. You can watch ${plan.alreadyCovered.size} now.",
                        style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                    if (plan.add.isEmpty()) {
                        Text(
                            if (plan.uncoverable.isEmpty()) "Your services already cover every listed game." else "No service would add any of the games you can't watch.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    } else {
                        val names = plan.add.map { table.service(it)?.name ?: it }
                        Text(
                            (if (plan.add.size == 1) "Add 1 service: " else "Add ${plan.add.size} services: ") + names.joinToString(" + "),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        )
                        plan.add.forEach { id ->
                            val s = table.service(id) ?: return@forEach
                            val n = plan.addsGames[id].orEmpty().size
                            Surface(color = Palette.surfaceHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(s.name, style = MaterialTheme.typography.titleSmall)
                                    Text("For ${games(n)}", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                                    s.trial?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = Palette.covered) }
                                    if (s.kind == com.serena.matchday.data.ServiceKind.ANTENNA) Text("Free with an antenna", style = MaterialTheme.typography.bodySmall, color = Palette.covered)
                                    else OutlinedButton(onClick = { Launch.open(ctx, s) }, modifier = Modifier.fillMaxWidth()) { Text(Launch.label(ctx, s, mine = false), maxLines = 1) }
                                }
                            }
                        }
                    }
                    if (plan.uncoverable.isNotEmpty()) Text(
                        if (plan.uncoverable.size == 1) "1 game isn't on any service Matchday knows for where you are." else "${games(plan.uncoverable.size)} aren't on any service Matchday knows for where you are.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.notCovered,
                    )
                    if (plan.notListed.isNotEmpty()) Text(
                        if (plan.notListed.size == 1) "1 game has no network yet, so it isn't counted." else "${games(plan.notListed.size)} have no network yet, so they aren't counted.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.muted,
                    )
                    if (!plan.exact) Text("This is the best set found; a smaller one may exist.", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                    Text("No prices: the plans and trials are on each service's page.", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                }
            }
        }
    }

    if (choosing) {
        var q by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { choosing = false },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
            title = { Text("Choose a team") },
            text = {
                Column {
                    OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true, placeholder = { Text("Team or city") }, modifier = Modifier.fillMaxWidth())
                    val hits = teams.filter { !it.league.isFight && (q.isBlank() || it.name.contains(q, true) || it.abbrev.equals(q.trim(), true)) }
                        .sortedWith(compareBy({ it.league.ordinal }, { it.name }))
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(hits, key = { it.key }) { t ->
                            Row(Modifier.fillMaxWidth().clickable { vm.planFor(t.key); choosing = false }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(t.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                Text(t.league.label, style = MaterialTheme.typography.labelMedium, color = Palette.muted)
                            }
                        }
                    }
                }
            },
        )
    }
}
