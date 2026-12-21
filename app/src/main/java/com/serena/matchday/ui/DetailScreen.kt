package com.serena.matchday.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.serena.matchday.data.PinKind
import com.serena.matchday.data.ServiceKind
import com.serena.matchday.logic.CoverageEngine
import com.serena.matchday.logic.FightCard
import com.serena.matchday.model.Bout
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.Side

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailPane(vm: MainViewModel, gameId: String, showBack: Boolean, onBack: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val pinnedEvents by vm.pinnedEvents.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val revealed by vm.revealed.collectAsStateWithLifecycle()
    val seasons by vm.seasons.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val g = remember(games, pinnedEvents, cards, seasons, gameId) { vm.repo.game(gameId) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(g?.league?.label ?: "", style = MaterialTheme.typography.titleMedium) },
            navigationIcon = { if (showBack) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.bg),
        )
        if (g == null) {
            EmptyState("Game not found", "It may have dropped out of the schedule. Pull to refresh on the list.")
            return
        }
        val hidden = vm.hidden(g, settings, revealed)
        val cov = remember(g, table, settings.services, settings.localTeams) { CoverageEngine.evaluate(g, table, settings.user) }
        val pin = vm.repo.isPinnedGame(g, settings)

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(color = Palette.surface, shape = RoundedCornerShape(20.dp)) {
                Column {
                    TeamStripe(g, 6.dp)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (g.title != null) Text(g.title, style = MaterialTheme.typography.headlineSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BigSide(if (g.league.isFight) g.home else g.away, g, hidden, Modifier.weight(1f))
                            Text(if (g.league.isFight) "vs" else "at", color = Palette.muted, style = MaterialTheme.typography.titleMedium)
                            BigSide(if (g.league.isFight) g.away else g.home, g, hidden, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { StateText(g, hidden) { vm.reveal(g) } }
                        Text(Fmt.full(g.start), style = MaterialTheme.typography.titleSmall)
                        g.venue?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.muted) }
                        val nets = g.broadcasts.joinToString(", ") { b ->
                            b.name + when (b.market) { com.serena.matchday.model.Market.HOME -> " (${g.home.abbrev} local)"; com.serena.matchday.model.Market.AWAY -> " (${g.away.abbrev} local)"; else -> "" }
                        }
                        if (nets.isNotEmpty()) Text("On $nets", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                    }
                }
            }

            CoverageBadge(cov, large = true)
            cov.regionalNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.maybe) }
            cov.unknownNetworks.forEach { Text("Unknown network: $it", style = MaterialTheme.typography.bodyMedium, color = Palette.maybe) }

            SectionHeader(if (cov.mine.isNotEmpty()) "Where to watch" else "Services that carry it")
            if (cov.options.isEmpty()) {
                Text(
                    if (g.broadcasts.isEmpty()) "No broadcaster listed yet. Check the listing closer to the day." else "None of the services Matchday knows carry this game where you are.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.muted,
                )
            }
            cov.options.forEach { o ->
                val s = table.service(o.serviceId) ?: return@forEach
                Surface(color = if (o.mine) Palette.surfaceHigh else Palette.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium)
                                if (o.mine) {
                                    Spacer(Modifier.width(8.dp))
                                    Text("YOURS", style = MaterialTheme.typography.labelSmall, color = Palette.covered, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text("via ${o.network}" + (o.plan?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                            o.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (o.ifCarriedLocally) Palette.maybe else Palette.muted) }
                            if (!o.mine && o.trial != null) Text(o.trial, style = MaterialTheme.typography.bodySmall, color = Palette.covered)
                            if (s.kind == ServiceKind.ANTENNA && !o.mine) Text("Free with an antenna", style = MaterialTheme.typography.bodySmall, color = Palette.covered)
                        }
                        if (s.kind != ServiceKind.ANTENNA) {
                            if (o.mine) Button(onClick = { Launch.open(ctx, s) }, modifier = Modifier.fillMaxWidth()) { Text(Launch.label(ctx, s, mine = true), maxLines = 1) }
                            else OutlinedButton(onClick = { Launch.open(ctx, s) }, modifier = Modifier.fillMaxWidth()) { Text(Launch.label(ctx, s, mine = false), maxLines = 1) }
                        }
                    }
                }
            }

            // Radio is the fallback when you can't watch (MLB lists every team's stations).
            if (g.radio.isNotEmpty() && cov.status != com.serena.matchday.logic.CoverStatus.COVERED) {
                SectionHeader("Listen on the radio")
                g.radio.forEach { r ->
                    val team = when (r.market) { com.serena.matchday.model.Market.AWAY -> g.away.name; com.serena.matchday.model.Market.HOME -> g.home.name; else -> null }
                    Column {
                        Text(r.name, style = MaterialTheme.typography.bodyLarge)
                        Text(team?.let { "$it broadcast" } ?: "National broadcast", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                val svc = (cov.mine.firstOrNull { !it.ifCarriedLocally } ?: cov.mine.firstOrNull() ?: cov.options.firstOrNull())?.serviceName
                OutlinedButton(onClick = { Launch.addToCalendar(ctx, g, svc) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.DateRange, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Add to calendar", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { if (pin != null) vm.update { s -> s.copy(pins = s.pins.filterNot { it.key == pin.key }) } else vm.pinEvent(g, true) },
                    colors = if (pin != null) ButtonDefaults.buttonColors(containerColor = Palette.surfaceHigh, contentColor = Palette.amber) else ButtonDefaults.buttonColors(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Star, contentDescription = null); Spacer(Modifier.width(6.dp))
                    Text(if (pin == null) "Pin" else if (pin.kind == PinKind.TEAM) "Unpin team" else "Unpin", maxLines = 1)
                }
            }
            if (pin != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Starting soon alert", style = MaterialTheme.typography.bodyLarge)
                        Text("For ${pin.label}, ${settings.leadMinutes} min before", style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                    }
                    Switch(checked = pin.alerts, onCheckedChange = { vm.setPinAlerts(pin.key, it) })
                }
            }
            // Per-team (or per-league for fight cards) hide-scores switches.
            g.teamKeys().distinct().forEach { key ->
                val label = if (key.startsWith("league:")) "${g.league.label} fight cards" else g.sides.firstOrNull { "${g.league.key}:${it.id}" == key }?.name ?: key
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hide scores for $label", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = key in settings.hideKeys, onCheckedChange = { on ->
                        vm.update { s -> s.copy(hideKeys = if (on) s.hideKeys + key else s.hideKeys - key) }
                    })
                }
            }

            if (g.league.isFight && g.bouts.isNotEmpty()) {
                FightCard.segments(g.bouts).forEach { seg ->
                    SectionHeader("${seg.name} · ${Fmt.time(seg.start)}", color = Palette.amber)
                    seg.bouts.forEachIndexed { i, b -> BoutRow(b, hidden, isMainEvent = seg.name == "Main card" && i == 0) }
                }
                Text("Main card and prelims are worked out from the start times.", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
            }
            if (g.state != GameState.SCHEDULED && hidden) {
                TextButton(onClick = { vm.reveal(g) }) { Text("Reveal score for this game") }
            }
        }
    }
}

