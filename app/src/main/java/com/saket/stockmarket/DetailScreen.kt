package com.saket.stockmarket

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PART_NAMES = linkedMapOf("buildup" to "OI build-up", "macd" to "MACD", "rsi" to "RSI", "sma" to "vs SMA 20D",
    "vwap" to "vs VWAP", "rvol" to "Relative volume", "disp" to "Day move", "trend" to "Daily trend",
    "sector" to "Sector rotation", "market" to "Market direction")

@Composable
fun DetailScreen(symbol: String, snap: Snapshot, onBack: () -> Unit) {
    val p = snap.picks.firstOrNull { it.symbol == symbol }
    val zone = snap.zones.lastOrNull { it.symbol == symbol }
    val bars = remember(snap.updatedAt) { Hub.engine?.barsOf(symbol) ?: emptyList() }
    Scaffold(topBar = {
        BackBar(symbol, p?.let { "${it.ltp.px()}  ${pct(it.chg)}" + if (it.sector.isNotEmpty()) "  · ${it.sector}" else "" } ?: "",
            onBack = onBack)
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DemoBanner(snap.demo)
            if (p == null) { AppCard { Label("No data for $symbol yet.") }; return@Column }
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { SideTag(p.side); StatusTag(p.status) }
                        Spacer(Modifier.height(4.dp))
                        Label("${p.buildup}${p.oiChg?.let { " · fut OI %+.1f%%".format(it) } ?: ""}")
                        p.rsi?.let { Label("15m RSI %.0f".format(it)) }
                    }
                    ScoreRing(p.score, 56.dp)
                }
                Spacer(Modifier.height(10.dp))
                Row {
                    // Once in a zone, show the levels being tracked; before that, the live signal's
                    KV("Entry", (zone?.entry ?: p.ltp).px(), modifier = Modifier.weight(1f))
                    KV(if (zone != null && zone.trail != zone.stop) "Stop (moved)" else "Stop",
                        (zone?.trail ?: p.stop)?.px() ?: "—", Palette.Sell, Modifier.weight(1f))
                    KV("Target", (zone?.target ?: p.target)?.px() ?: "—", Palette.Buy, Modifier.weight(1f))
                    KV("R:R", (zone?.rr ?: p.rr)?.let { "%.1f".format(it) } ?: "—", modifier = Modifier.weight(1f))
                }
                if (zone != null) {
                    Spacer(Modifier.height(8.dp)); Hairline(); Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("In zone since ${zone.time.substring(11, 16)} at ${zone.entry.px()}", Modifier.weight(1f))
                        if (zone.exit.isEmpty()) Tag("HOLD", sideColor(zone.side)) else Tag("EXIT: ${zone.exit}", Palette.Muted)
                        Spacer(Modifier.width(6.dp))
                        Text("%+.2f%%".format(zone.pnl), color = changeColor(zone.pnl), fontWeight = FontWeight.Bold)
                    }
                }
            }

            AppCard {
                Text("15m chart", fontWeight = FontWeight.Bold)
                Label("Entry, stop and target lines; MACD (12, 26, 9) and RSI (14) below")
                Spacer(Modifier.height(8.dp))
                if (bars.size < 30) Label("Candles are still loading.")
                else PriceChart(bars, listOfNotNull(Level("Entry", zone?.entry ?: p.ltp, Palette.Brand),
                    (zone?.trail ?: p.stop)?.let { Level("Stop", it, Palette.Sell) },
                    (zone?.target ?: p.target)?.let { Level("Target", it, Palette.Buy) }), sideColor(p.side))
            }

            AppCard {
                Text("Why", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                p.why.split("; ").filter { it.isNotBlank() }.forEach { Text("•  $it", fontSize = 14.sp) }
                if (p.avoid.isNotEmpty()) Text("Avoid: ${p.avoid}", fontSize = 14.sp, color = Palette.Sell)
            }

            AppCard {
                Text("Score breakdown", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                PART_NAMES.forEach { (k, name) ->
                    val w = Engine.WEIGHTS[k] ?: return@forEach
                    val v = (p.parts[k] ?: 0.0).coerceIn(0.0, 1.0)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                        Text(name, fontSize = 13.sp, modifier = Modifier.width(130.dp))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(v.toFloat()).clip(RoundedCornerShape(4.dp))
                                .background(sideColor(p.side)))
                        }
                        Text("%.1f / %d".format(v * w, w), fontSize = 12.sp, modifier = Modifier.width(70.dp).padding(start = 8.dp))
                    }
                }
            }

            AppCard {
                Text("Exit rules", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                listOf("Stop: exit when the price reaches the stop.",
                    "At 1R in profit the stop moves to entry; at 2R it trails to 1R.",
                    "Target: exit at the target.",
                    "MACD reversal: exit if the 15m MACD line crosses 0 against the trade (after the first 15 minutes).",
                    "Time: exit at 15:15 at the latest.").forEach { Text("•  $it", fontSize = 14.sp) }
            }
            Disclaimer()
        }
    }
}

/** A level line on the chart: label, price, colour. */
data class Level(val label: String, val price: Double, val color: Color)

