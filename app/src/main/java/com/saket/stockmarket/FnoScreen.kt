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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FnoScreen(open: (Route) -> Unit, vm: FnoVM = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val f = ui.filter
    // Home can ask for a particular sub-tab
    val asked by Nav.fnoTab
    LaunchedEffect(asked) { asked?.let { vm.set(f.copy(tab = it)); Nav.fnoTab.value = null } }
    val counts = mapOf(
        FnoTab.BUY to ui.snap.picks.count { it.side == "LONG" && (it.status == "Ready" || it.status == "Watch") },
        FnoTab.SELL to ui.snap.picks.count { it.side == "SHORT" && (it.status == "Ready" || it.status == "Watch") },
        FnoTab.ACTIVE to ui.snap.zones.count { it.exit.isEmpty() },
        FnoTab.CLOSED to ui.snap.zones.count { it.exit.isNotEmpty() })

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = f.tab.ordinal) {
            FnoTab.entries.forEach { t ->
                Tab(selected = f.tab == t, onClick = { vm.set(f.copy(tab = t)) },
                    text = { Text("${t.label} ${counts[t] ?: 0}") })
            }
        }
        Filters(ui, vm)
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Spacer(Modifier.height(2.dp)) }
                val zoneBy = ui.snap.zones.associateBy { it.symbol }
                when (f.tab) {
                    FnoTab.BUY, FnoTab.SELL -> {
                        if (ui.picks.isEmpty()) item { AppCard { Label(emptyText(ui.snap, f)) } }
                        items(ui.picks, key = { it.symbol }) { p ->
                            SignalCard(p, zoneBy[p.symbol]) { open(Route.Detail(p.symbol)) }
                        }
                    }
                    else -> {
                        if (ui.zones.isEmpty()) item {
                            AppCard { Label(if (f.tab == FnoTab.ACTIVE) "No stocks in the buy or sell zone right now." else "No exits yet today.") }
                        }
                        val pickBy = ui.snap.picks.associateBy { it.symbol }
                        items(ui.zones, key = { it.symbol + it.time }) { t ->
                            ZoneCard(t, pickBy[t.symbol]) { open(Route.Detail(t.symbol)) }
                        }
                    }
                }
                item { Disclaimer() }
            }
        }
    }
}

private fun emptyText(s: Snapshot, f: FnoFilter) = when {
    s.status == "stopped" -> "Start the app to see today's signals."
    s.status != "live" -> "Loading: ${s.status}"
    f.sector != "All" || f.minScore > 45 || f.readyOnly -> "No signals match these filters."
    else -> "No ${if (f.tab == FnoTab.BUY) "buy" else "sell"} signals right now. Ready signals appear from 09:30."
}

@Composable
private fun Filters(ui: FnoUi, vm: FnoVM) {
    val f = ui.filter
    if (f.tab == FnoTab.CLOSED) return
    var sectorMenu by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            FilterChip(selected = f.sector != "All", onClick = { sectorMenu = true },
                label = { Text(if (f.sector == "All") "All sectors" else f.sector) })
            DropdownMenu(expanded = sectorMenu, onDismissRequest = { sectorMenu = false }) {
                ui.sectors.forEach { s ->
                    DropdownMenuItem(text = { Text(if (s == "All") "All sectors" else s) },
                        onClick = { vm.set(f.copy(sector = s)); sectorMenu = false })
                }
            }
        }
        if (f.tab != FnoTab.ACTIVE) {
            listOf(45, 55, 65, 75).forEach { m ->
                FilterChip(selected = f.minScore == m, onClick = { vm.set(f.copy(minScore = m)) }, label = { Text("Score $m+") })
            }
            FilterChip(selected = f.readyOnly, onClick = { vm.set(f.copy(readyOnly = !f.readyOnly)) }, label = { Text("Ready only") })
        }
    }
}

/** A signal: side, score, levels, size, OI and its zone status if it reached Ready today. */
@Composable
fun SignalCard(p: Pick, zone: Track?, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(p.symbol, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    SideTag(p.side); StatusTag(p.status)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.ltp.px(), fontWeight = FontWeight.SemiBold)
                    Text(pct(p.chg), color = changeColor(p.chg))
                    if (p.sector.isNotEmpty()) Label(p.sector + (if (p.quad.isNotEmpty()) " · ${p.quad}" else ""))
                }
            }
            ScoreRing(p.score, 46.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row {
            KV("Entry", p.ltp.px(), modifier = Modifier.weight(1f))
            KV("Stop", p.stop?.px() ?: "—", Palette.Sell, Modifier.weight(1f))
            KV("Target", p.target?.px() ?: "—", Palette.Buy, Modifier.weight(1f))
            KV("2R", p.target2r?.px() ?: "—", modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row {
            KV("R:R", p.rr?.let { "%.1f".format(it) } ?: "—", modifier = Modifier.weight(1f))
            KV("Lot", "${p.lot}", modifier = Modifier.weight(1f))
            KV("Risk / lot", p.riskLot?.let { "₹%,.0f".format(it) } ?: "—", modifier = Modifier.weight(1f))
            KV("Fut vs spot", if (p.futLtp > 0 && p.ltp > 0) "%+.2f%%".format((p.futLtp / p.ltp - 1) * 100) else "—",
                modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("${p.buildup}${p.oiChg?.let { " · OI %+.1f%%".format(it) } ?: ""}", Modifier.weight(1f))
            if (zone != null) ZoneState(zone)
        }
        if (p.avoid.isNotEmpty()) Label("Avoid: ${p.avoid}", Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ZoneState(t: Track) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("since ${t.time.substring(11, 16)}")
        if (t.exit.isEmpty()) Tag("HOLD", sideColor(t.side)) else Tag("EXIT", Palette.Muted)
        Text("%+.2f%%".format(t.pnl), color = changeColor(t.pnl), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

/** A stock in the buy or sell zone: entry, live stop (trail), target, P&L and, once closed, why it exited. */
@Composable
fun ZoneCard(t: Track, p: Pick?, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t.symbol, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    SideTag(t.side)
                    if (t.exit.isEmpty()) Tag("HOLD", sideColor(t.side)) else Tag("EXIT", Palette.Muted)
                }
                Label("In zone since ${t.time.substring(11, 16)} · score %.0f".format(t.score))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("%+.2f%%".format(t.pnl), color = changeColor(t.pnl), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Label(if (t.exit.isEmpty()) "now ${(p?.ltp ?: t.last).px()}" else "exit ${t.exitPx?.px() ?: "—"}")
            }
        }
        Spacer(Modifier.height(10.dp))
        Row {
            KV("Entry", t.entry.px(), modifier = Modifier.weight(1f))
            KV(if (t.trail != t.stop) "Stop (moved)" else "Stop", t.trail.px(), Palette.Sell, Modifier.weight(1f))
            KV("Target", t.target.px(), Palette.Buy, Modifier.weight(1f))
            KV("Lot", "${t.lot}", modifier = Modifier.weight(1f))
        }
        if (t.exit.isNotEmpty()) Label("Exited ${t.exitTime.drop(11).take(5)}: ${t.exit}", Modifier.padding(top = 8.dp))
        else Label("Best %+.2f%% · worst %+.2f%%".format(t.mfe, t.mae), Modifier.padding(top = 8.dp))
    }
}