@Composable
private fun BigSide(s: Side, g: Game, hidden: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Logo(s, 64.dp)
        Spacer(Modifier.height(6.dp))
        Text(s.name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2)
        if (!hidden && s.record != null) Text(s.record, style = MaterialTheme.typography.labelMedium, color = Palette.muted)
        if (!hidden && g.state != GameState.SCHEDULED && s.score != null) Text(s.score, style = MaterialTheme.typography.headlineLarge)
    }
}

@Composable
private fun BoutRow(b: Bout, hidden: Boolean, isMainEvent: Boolean) {
    Surface(color = Palette.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                (if (isMainEvent) "MAIN EVENT · " else "") + b.weightClass,
                style = MaterialTheme.typography.labelSmall, color = if (isMainEvent) Palette.amber else Palette.muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Fighter(b.a, hidden, Modifier.weight(1f))
                Text("vs", color = Palette.muted, modifier = Modifier.padding(horizontal = 8.dp))
                Fighter(b.b, hidden, Modifier.weight(1f), end = true)
            }
            if (!hidden && b.result != null) Text(b.result, style = MaterialTheme.typography.labelSmall, color = Palette.muted)
        }
    }
}

@Composable
private fun Fighter(s: Side, hidden: Boolean, modifier: Modifier, end: Boolean = false) {
    Column(modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Text(
            s.name + if (!hidden && s.winner) "  ✓" else "",
            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (!hidden && s.winner) Palette.covered else Palette.text,
        )
        if (!hidden && s.record != null) Text(s.record, style = MaterialTheme.typography.labelSmall, color = Palette.muted)
    }
}
