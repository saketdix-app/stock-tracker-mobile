package com.saket.stockmarket

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun SearchScreen(open: (Route) -> Unit, vm: SearchVM = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        OutlinedTextField(value = ui.query, onValueChange = { vm.query.value = it },
            placeholder = { Text("Search any NSE stock by symbol or name") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (ui.query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Clear, "Clear") } },
            singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui.query.isBlank()) {
                item { SectionTitle("Watchlist") }
                if (ui.watch.isEmpty()) item {
                    AppCard { Label("Tap ☆ on any stock to add it. Watchlist stocks are tracked every minute, and you get an alert when one gets a signal.") }
                }
                items(ui.watch, key = { "w$it" }) { s -> StockRow(s, ui.snap, true) { open(Route.Stock(s)) } }
                item {
                    Label(if (ui.total == 0) "The stock list downloads when the app starts (Start at the top)."
                          else "${"%,d".format(ui.total)} NSE stocks to search.", Modifier.padding(top = 10.dp))
                }
            } else {
                if (ui.results.isEmpty()) item {
                    AppCard { Label(if (ui.total == 0) "Start the app once to download the stock list." else "No stock matches \"${ui.query}\".") }
                }
                items(ui.results, key = { "r$it" }) { s -> StockRow(s, ui.snap, s in ui.watch) { open(Route.Stock(s)) } }
            }
        }
    }
}

