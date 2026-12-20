package com.serena.matchday.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.serena.matchday.logic.CoverStatus
import com.serena.matchday.logic.Coverage
import com.serena.matchday.model.Game
import com.serena.matchday.model.GameState
import com.serena.matchday.model.Side

@Composable
fun Logo(side: Side, size: Dp = 36.dp) {
    val accent = teamAccent(side)
    Box(
        Modifier.size(size).clip(CircleShape).background(accent.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        if (side.logo != null) {
            AsyncImage(model = side.logo, contentDescription = null, modifier = Modifier.size(size * 0.78f))
        } else {
            Text(side.abbrev.take(3), style = MaterialTheme.typography.labelSmall, color = Palette.text)
        }
    }
}

fun statusColor(s: CoverStatus) = when (s) {
    CoverStatus.COVERED -> Palette.covered
    CoverStatus.MAYBE -> Palette.maybe
    CoverStatus.NOT_COVERED -> Palette.notCovered
    CoverStatus.NO_LISTING -> Palette.muted
}

@Composable
fun CoverageBadge(c: Coverage, modifier: Modifier = Modifier, large: Boolean = false) {
    val color = statusColor(c.status)
    val icon = when (c.status) {
        CoverStatus.COVERED -> Icons.Filled.Check
        CoverStatus.MAYBE -> Icons.Filled.Warning
        CoverStatus.NOT_COVERED -> Icons.Filled.Close
        CoverStatus.NO_LISTING -> null
    }
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = if (large) 14.dp else 10.dp, vertical = if (large) 8.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(if (large) 20.dp else 14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            c.headline, color = color, maxLines = if (large) 3 else 2, overflow = TextOverflow.Ellipsis,
            style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** A thin stripe in both teams' colors along the top of a card. */
@Composable
fun TeamStripe(g: Game, height: Dp = 4.dp) {
    val brush = if (g.league.isFight) Brush.horizontalGradient(listOf(Palette.notCovered, Palette.amber))
    else Brush.horizontalGradient(listOf(teamAccent(g.away), teamAccent(g.away), teamAccent(g.home), teamAccent(g.home)))
    Box(Modifier.fillMaxWidth().height(height).background(brush))
}

data class QuickAction(val label: String, val run: () -> Unit)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameCard(
    g: Game,
    coverage: Coverage,
    hidden: Boolean,
    pinned: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    actions: List<QuickAction>,
    onReveal: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        color = if (selected) Palette.surfaceHigh else Palette.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.combinedClickable(onClick = onClick, onLongClick = { menu = true }, onLongClickLabel = "Quick actions")) {
            TeamStripe(g)
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${g.league.label} · ${Fmt.dayTime(g.start)}" + Fmt.networks(g).let { if (it.isEmpty()) "" else " · $it" },
                        style = MaterialTheme.typography.labelMedium, color = Palette.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (pinned) Icon(Icons.Filled.Star, contentDescription = "Pinned", tint = Palette.amber, modifier = Modifier.size(16.dp))
                }
                if (g.league.isFight) FightSummary(g, hidden) else {
                    TeamLine(g.away, g, hidden)
                    TeamLine(g.home, g, hidden)
                }
                // The badge takes the room it needs (up to the whole row); the state sits at the end.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    CoverageBadge(coverage, Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    StateText(g, hidden, onReveal)
                }
                coverage.unknownNetworks.forEach {
                    Text("Unknown network: $it", style = MaterialTheme.typography.labelSmall, color = Palette.maybe)
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            actions.forEach { a -> DropdownMenuItem(text = { Text(a.label) }, onClick = { menu = false; a.run() }) }
        }
    }
}

@Composable
private fun TeamLine(s: Side, g: Game, hidden: Boolean) {
    val showScore = !hidden && g.state != GameState.SCHEDULED && s.score != null
    val dim = !hidden && g.state == GameState.FINAL && !s.winner
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(if (dim) 0.6f else 1f)) {
        Logo(s)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!hidden && s.record != null) Text(s.record, style = MaterialTheme.typography.labelSmall, color = Palette.muted)
        }
        if (showScore) Text(s.score, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun FightSummary(g: Game, hidden: Boolean) {
    Text(g.title ?: "Fight card", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Logo(g.home, 28.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            "${g.home.name} vs ${g.away.name}", style = MaterialTheme.typography.bodyMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Logo(g.away, 28.dp)
    }
    Text("${g.bouts.size} bouts" + (g.venue?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = Palette.muted)
}

/** "Final", "Q3 4:12" ... or, with scores hidden, only "Started"/"Ended" and a reveal button. */
@Composable
fun StateText(g: Game, hidden: Boolean, onReveal: () -> Unit) {
    when {
        g.state == GameState.POSTPONED -> Text(g.statusText.ifEmpty { "Postponed" }, color = Palette.notCovered, style = MaterialTheme.typography.labelMedium)
        g.state == GameState.SCHEDULED -> {}
        hidden -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (g.state == GameState.LIVE) "Started" else "Ended", style = MaterialTheme.typography.labelMedium, color = Palette.muted)
            Spacer(Modifier.width(8.dp))
            Text(
                "Reveal", style = MaterialTheme.typography.labelMedium, color = Palette.amber,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).combinedClickableCompat(onReveal).padding(4.dp)
                    .semantics { contentDescription = "Reveal score" },
            )
        }
        g.state == GameState.LIVE -> Text(g.statusText.ifEmpty { "Live" }, color = Palette.notCovered, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        else -> Text(g.statusText.ifEmpty { "Final" }, color = Palette.muted, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

/** Loading placeholder in the shape of a game card (no spinners). */
@Composable
fun PlaceholderCard() {
    val t = rememberInfiniteTransition(label = "ph")
    val a by t.animateFloat(0.35f, 0.7f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Surface(color = Palette.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp).alpha(a), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth(0.5f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Palette.surfaceHigh))
            repeat(2) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Palette.surfaceHigh))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Palette.surfaceHigh))
                }
            }
            Box(Modifier.width(140.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(Palette.surfaceHigh))
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.text)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, color: Color = Palette.muted) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = color, modifier = modifier.padding(top = 12.dp, bottom = 4.dp))
}
