package com.saket.stockmarket

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope

class SmartVM : RefreshVM() {
    val snap: StateFlow<Snapshot> = Hub.state().map { landed(it); it }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Snapshot())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartScreen(open: (Route) -> Unit, vm: SmartVM = viewModel()) {
    val snap by vm.snap.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val views = listOf("Intraday", "Leaders", "Record", "How")
    var view by rememberSaveable { mutableStateOf(views[0]) }
    var fnoOnly by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = views.indexOf(view)) {
            views.forEach { v -> Tab(selected = view == v, onClick = { view = v }, text = { Text(v, maxLines = 1) }) }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 10.dp)) {
                when (view) {
                    "Intraday" -> orbItems(snap, open)
                    "Leaders" -> leaderItems(snap, fnoOnly, { fnoOnly = it }, open)
                    "Record" -> recordItems(snap)
                    else -> item { HowCard() }
                }
                item { Disclaimer() }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.orbItems(snap: Snapshot, open: (Route) -> Unit) {
    val picks = snap.orb
    if (picks.isEmpty()) {
        item {
            AppCard {
                Text("Opening-range list", fontWeight = FontWeight.Bold)
                Label(when {
                    snap.status == "stopped" -> "Start the app; the list is made at 09:30 on trading days."
                    else -> "Made at 09:30, after the first 15-minute candle. Waiting for today's candles."
                })
                Label("Rule: the ${SmartRules.ORB_TOP} F&O stocks with the most unusual volume in the 09:15 candle (vs their " +
                    "last 14 sessions). Long if it closed up, short if down; entry 09:30, stop at the other end of " +
                    "that candle, exit 15:15. Experimental.")
            }
        }
        return
    }
    val net = picks.map { it.pnl - SmartRules.COST }
    item {
        AppCard {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KV("Picks", "${picks.size}", modifier = Modifier.weight(1f))
                KV("Open", "${picks.count { it.status == "open" }}", modifier = Modifier.weight(1f))
                KV("Avg after costs", "%+.2f%%".format(net.average()), changeColor(net.average()), Modifier.weight(1.4f))
                KV("Winners", "%.0f%%".format(100.0 * net.count { it > 0 } / net.size), modifier = Modifier.weight(1f))
            }
            Label("Experimental: about +0.07% a trade after costs in a 44-day test, 42% winners, not proven. " +
                "Most trades are small losses at the stop; a few runners carry it.")
        }
    }
    items(picks, key = { "orb" + it.symbol }) { p ->
        AppCard(onClick = { open(Route.Stock(p.symbol)) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.symbol, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                SideTag(p.side)
                Tag("%.1fx volume".format(p.rvol), Palette.Brand)
                Spacer(Modifier.weight(1f))
                Text(pct(p.pnl), color = changeColor(p.pnl), fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KV("Entry", p.entry.px(), modifier = Modifier.weight(1f))
                KV("Stop", p.stop.px(), Palette.Sell, Modifier.weight(1f))
                KV("Last", p.last.px(), modifier = Modifier.weight(1f))
                KV("Risk/lot", "₹%,.0f".format(kotlin.math.abs(p.entry - p.stop) * p.lot), modifier = Modifier.weight(1.2f))
            }
            Label(when (p.status) {
                "open" -> "Open · best %+.2f%% · worst %+.2f%%".format(p.mfe, p.mae)
                "stopped" -> "Stopped at ${p.exitTime.take(5)} · best %+.2f%%".format(p.mfe)
                else -> "Closed at 15:15 · best %+.2f%% · worst %+.2f%%".format(p.mfe, p.mae)
            })
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.leaderItems(snap: Snapshot, fnoOnly: Boolean,
                                                                       setFno: (Boolean) -> Unit, open: (Route) -> Unit) {
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !fnoOnly, onClick = { setFno(false) }, label = { Text("All stocks") })
            FilterChip(selected = fnoOnly, onClick = { setFno(true) }, label = { Text("F&O only") })
        }
    }
    val rows = snap.leaders.filter { !fnoOnly || it.fno }.take(30)
    if (rows.isEmpty()) {
        item { AppCard { Label(if (snap.status == "stopped") "Start the app to load daily history." else "Loading daily history: ${snap.cashStatus}") } }
        return
    }
    item {
        Label("Strongest 12-month momentum (skipping the last month), ranked across ${snap.leaders.size} stocks. " +
            "Tested 2020-2026: the top 20, held about a month, beat the average stock in 5 of 7 years. Buy side only.")
    }
    items(rows, key = { "lead" + it.symbol }) { r ->
        AppCard(onClick = { open(Route.Stock(r.symbol)) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("#${r.rank}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(r.symbol, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (r.fno) Tag("F&O", Palette.Brand)
                Spacer(Modifier.weight(1f))
                Text(r.ltp.px(), fontWeight = FontWeight.SemiBold)
                Text(pct(r.chg), color = changeColor(r.chg), fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KV("12-1M", "%+.0f%%".format(r.mom), Palette.Buy, Modifier.weight(1f))
                KV("1M", pct(r.ret1m), changeColor(r.ret1m), Modifier.weight(1f))
                KV("vs 200 DMA", pct(r.vs200), changeColor(r.vs200), Modifier.weight(1.2f))
                KV("From 52W high", pct(r.fromHi52), modifier = Modifier.weight(1.3f))
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.recordItems(snap: Snapshot) {
    val rec = snap.orbRecord
    if (rec.isEmpty()) {
        item { AppCard { Label("No finished days yet. Every opening-range pick and its result is saved from today on.") } }
        return
    }
    val n = rec.sumOf { it.trades }
    val avg = rec.sumOf { it.avgNet * it.trades } / n
    item {
        AppCard {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KV("Days", "${rec.size}", modifier = Modifier.weight(1f))
                KV("Trades", "$n", modifier = Modifier.weight(1f))
                KV("Avg after costs", "%+.2f%%".format(avg), changeColor(avg), Modifier.weight(1.4f))
                KV("Winners", "%.0f%%".format(rec.sumOf { it.winPct * it.trades } / n), modifier = Modifier.weight(1f))
            }
            Label("Judge it on 40+ days, not a few. Backtest: about +0.07% a trade, 42% winners.")
        }
    }
    items(rec, key = { "rec" + it.day }) { d ->
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.day, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${d.trades} trades · ${d.stopped} stopped · %.0f%% won  ".format(d.winPct), fontSize = 13.sp)
                Text("%+.2f%%".format(d.avgNet), color = changeColor(d.avgNet), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HowCard() = AppCard {
    Text("How Smart Picks work", fontWeight = FontWeight.Bold)
    Label("These picks ignore the threshold settings. They use the only two rules that held up when tested on past prices, after costs.")
    Text("Momentum leaders (all stocks)", fontWeight = FontWeight.SemiBold)
    Label("Ranked by the return from 12 months ago to 1 month ago. On NIFTY 500 from 2020 to 2026, the top 20, held about " +
        "a month, beat the average stock by about 1.2% per 20 days after costs, in 5 of 7 years. The test used today's " +
        "index members, which flatters it. The weakest stocks did not keep falling, so there is no sell list.")
    Text("Opening-range breakout (F&O, intraday)", fontWeight = FontWeight.SemiBold)
    Label("At 09:30, the 20 F&O stocks with the most unusual first-candle volume, in that candle's direction, stop at its " +
        "other end, exit 15:15. A 44-day test made about +0.07% a trade after costs with 42% winners: not proven. Its " +
        "live results are saved every day under Record.")
    Text("Dropped (no edge after costs)", fontWeight = FontWeight.SemiBold)
    Label("MACD / RSI / VWAP crosses (the F&O tab's rules), relative strength vs NIFTY, chasing or fading big moves after " +
        "13:00, last-15-minute reversals, and machine-learning models on intraday and daily data.")
}
