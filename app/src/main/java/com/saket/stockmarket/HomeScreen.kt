package com.saket.stockmarket

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(open: (Route) -> Unit, vm: HomeVM = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val s = ui.snap
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            item { MarketStrip(s) }
            item { MoodCard(s) }
            item {
                SectionTitle("Today's top F&O signals", trailing = {
                    TextButton(onClick = { Nav.fnoTab.value = FnoTab.BUY; Nav.tab.value = Tab.FNO }) { Text("See all") }
                })
            }
            item {
                if (ui.topFno.isEmpty()) Empty(if (s.status == "stopped") "Start the app to see today's signals."
                                               else "No Ready or Watch signals yet.")
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ui.topFno, key = { it.symbol }) { p -> TopSignalCard(p) { open(Route.Detail(p.symbol)) } }
                }
            }
            item { SectionTitle("Biggest F&O movers") }
            if (ui.movers.isEmpty()) item { Empty("Appears once prices load.") }
            items(ui.movers, key = { "m" + it.symbol }) { p ->
                AppCard(Modifier.padding(bottom = 8.dp), onClick = { open(Route.Detail(p.symbol)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.symbol, fontWeight = FontWeight.Bold)
                            Label(listOf(p.buildup, p.sector).filter { it.isNotEmpty() && it != "—" }.joinToString(" · "))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(p.ltp.px(), fontWeight = FontWeight.SemiBold)
                            Text(pct(p.chg), color = changeColor(p.chg), fontSize = 13.sp)
                        }
                    }
                }
            }
            item {
                SectionTitle("Today's top stock signals", trailing = {
                    TextButton(onClick = { Nav.tab.value = Tab.STOCKS }) { Text("See all") }
                })
            }
            item {
                if (ui.topStocks.isEmpty()) Empty(if (s.status == "stopped") "Start the app to see stock signals."
                                                  else "No NIFTY 500 stock signals yet${if (s.cashStatus.startsWith("loading")) " (" + s.cashStatus + ")" else ""}.")
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ui.topStocks, key = { it.key }) { x -> TopStockCard(x) { open(Route.Stock(x.symbol)) } }
                }
            }
            item { SectionTitle("Buy and sell zones") }
            item { ZoneSummary(s) }
            item { Disclaimer() }
        }
    }
}

@Composable
private fun Empty(text: String) = AppCard { Label(text) }

@Composable
private fun MarketStrip(s: Snapshot) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, label) in listOf("NIFTY 50" to "NIFTY 50", "BANK" to "BANK NIFTY", "FIN SERVICES" to "FIN NIFTY", "INDIA VIX" to "INDIA VIX")) {
            val v = s.indices[name]
            AppCard(Modifier.width(132.dp)) {
                Label(label)
                Text(v?.first?.let { if (name == "INDIA VIX") "%.2f".format(it) else "%,.1f".format(it) } ?: "—",
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(pct(v?.second), fontSize = 12.sp, color = if (name == "INDIA VIX") Palette.Muted else changeColor(v?.second))
            }
        }
    }
}

@Composable
private fun MoodCard(s: Snapshot) {
    val total = (s.adv + s.dec).coerceAtLeast(1)
    val up = s.adv.toFloat() / total
    val nc = s.niftyChg
    val mood = when {
        nc == null || s.adv + s.dec == 0 -> "—"
        nc > 0.3 && up > 0.55 -> "Bullish"
        nc < -0.3 && up < 0.45 -> "Bearish"
        else -> "Mixed"
    }
    AppCard(Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Market mood", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Tag(mood, when (mood) { "Bullish" -> Palette.Buy; "Bearish" -> Palette.Sell; else -> Palette.Watch })
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
            if (s.adv + s.dec > 0) {
                Box(Modifier.weight(up.coerceAtLeast(0.01f)).fillMaxHeight().background(Palette.Buy))
                Box(Modifier.weight((1 - up).coerceAtLeast(0.01f)).fillMaxHeight().background(Palette.Sell))
            } else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.outlineVariant))
        }
        Spacer(Modifier.height(6.dp))
        Row {
            Label("${s.adv} up", Modifier.weight(1f)); Label("F&O stocks"); Spacer(Modifier.weight(1f)); Label("${s.dec} down")
        }
        Spacer(Modifier.height(6.dp))
        Row {
            KV("NIFTY today", pct(nc), changeColor(nc), Modifier.weight(1f))
            val vix = s.vix
            KV("India VIX", vix?.let { "%.1f · %s".format(it, if (it > 20) "high fear" else if (it < 13) "calm" else "normal") } ?: "—",
                modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TopSignalCard(p: Pick, onClick: () -> Unit) {
    AppCard(Modifier.width(250.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.symbol, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { SideTag(p.side); StatusTag(p.status) }
            }
            ScoreRing(p.score)
        }
        Spacer(Modifier.height(8.dp))
        Row {
            KV("Entry", p.ltp.px(), modifier = Modifier.weight(1f))
            KV("Stop", p.stop?.px() ?: "—", Palette.Sell, Modifier.weight(1f))
            KV("Target", p.target?.px() ?: "—", Palette.Buy, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Label("${p.buildup}${p.oiChg?.let { " %+.1f%% OI".format(it) } ?: ""}", )
    }
}

@Composable
private fun TopStockCard(x: StockSignal, onClick: () -> Unit) {
    AppCard(Modifier.width(250.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(x.symbol, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { SideTag(x.side); Tag(x.horizon, Palette.Brand) }
            }
            MomentumBadge(x.score)
        }
        Spacer(Modifier.height(8.dp))
        Row {
            KV("Entry", x.ltp.px(), modifier = Modifier.weight(1f))
            KV("Stop", x.stop.px(), Palette.Sell, Modifier.weight(1f))
            KV("Target", x.target.px(), Palette.Buy, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Label(x.kinds.joinToString(" · "))
    }
}

@Composable
private fun ZoneSummary(s: Snapshot) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((side, title) in listOf("LONG" to "Buy zone", "SHORT" to "Sell zone")) {
            val z = s.zones.filter { it.side == side }
            AppCard(Modifier.weight(1f), onClick = { Nav.fnoTab.value = FnoTab.ACTIVE; Nav.tab.value = Tab.FNO }) {
                Row(verticalAlignment = Alignment.CenterVertically) { Dot(sideColor(side)); Spacer(Modifier.width(6.dp)); Text(title, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(4.dp))
                Text("${z.count { it.exit.isEmpty() }} hold", color = sideColor(side), fontWeight = FontWeight.SemiBold)
                Label("${z.count { it.exit.isNotEmpty() }} exited today")
            }
        }
    }
}
