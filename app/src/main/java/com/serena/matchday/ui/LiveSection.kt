package com.serena.matchday.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.serena.matchday.data.RadioOption
import com.serena.matchday.logic.Radio
import com.serena.matchday.logic.RadioGuide
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameDetail
import com.serena.matchday.model.GameState
import com.serena.matchday.model.Play
import com.serena.matchday.model.StatTable

private const val SHORT_LOG = 5

/** Play log, team stats and player stats of the open game. All of it gives the score away, so all of it hides. */
@Composable
fun LiveSection(g: Game, d: GameDetail?, hidden: Boolean, failed: Boolean) {
    if (g.state == GameState.POSTPONED) return
    if (hidden) {
        Text("Plays and stats are hidden with the score. Tap Reveal to see them.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
        return
    }
    if (d == null) {
        Text(if (failed) "Couldn't load plays and stats. Trying again." else "Loading plays and stats", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
        return
    }
    var tab by rememberSaveable(g.id) { mutableStateOf("plays") }
    var allPlays by rememberSaveable(g.id) { mutableStateOf(false) }
    var showHome by rememberSaveable(g.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        d.situation?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Palette.amber) }
        if (g.state == GameState.LIVE) {
            Text(
                if (failed) "Can't reach the feed. Last update ${Fmt.clock(d.fetchedAt)}, trying again." else "Updated ${Fmt.clock(d.fetchedAt)}. Refreshes every 10 seconds.",
                style = MaterialTheme.typography.labelSmall, color = if (failed) Palette.maybe else Palette.muted,
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("plays" to "Plays", "team" to "Team stats", "players" to "Player stats").forEach { (k, label) ->
                FilterChip(selected = tab == k, onClick = { tab = k }, label = { Text(label) })
            }
        }
        when (tab) {
            "plays" -> {
                if (d.plays.isEmpty()) Nothing("No plays yet.")
                (if (allPlays) d.plays else d.plays.take(SHORT_LOG)).forEach { p -> key(p.id) { PlayRow(p, g) } }
                if (d.plays.size > SHORT_LOG) TextButton(onClick = { allPlays = !allPlays }) {
                    Text(if (allPlays) "Show the latest plays only" else "Show all ${d.plays.size} plays")
                }
            }
            "team" -> if (d.teamStats.isEmpty()) Nothing("No team stats yet.") else Surface(color = Palette.surface, shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatLine(g.away.abbrev, "", g.home.abbrev, header = true)
                    d.teamStats.forEach { StatLine(it.away, it.label, it.home) }
                }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showHome, onClick = { showHome = false }, label = { Text(g.away.shortName) })
                    FilterChip(selected = showHome, onClick = { showHome = true }, label = { Text(g.home.shortName) })
                }
                val tables = if (showHome) d.homePlayers else d.awayPlayers
                if (tables.isEmpty()) Nothing("No player stats yet.")
                tables.forEach { key(showHome, it.title) { PlayerTable(it) } }
            }
        }
    }
}

@Composable
private fun Nothing(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)

@Composable
private fun PlayRow(p: Play, g: Game) {
    val team = when (p.team) { "away" -> g.away.abbrev; "home" -> g.home.abbrev; else -> p.team }
    Surface(color = if (p.scoring) Palette.surfaceHigh else Palette.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row {
                Text(
                    listOfNotNull(p.period.ifEmpty { null }, p.clock.ifEmpty { null }, team).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = Palette.muted, modifier = Modifier.weight(1f),
                )
                if (p.scoring && p.away != null && p.home != null) Text(
                    "${g.away.abbrev} ${p.away}, ${g.home.abbrev} ${p.home}",
                    style = MaterialTheme.typography.labelMedium, color = Palette.amber, fontWeight = FontWeight.Bold,
                )
            }
            Text(p.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun StatLine(away: String, label: String, home: String, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
    Row(Modifier.fillMaxWidth()) {
        Text(away, style = style, modifier = Modifier.weight(1f))
        Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(2f))
        Text(home, style = style, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** Names stay put; the numbers scroll sideways on a narrow screen. */
@Composable
private fun PlayerTable(t: StatTable) {
    val cell = MaterialTheme.typography.bodyMedium
    Surface(color = Palette.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp)) {
            Column(Modifier.widthIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.title, style = cell, color = Palette.amber, fontWeight = FontWeight.Bold, maxLines = 1)
                t.rows.forEach { Text(it.name, style = cell, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Row(Modifier.padding(start = 10.dp).weight(1f).horizontalScroll(rememberScrollState())) {
                t.columns.forEachIndexed { i, c ->
                    Column(Modifier.width(58.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(c, style = cell, color = Palette.muted, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                        t.rows.forEach { r ->
                            Text(r.values.getOrElse(i) { "" }, style = cell, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

/** Free radio: each team's own broadcast, with where it works. */
@Composable
fun RadioSection(r: RadioGuide) {
    if (r.isEmpty) return
    SectionHeader("Listen free on the radio")
    r.teams.forEach { t ->
        RadioCard("${t.side.name} broadcast", t.stations.takeIf { it.isNotEmpty() }?.let { "On the air near home: ${it.joinToString(", ")}" }, t.options) {
            if (t.options.isEmpty() && r.both.isEmpty()) "No free online stream confirmed." else null
        }
    }
    if (r.both.isNotEmpty()) RadioCard("Both teams' broadcasts", null, r.both) { null }
}

@Composable
private fun RadioCard(title: String, stations: String?, options: List<RadioOption>, empty: () -> String?) {
    val ctx = LocalContext.current
    Surface(color = Palette.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            stations?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.muted) }
            empty()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.maybe) }
            // What works on this phone first.
            options.sortedBy { it.device == "computer" }.forEach { o ->
                Column {
                    OutlinedButton(onClick = { Launch.openUrl(ctx, o.url) }, modifier = Modifier.fillMaxWidth()) {
                        Text(o.name, textAlign = TextAlign.Center)
                    }
                    Text(Radio.where(o), style = MaterialTheme.typography.bodySmall, color = if (o.region == null || !o.exactAreaPublished) Palette.maybe else Palette.text)
                    listOfNotNull(Radio.device(o), o.note).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.muted) }
                }
            }
        }
    }
}
