package com.serena.matchday.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.serena.matchday.BuildConfig
import com.serena.matchday.alerts.Alerts
import com.serena.matchday.data.ServiceKind
import com.serena.matchday.logic.CoverageEngine
import com.serena.matchday.model.Game
import com.serena.matchday.model.League
import com.serena.matchday.model.Team

// ------------------------------------------------------------------ pickers

@Composable
fun ServicePicker(vm: MainViewModel) {
    val table by vm.table.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    fun toggle(id: String, on: Boolean) = vm.update { s -> s.copy(services = if (on) s.services + id else s.services - id) }
    Column {
        CheckRow("I have an antenna", "Free over-the-air local channels: CBS, FOX, NBC, ABC", "antenna" in settings.services) { toggle("antenna", it) }
        SectionHeader("Single apps")
        table.pickable.filter { it.kind == ServiceKind.APP }.forEach { s -> CheckRow(s.name, s.note, s.id in settings.services) { toggle(s.id, it) } }
        SectionHeader("Live-TV bundles")
        table.pickable.filter { it.kind == ServiceKind.BUNDLE }.forEach { s -> CheckRow(s.name, s.note, s.id in settings.services) { toggle(s.id, it) } }
    }
}

@Composable
fun CheckRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        }
    }
}

@Composable
fun TeamPicker(vm: MainViewModel) {
    val teams by vm.teams.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    Column {
        Text(
            "Your local teams decide what's in your market: a local NFL team's games count as carried on your local stations, " +
                "and a local NHL or MLB team's games are on its regional network or local station.",
            style = MaterialTheme.typography.bodySmall, color = Palette.muted,
        )
        if (teams.isEmpty()) {
            Spacer(Modifier.height(12.dp)); PlaceholderCard()
        }
        listOf(League.NFL, League.NHL, League.MLB).forEach { lg ->
            SectionHeader(lg.label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                teams.filter { it.league == lg }.sortedBy { it.name }.forEach { t ->
                    val on = t.key in settings.localTeams
                    FilterChip(selected = on, onClick = {
                        vm.update { s -> s.copy(localTeams = if (on) s.localTeams - t.key else s.localTeams + t.key) }
                    }, label = { Text(t.name) }, leadingIcon = { Logo(com.serena.matchday.model.Side(t.id, t.abbrev, t.name, t.name, t.logo, t.color, t.altColor), 20.dp) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ first launch

@Composable
fun SetupScreen(vm: MainViewModel) {
    var step by rememberSaveable { mutableStateOf(0) }
    val ctx = LocalContext.current
    // Ask for notifications (alerts) as setup finishes; the answer doesn't block anything.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.update { it.copy(setupDone = true) } }
    fun finish() {
        if (Build.VERSION.SDK_INT >= 33 && !Alerts.canNotify(ctx)) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else vm.update { it.copy(setupDone = true) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(32.dp))
        Text("Matchday", style = MaterialTheme.typography.headlineLarge, color = Palette.amber)
        Text(
            if (step == 0) "Step 1 of 2: which services do you have?" else "Step 2 of 2: your local teams",
            style = MaterialTheme.typography.titleMedium,
        )
        Text("You can change both later in Settings.", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f).verticalScroll(key(step) { rememberScrollState() })) {
            if (step == 0) ServicePicker(vm) else TeamPicker(vm)
            Spacer(Modifier.height(24.dp))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step == 1) OutlinedButton(onClick = { step = 0 }) { Text("Back") }
            Spacer(Modifier.weight(1f))
            Button(onClick = { if (step == 0) step = 1 else finish() }) {
                Text(if (step == 0) "Next" else "Done")
            }
        }
    }
}

// ------------------------------------------------------------------ settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onDiagnostics: () -> Unit, onMissing: () -> Unit = {}) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val teams by vm.teams.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var section by rememberSaveable { mutableStateOf("") }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(when (section) { "services" -> "Your services"; "teams" -> "Local teams"; else -> "Settings" }) },
            navigationIcon = { IconButton(onClick = { if (section.isNotEmpty()) section = "" else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg),
        )
        androidx.activity.compose.BackHandler(enabled = section.isNotEmpty()) { section = "" }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 48.dp)) {
            when (section) {
                "services" -> ServicePicker(vm)
                "teams" -> TeamPicker(vm)
                else -> {
                    val svcNames = settings.services.mapNotNull { table.service(it)?.name }.sorted()
                    NavRow("Your services", svcNames.joinToString(", ").ifEmpty { "None picked" }) { section = "services" }
                    val local = settings.localTeams.map { k -> teams.firstOrNull { it.key == k }?.name ?: k }.sorted()
                    NavRow("Local teams", local.joinToString(", ").ifEmpty { "None picked" }) { section = "teams" }
                    NavRow("What am I missing", "Your pinned teams' remaining games, and which service would add the most") { onMissing() }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))

                    SectionHeader("Hide scores")
                    SwitchRow("Hide all scores", "Scores, results and records stay hidden on cards, details, widgets and notifications. Tap Reveal on a game to see it.", settings.hideAll) { on ->
                        vm.update { it.copy(hideAll = on) }
                    }
                    val keys = (settings.pins.filter { it.kind == com.serena.matchday.data.PinKind.TEAM }.map { it.key } + settings.localTeams + settings.hideKeys + "league:ufc" + "league:pfl").distinct()
                    keys.forEach { k ->
                        val label = if (k.startsWith("league:")) "${com.serena.matchday.model.League.of(k.substringAfter(":"))?.label ?: k} fight cards" else teams.firstOrNull { it.key == k }?.name ?: k
                        SwitchRow("Hide scores for $label", null, k in settings.hideKeys) { on ->
                            vm.update { s -> s.copy(hideKeys = if (on) s.hideKeys + k else s.hideKeys - k) }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))

                    SectionHeader("Alerts")
                    if (!Alerts.canNotify(ctx) && Build.VERSION.SDK_INT >= 33) {
                        OutlinedButton(onClick = { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
                    }
                    SwitchRow("Starting soon", "For pinned teams and events. Switch off per pin on a game's page.", settings.startingSoon) { on -> vm.update { it.copy(startingSoon = on) } }
                    Text("Remind me", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 30, 60).forEach { m ->
                            FilterChip(selected = settings.leadMinutes == m, onClick = { vm.update { it.copy(leadMinutes = m) } }, label = { Text("$m min before") })
                        }
                    }
                    if (!Alerts.canExact(ctx) && Build.VERSION.SDK_INT >= 31) {
                        Text("Reminders can arrive a few minutes late until you allow exact alarms.", style = MaterialTheme.typography.bodySmall, color = Palette.maybe)
                        TextButton(onClick = {
                            runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) }
                        }) { Text("Allow exact reminders") }
                    }
                    SwitchRow("Schedule changed", "When a pinned game's time or network changes (NFL flex scheduling), with the old and new values.", settings.scheduleChanged) { on -> vm.update { it.copy(scheduleChanged = on) } }
                    SwitchRow("Background refresh", "Checks the schedules every 6 hours so change alerts work without opening the app.", settings.backgroundRefresh) { vm.setBackgroundRefresh(it) }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))

                    SectionHeader("About")
                    NavRow("Diagnostics", "Unknown networks, feed errors, last refresh") { onDiagnostics() }
                    Text(
                        "Matchday ${BuildConfig.VERSION_NAME}. Services table updated ${table.updated}. " +
                            "Listings come from public schedule data and a hand-kept table; check with the service before relying on one. No betting content.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.muted, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = Palette.muted, maxLines = 2)
    }
}

@Composable
fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ------------------------------------------------------------------ search

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (Game) -> Unit) {
    val teams by vm.teams.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    val ql = q.trim().lowercase()
    val teamHits = remember(teams, ql) {
        teams.filter { ql.isEmpty() || it.name.lowercase().contains(ql) || it.abbrev.lowercase() == ql }.sortedWith(compareBy({ it.league }, { it.name }))
    }
    val cardHits = remember(cards, ql) {
        cards.filter { it.start > System.currentTimeMillis() - 86_400_000L && (ql.isEmpty() || it.displayTitle().lowercase().contains(ql) || it.bouts.any { b -> b.a.name.lowercase().contains(ql) || b.b.name.lowercase().contains(ql) }) }
            .sortedBy { it.start }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Find and pin") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg),
        )
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            placeholder = { Text("Team, fighter or fight card") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (cardHits.isNotEmpty()) {
                item { SectionHeader("Fight cards") }
                items(cardHits, key = { it.id }) { g ->
                    val pinned = settings.isPinned(g.id)
                    Row(Modifier.fillMaxWidth().clickable { onOpen(g) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.displayTitle(), style = MaterialTheme.typography.titleMedium)
                            Text("${Fmt.dayTime(g.start)} · ${Fmt.networks(g)}", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                        }
                        PinButton(pinned) { vm.pinEvent(g, !pinned) }
                    }
                }
            }
            if (teamHits.isNotEmpty()) {
                item { SectionHeader("Teams") }
                items(teamHits, key = { it.key }) { t -> TeamRow(t, settings.isPinned(t.key)) { vm.pinTeam(t, it) } }
            }
            if (teams.isEmpty() && cards.isEmpty()) item { EmptyState("Nothing loaded yet", "Connect to the internet and come back.") }
            else if (teamHits.isEmpty() && cardHits.isEmpty()) item { EmptyState("No matches", "Try a team name, an abbreviation like PIT, or a fighter.") }
        }
    }
}

