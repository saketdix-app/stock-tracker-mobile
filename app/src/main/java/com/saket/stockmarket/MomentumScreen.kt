package com.saket.stockmarket

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MomentumScreen(open: (Route) -> Unit, vm: MomentumVM = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val s = ui.snap
    val fnoSig = s.picks.filter { it.status == "Ready" || it.status == "Watch" }.associateBy { it.symbol }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MOM_INDICES.forEach { ix ->
                FilterChip(selected = ui.index == ix, onClick = { vm.index.value = ix }, label = { Text(ix.label) })
            }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { IndexCard(ui) }
                val withPx = ui.rows.filter { it.chg != null }
                if (withPx.size >= 6) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Movers("Top gainers", withPx.sortedByDescending { it.chg }.take(3), Modifier.weight(1f), open)
                        Movers("Top losers", withPx.sortedBy { it.chg }.take(3), Modifier.weight(1f), open)
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Text("${ui.rows.size} stocks", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        FilterChip(selected = !ui.sortByChange, onClick = { vm.sortByChange.value = false }, label = { Text("Momentum") })
                        Spacer(Modifier.width(6.dp))
                        FilterChip(selected = ui.sortByChange, onClick = { vm.sortByChange.value = true }, label = { Text("Change") })
                    }
                }
                item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(false to "List", true to "Heatmap").forEachIndexed { i, (h, label) ->
                            SegmentedButton(selected = ui.heatmap == h, onClick = { vm.heatmap.value = h },
                                shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                        }
                    }
                }
                if (ui.rows.isEmpty()) item {
                    AppCard {
                        Label(when {
                            s.status == "stopped" -> "Start the app to see momentum."
                            s.members[ui.index.name] == null -> "The ${ui.index.label} member list hasn't loaded (NSE). Check Settings → Recent errors."
                            else -> "Loading prices…"
                        })
                    }
                }
                if (ui.heatmap) {
                    items(ui.rows.chunked(3), key = { "h" + it.first().symbol }) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { r -> HeatTile(r, fnoSig[r.symbol], Modifier.weight(1f)) { open(Route.Stock(r.symbol)) } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    item { Label("Colour: today's change (full colour at ±3%). Number: momentum score.") }
                } else itemsIndexed(ui.rows, key = { _, r -> "l" + r.symbol }) { i, r ->
                    MomRowCard(i + 1, r, fnoSig[r.symbol]) { open(Route.Stock(r.symbol)) }
                }
                item { MomNote() }
                item { Disclaimer() }
            }
        }
    }
}

@Composable
private fun IndexCard(ui: MomUi) {
    val s = ui.snap
    val v = s.indices[ui.index.label]
    val quad = s.quads[ui.index.label]
    val scores = ui.rows.mapNotNull { it.score }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ui.index.name, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(v?.first?.let { "%,.1f".format(it) } ?: "—", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text(pct(v?.second), color = changeColor(v?.second), fontWeight = FontWeight.SemiBold)
                }
            }
            if (quad != null) Column(horizontalAlignment = Alignment.End) {
                Tag(quad, quadColor(quad))
                Label("vs NIFTY 50, weekly", Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        val tot = (ui.up + ui.down).coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
            if (ui.up + ui.down > 0) {
                Box(Modifier.weight(ui.up.toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(Palette.Buy))
                Box(Modifier.weight(ui.down.toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(Palette.Sell))
            } else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.outlineVariant))
        }
        Spacer(Modifier.height(4.dp))
        Row {
            Label("${ui.up} up (${ui.up * 100 / tot}%)", Modifier.weight(1f))
            Label("${ui.down} down")
        }
        Spacer(Modifier.height(6.dp))
        Row {
            KV("Avg momentum", if (scores.isEmpty()) "—" else "%+.0f".format(scores.average()), changeColor(scores.average().takeIf { scores.isNotEmpty() }), Modifier.weight(1f))
            KV("Bullish", "${ui.rows.count { it.view.endsWith("bullish") }}", Palette.Buy, Modifier.weight(1f))
            KV("Bearish", "${ui.rows.count { it.view.endsWith("bearish") }}", Palette.Sell, Modifier.weight(1f))
        }
    }
}

fun quadColor(q: String) = when (q) { "Leading" -> Palette.Buy; "Improving" -> Color(0xFF0891B2); "Weakening" -> Palette.Watch; else -> Palette.Sell }

@Composable
private fun Movers(title: String, rows: List<MomRow>, modifier: Modifier, open: (Route) -> Unit) {
    AppCard(modifier) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().clickable { open(Route.Stock(r.symbol)) }.padding(vertical = 3.dp)) {
                Text(r.symbol, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pct(r.chg), fontSize = 13.sp, color = changeColor(r.chg))
            }
        }
    }
}

@Composable
private fun MomRowCard(rank: Int, r: MomRow, fno: Pick?, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$rank", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.width(28.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(r.symbol, fontWeight = FontWeight.Bold)
                    fno?.let { Tag("F&O ${if (it.side == "LONG") "BUY" else "SELL"} %.0f".format(it.score), sideColor(it.side)) }
                }
                Label(listOf(r.view, r.tags.take(2).joinToString(" · ")).filter { it.isNotEmpty() }.joinToString(" · "))
                Spacer(Modifier.height(4.dp))
                ScoreBar(r.score)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(r.ltp?.px() ?: "—", fontWeight = FontWeight.SemiBold)
                Text(pct(r.chg), color = changeColor(r.chg), fontSize = 13.sp)
                Text(r.score?.let { "%+.0f".format(it) } ?: "—", fontWeight = FontWeight.Bold, color = changeColor(r.score), fontSize = 13.sp)
            }
        }
    }
}

/** -100 .. +100 as a bar growing left (red) or right (green) from the middle. */
@Composable
private fun ScoreBar(score: Double?) {
    val v = ((score ?: 0.0) / 100).coerceIn(-1.0, 1.0).toFloat()
    Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (v < 0) Box(Modifier.fillMaxHeight().fillMaxWidth(-v).align(Alignment.CenterEnd).background(Palette.Sell))
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (v > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(v).background(Palette.Buy))
        }
    }
}

@Composable
private fun HeatTile(r: MomRow, fno: Pick?, modifier: Modifier, onClick: () -> Unit) {
    val c = r.chg ?: 0.0
    val a = (abs(c) / 3).coerceIn(0.12, 1.0).toFloat()
    val bg = (if (c >= 0) Palette.Buy else Palette.Sell).copy(alpha = a)
    val fg = if (a > 0.5f) Color.White else MaterialTheme.colorScheme.onSurface
    Column(modifier.height(88.dp).clip(RoundedCornerShape(8.dp)).background(bg).clickable(onClick = onClick).padding(4.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(r.symbol + if (fno != null) " •" else "", color = fg, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(pct(r.chg), color = fg, fontSize = 12.sp)
        Text(r.score?.let { "%+.0f".format(it) } ?: "", color = fg, fontSize = 11.sp)
    }
}

@Composable
private fun MomNote() = AppCard {
    Text("Momentum score", fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    Text("From -100 to +100, the same as the Mac app's Stock Momentum page: today's move (20), move vs NIFTY 50 (15), " +
        "price vs VWAP (15), trend vs 20 EMA / 50 DMA / 200 DMA (20), daily RSI (10), 1-month return (10) and where the price " +
        "sits in the day's range (10). \"Strong\" needs at least 1.2x normal volume. A • on the heatmap marks an F&O signal.",
        fontSize = 13.sp)
}
