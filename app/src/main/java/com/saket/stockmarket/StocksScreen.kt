package com.saket.stockmarket

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StocksScreen(open: (Route) -> Unit, vm: StocksVM = viewModel()) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Watch.init(ctx) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val watch by Watch.list.collectAsStateWithLifecycle()
    val f = ui.filter
    val horizons = listOf("Intraday", "Swing")

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = horizons.indexOf(f.horizon)) {
            horizons.forEach { h ->
                Tab(selected = f.horizon == h, onClick = { vm.set(f.copy(horizon = h, kind = "All")) },
                    text = { Text("$h ${ui.counts[h] ?: 0}") })
            }
        }
        var kindMenu by remember { mutableStateOf(false) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("All", "Bullish", "Bearish").forEach { sd ->
                FilterChip(selected = f.side == sd, onClick = { vm.set(f.copy(side = sd)) }, label = { Text(sd) })
            }
            Box {
                FilterChip(selected = f.kind != "All", onClick = { kindMenu = true },
                    label = { Text(if (f.kind == "All") "Any trigger" else f.kind) })
                DropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                    ui.kinds.forEach { k ->
                        DropdownMenuItem(text = { Text(if (k == "All") "Any trigger" else k) },
                            onClick = { vm.set(f.copy(kind = k)); kindMenu = false })
                    }
                }
            }
            FilterChip(selected = f.watchOnly, onClick = { vm.set(f.copy(watchOnly = !f.watchOnly)) }, label = { Text("★ Watchlist") })
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Label(when {
                        ui.snap.status == "stopped" -> ""
                        ui.snap.cashStatus.startsWith("loading") ->
                            "NIFTY 500: ${ui.snap.cashStatus}. Signals appear as each stock's history loads."
                        else -> "NIFTY 500 and your watchlist · prices every minute (F&O stocks every ${Settings(ctx).pollSecs}s)"
                    }, Modifier.padding(top = 4.dp))
                }
                if (ui.signals.isEmpty()) item {
                    AppCard {
                        Label(when {
                            ui.snap.status == "stopped" -> "Start the app to see stock signals."
                            ui.snap.status != "live" -> "Loading: ${ui.snap.status}"
                            f.side != "All" || f.kind != "All" || f.watchOnly -> "No signals match these filters."
                            else -> "No ${f.horizon.lowercase()} signals right now."
                        })
                    }
                }
                items(ui.signals, key = { it.key }) { x ->
                    StockSignalCard(x, x.symbol in watch) { open(Route.Stock(x.symbol)) }
                }
                item { RulesNote(f.horizon) }
                item { Disclaimer() }
            }
        }
    }
}

@Composable
private fun RulesNote(h: String) = AppCard {
    Text("How these are found", fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    val lines = if (h == "Intraday") listOf(
        "Triggers: 20-day breakout or breakdown on 1.5x volume, a new 52-week high or low, a 2% gap that holds above / below VWAP, " +
            "or a 15m MACD / RSI 60-40 cross (F&O stocks).",
        "Needs a momentum score of at least +25 (buy) or -25 (sell).",
        "Stop: half the 20-day average daily range. Target: 2x the risk. Exit by the close.")
    else listOf(
        "Triggers: daily MACD crossing its signal line or daily RSI crossing 60 / 40 today, or a 20-day breakout / breakdown on volume.",
        "Price must be on the right side of the 50-day average, with momentum the same way.",
        "Stop: 1.5x the 20-day average daily range. Target: 2x the risk.")
    lines.forEach { Text("•  $it", fontSize = 13.sp) }
}

@Composable
fun StockSignalCard(x: StockSignal, starred: Boolean, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(x.symbol + if (starred) " ★" else "", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    SideTag(x.side)
                    if (x.fno) Tag("F&O", Palette.Brand)
                }
                if (x.name.isNotEmpty()) Label(x.name, Modifier.padding(top = 2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(x.ltp.px(), fontWeight = FontWeight.SemiBold)
                    Text(pct(x.chg), color = changeColor(x.chg))
                    if (x.since.isNotEmpty()) Label("since ${x.since}")
                }
            }
            MomentumBadge(x.score)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            x.kinds.forEach { Tag(it, sideColor(x.side)) }
        }
        Spacer(Modifier.height(8.dp))
        Row {
            KV("Entry", x.ltp.px(), modifier = Modifier.weight(1f))
            KV("Stop", x.stop.px(), Palette.Sell, Modifier.weight(1f))
            KV("Target", x.target.px(), Palette.Buy, Modifier.weight(1f))
            KV("RVOL", x.rvol?.let { "%.1fx".format(it) } ?: "—", modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Label(x.why.drop(x.kinds.size).filter { !it.startsWith("RVOL") }.joinToString(" · "), Modifier.fillMaxWidth())
    }
}

/** Momentum score -100..+100 as a small labelled number. */
@Composable
fun MomentumBadge(score: Double?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(score?.let { "%+.0f".format(it) } ?: "—", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = changeColor(score))
        Text("momentum", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Clip)
    }
}