@Composable
private fun StockRow(sym: String, snap: Snapshot, starred: Boolean, onClick: () -> Unit) {
    val r = snap.momRows[sym]
    val fnoSig = snap.picks.firstOrNull { it.symbol == sym && (it.status == "Ready" || it.status == "Watch") }
    val sig = snap.stockSignals.firstOrNull { it.symbol == sym }
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(sym, fontWeight = FontWeight.Bold)
                    if (starred) Text("★", color = Palette.Watch)
                    fnoSig?.let { Tag("F&O ${if (it.side == "LONG") "BUY" else "SELL"}", sideColor(it.side)) }
                    sig?.let { Tag(it.kinds.first(), sideColor(it.side)) }
                }
                (r?.name?.takeIf { it.isNotEmpty() } ?: Hub.engine?.cash?.names?.get(sym))?.let {
                    Label(it, Modifier.fillMaxWidth())
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(r?.ltp?.px() ?: "", fontWeight = FontWeight.SemiBold)
                if (r?.chg != null) Text(pct(r.chg), color = changeColor(r.chg), fontSize = 13.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- stock page
@Composable
fun StockPage(sym: String, snap: Snapshot, open: (Route) -> Unit, onBack: () -> Unit, vm: StockPageVM = viewModel(key = "stock_$sym")) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val watch by Watch.list.collectAsStateWithLifecycle()
    LaunchedEffect(sym) { vm.load(sym) }
    // Keep the 15m chart fresh while the page is open
    LaunchedEffect(sym, snap.polls / 4) { if (ui.bars.isNotEmpty()) vm.load(sym) }
    val r = snap.momRows[sym]
    val q = ui.quote
    val name = r?.name?.takeIf { it.isNotEmpty() } ?: Hub.engine?.cash?.names?.get(sym) ?: ""
    val ltp = r?.ltp ?: q?.ltp
    val chg = r?.chg ?: q?.let { if (it.prevClose > 0) (it.ltp / it.prevClose - 1) * 100 else null }
    val pick = snap.picks.firstOrNull { it.symbol == sym }
    val sigs = snap.stockSignals.filter { it.symbol == sym }
    val feat = Hub.engine?.cash?.feat?.get(sym)

    Scaffold(topBar = {
        BackBar(sym, listOfNotNull(name.takeIf { it.isNotEmpty() }, ltp?.let { "${it.px()}  ${pct(chg)}" }).joinToString(" · "),
            onBack = onBack) {
            IconButton(onClick = { Watch.toggle(sym) }) {
                if (sym in watch) Icon(Icons.Filled.Star, "Remove from watchlist", tint = Palette.Watch)
                else Icon(Icons.Filled.StarBorder, "Add to watchlist")
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DemoBanner(snap.demo)
            if (ui.error.isNotEmpty()) AppCard { Label(ui.error) }

            // ---- price
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ltp?.px() ?: "—", fontWeight = FontWeight.Bold, fontSize = 26.sp)
                        Text(pct(chg), color = changeColor(chg), fontWeight = FontWeight.SemiBold)
                    }
                    if (r?.view?.isNotEmpty() == true) Column(horizontalAlignment = Alignment.End) {
                        Tag(r.view, when { r.view.endsWith("bullish") -> Palette.Buy; r.view.endsWith("bearish") -> Palette.Sell; else -> Palette.Muted })
                        Spacer(Modifier.height(4.dp))
                        MomentumBadge(r.score)
                    }
                }
                val qq = ui.quote
                if (qq != null && ltp != null) {
                    Spacer(Modifier.height(10.dp))
                    RangeBar("Day range", qq.low, qq.high, ltp)
                    if (qq.lo52 > 0 && qq.hi52 > 0) RangeBar("52-week range", qq.lo52, qq.hi52, ltp)
                    else feat?.let { RangeBar("52-week range", it.lo52, it.hi52, ltp) }
                    Spacer(Modifier.height(6.dp))
                    Row {
                        KV("VWAP", if (qq.vwap > 0) qq.vwap.px() else "—", modifier = Modifier.weight(1f))
                        KV("Volume", if (qq.volume > 0) compact(qq.volume.toDouble()) else "—", modifier = Modifier.weight(1f))
                        KV("vs 20D avg", r?.rvol?.let { "%.1fx".format(it) } ?: "—", modifier = Modifier.weight(1f))
                    }
                }
                if (r?.tags?.isNotEmpty() == true) {
                    Spacer(Modifier.height(8.dp))
                    Label(r.tags.joinToString(" · "))
                }
            }

            // ---- chart
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("15m", "1h", "1D", "1W").forEach { tf ->
                        FilterChip(selected = ui.tf == tf, onClick = { vm.load(sym, tf) }, label = { Text(tf) })
                    }
                    if (ui.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.height(8.dp))
                val levels = buildList {
                    if (ui.tf == "15m" || ui.tf == "1h") feat?.let { add(Level("PDH", it.ph, Palette.Buy)); add(Level("PDL", it.pl, Palette.Sell)) }
                    val intraTf = ui.tf == "15m" || ui.tf == "1h"
                    sigs.firstOrNull { (it.horizon == "Intraday") == intraTf }
                        ?.let { add(Level("Stop", it.stop, Palette.Sell)); add(Level("Target", it.target, Palette.Buy)) }
                }
                if (ui.bars.size >= 30) PriceChart(ui.bars, levels, Palette.Brand, smas = listOf(20, 50, 200),
                    visible = if (ui.tf == "1D" || ui.tf == "1W") 90 else 60)
                else if (!ui.loading) Label("Not enough candles for a chart.")
            }

            // ---- levels
            if (feat != null) AppCard {
                Text("Levels", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row {
                    KV("Prev day high", feat.ph.px(), modifier = Modifier.weight(1f))
                    KV("Prev day low", feat.pl.px(), modifier = Modifier.weight(1f))
                    KV("Prev close", feat.prevClose.px(), modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    KV("20D high", feat.high20.px(), modifier = Modifier.weight(1f))
                    KV("20D low", feat.low20.px(), modifier = Modifier.weight(1f))
                    KV("Avg day range", "%.1f%%".format(feat.rng20), modifier = Modifier.weight(1f))
                }
                if (r != null) {
                    Spacer(Modifier.height(6.dp))
                    Row {
                        KV("EMA 20D", r.ema20?.px() ?: "—", modifier = Modifier.weight(1f))
                        KV("SMA 50D", r.dma50?.px() ?: "—", modifier = Modifier.weight(1f))
                        KV("SMA 200D", r.dma200?.px() ?: "—", modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row {
                        KV("Daily RSI", r.rsi?.let { "%.0f".format(it) } ?: "—", modifier = Modifier.weight(1f))
                        KV("1-month", pct(r.ret20), changeColor(r.ret20), Modifier.weight(1f))
                        KV("vs NIFTY today", pct(r.rs), changeColor(r.rs), Modifier.weight(1f))
                    }
                }
            }

            // ---- futures
            if (pick != null) AppCard(onClick = { open(Route.Detail(sym)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Futures & F&O signal", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (pick.status == "Ready" || pick.status == "Watch") { SideTag(pick.side); Spacer(Modifier.width(6.dp)); StatusTag(pick.status) }
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    KV("Futures", if (pick.futLtp > 0) pick.futLtp.px() else "—", modifier = Modifier.weight(1f))
                    KV("Fut OI today", pick.oiChg?.let { "%+.1f%%".format(it) } ?: "—", modifier = Modifier.weight(1f))
                    KV("Score", "%.0f".format(pick.score), modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(4.dp))
                Label("${pick.buildup} · lot ${pick.lot} · tap for the full F&O signal")
            }

            // ---- stock signals
            sigs.forEach { StockSignalCard(it, sym in watch) {} }
            if (pick == null && sigs.isEmpty() && r != null) AppCard { Label("No signal on $sym right now.") }
            Disclaimer()
        }
    }
}

@Composable
private fun RangeBar(label: String, lo: Double, hi: Double, px: Double) {
    if (hi <= lo) return
    val f = ((px - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
    Column(Modifier.padding(vertical = 4.dp)) {
        Row { Label(label, Modifier.weight(1f)) }
        Spacer(Modifier.height(4.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().height(10.dp)) {
            Box(Modifier.fillMaxWidth().height(4.dp).align(Alignment.Center).clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant))
            Box(Modifier.offset(x = maxWidth * f - 5.dp).size(10.dp).clip(CircleShape).background(Palette.Brand))
        }
        Row {
            Text(lo.px(), fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Clip)
            Text(hi.px(), fontSize = 12.sp)
        }
    }
}

fun compact(v: Double): String = when {
    v >= 1e7 -> "%.2f Cr".format(v / 1e7)
    v >= 1e5 -> "%.2f L".format(v / 1e5)
    else -> "%,.0f".format(v)
}