@Composable
private fun TeamRow(t: Team, pinned: Boolean, onPin: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(com.serena.matchday.model.Side(t.id, t.abbrev, t.name, t.name, t.logo, t.color, t.altColor))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.name, style = MaterialTheme.typography.titleMedium)
            Text(t.league.label, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
        }
        PinButton(pinned) { onPin(!pinned) }
    }
}

@Composable
private fun PinButton(pinned: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(if (pinned) Icons.Filled.Star else Icons.Outlined.Star, contentDescription = if (pinned) "Unpin" else "Pin", tint = if (pinned) Palette.amber else Palette.muted)
    }
}

// ------------------------------------------------------------------ diagnostics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val diag by vm.diagnostics.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val unknown = remember(games, table) {
        vm.repo.allGames().flatMap { g -> CoverageEngine.evaluate(g, table, settings.user).unknownNetworks.map { it to g } }
            .groupBy({ it.first }, { it.second }).toSortedMap(String.CASE_INSENSITIVE_ORDER)
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Diagnostics") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg),
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 48.dp)) {
            SectionHeader("Services table")
            Text("Version ${table.version}, updated ${table.updated} (${diag.tableSource}). ${table.services.size} services, ${table.networks.size} networks.", style = MaterialTheme.typography.bodyMedium)
            SectionHeader("Unknown networks")
            if (unknown.isEmpty()) Text("None in the loaded games.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            unknown.forEach { (name, gs) ->
                Text("$name: ${gs.size} game(s), e.g. ${gs.first().league.label} ${gs.first().displayTitle()}", style = MaterialTheme.typography.bodyMedium, color = Palette.maybe)
            }
            SectionHeader("Last refresh")
            if (diag.lastRefresh.isEmpty()) Text("Not this session.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            diag.lastRefresh.forEach { (feed, t) -> Text("$feed: ${Fmt.ago(t)}", style = MaterialTheme.typography.bodyMedium) }
            SectionHeader("Feed problems")
            if (diag.problems.isEmpty()) Text("None.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            diag.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (BuildConfig.DEBUG) {
                SectionHeader("Test aids (debug builds)")
                OutlinedButton(onClick = { vm.simulateChange() }) { Text("Simulate a schedule change") }
                OutlinedButton(onClick = { vm.reminderInAMinute() }) { Text("Starting-soon reminder in 1 minute") }
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.covered) }
            }
        }
    }
}