private val SMA_COLORS = mapOf(20 to Color(0xFF2563EB), 50 to Color(0xFFD97706), 200 to Color(0xFF7C3AED))

/** Candles (last `visible` bars) with level lines and optional SMAs, then MACD and RSI panes. Drawn on a Canvas (offline). */
@Composable
fun PriceChart(all: List<Bar>, levels: List<Level>, rsiColor: Color, smas: List<Int> = emptyList(), visible: Int = 60) {
    val closes = all.map { it.c }.toDoubleArray()
    val m = Ind.macd(closes)
    val rsi = Ind.rsiSeries(closes)
    val n = minOf(visible, all.size)
    val from = all.size - n
    val bars = all.subList(from, all.size)
    val sma = smas.filter { all.size >= it }.associateWith { p ->
        DoubleArray(all.size) { i -> if (i < p - 1) Double.NaN else (i - p + 1..i).sumOf { closes[it] } / p }
    }
    val grid = MaterialTheme.colorScheme.outlineVariant
    val text = MaterialTheme.colorScheme.onSurfaceVariant
    val inView = sma.values.flatMap { a -> (from until all.size).map { a[it] } }.filter { !it.isNaN() }
    val lo = (listOf(bars.minOf { it.l }) + levels.map { it.price } + inView).min()
    val hi = (listOf(bars.maxOf { it.h }) + levels.map { it.price } + inView).max()

    Canvas(Modifier.fillMaxWidth().height(220.dp)) {
        val pad = (hi - lo) * 0.04 + 1e-9
        val y = { v: Double -> (size.height * (1 - (v - lo + pad) / (hi - lo + 2 * pad))).toFloat() }
        val cw = size.width / n
        for (g in 1..3) drawLine(grid, Offset(0f, size.height * g / 4), Offset(size.width, size.height * g / 4), 1f)
        bars.forEachIndexed { i, b ->
            val c = if (b.c >= b.o) Palette.Buy else Palette.Sell
            val x = cw * i + cw / 2
            drawLine(c, Offset(x, y(b.h)), Offset(x, y(b.l)), 1.5f)
            val top = y(maxOf(b.o, b.c)); val bot = y(minOf(b.o, b.c))
            drawRect(c, Offset(x - cw * 0.35f, top), Size(cw * 0.7f, maxOf(1.5f, bot - top)))
        }
        for ((p, a) in sma) series(from, all.size, a, cw, y, SMA_COLORS[p] ?: Palette.Brand)
        for (l in levels) drawLine(l.color, Offset(0f, y(l.price)), Offset(size.width, y(l.price)), 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    }
    val legend = levels.map { "${it.label} ${it.price.px()}" to it.color } + sma.keys.map { "SMA $it" to (SMA_COLORS[it] ?: Palette.Brand) }
    if (legend.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(vertical = 4.dp).horizontalScroll(rememberScrollState())) {
        legend.forEach { (t, c) ->
            Row(verticalAlignment = Alignment.CenterVertically) { Dot(c); Spacer(Modifier.width(4.dp)); Text(t, fontSize = 11.sp, color = text) }
        }
    }
    Label("MACD (12, 26, 9)")
    Canvas(Modifier.fillMaxWidth().height(80.dp)) {
        val hist = (from until all.size).map { m.hist[it] }
        val lines = (from until all.size).flatMap { listOf(m.macd[it], m.signal[it]) }
        val amp = (hist + lines).filter { !it.isNaN() }.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0 } ?: 1.0
        val y = { v: Double -> (size.height / 2 - v / amp * size.height / 2 * 0.9).toFloat() }
        val cw = size.width / n
        drawLine(grid, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1f)
        hist.forEachIndexed { i, v ->
            if (v.isNaN()) return@forEachIndexed
            val c = (if (v >= 0) Palette.Buy else Palette.Sell).copy(alpha = 0.5f)
            val top = minOf(y(v), size.height / 2); val h = kotlin.math.abs(y(v) - size.height / 2)
            drawRect(c, Offset(cw * i + cw * 0.15f, top), Size(cw * 0.7f, h))
        }
        series(from, all.size, m.macd, cw, y, Palette.Brand)
        series(from, all.size, m.signal, cw, y, Palette.Watch)
    }
    Label("RSI 14 · lines at 40 and 60" + (rsi.lastOrNull()?.takeIf { !it.isNaN() }?.let { " · now %.0f".format(it) } ?: ""))
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        val y = { v: Double -> (size.height * (1 - v / 100)).toFloat() }
        val cw = size.width / n
        for (lvl in listOf(40.0, 60.0)) drawLine(grid, Offset(0f, y(lvl)), Offset(size.width, y(lvl)), 1f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        series(from, all.size, rsi, cw, y, rsiColor)
    }
}

private fun DrawScope.series(from: Int, to: Int, v: DoubleArray, cw: Float, y: (Double) -> Float, c: Color) {
    var prev: Offset? = null
    for (i in from until to) {
        val x = v[i]
        if (x.isNaN()) { prev = null; continue }
        val pt = Offset(cw * (i - from) + cw / 2, y(x))
        prev?.let { drawLine(c, it, pt, 2.5f) }
        prev = pt
    }
}
