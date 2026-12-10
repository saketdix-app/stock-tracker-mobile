package com.saket.stockmarket

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Quote(val ltp: Double, val prevClose: Double, val open: Double, val high: Double, val low: Double,
                 val vwap: Double, val volume: Long, val hi52: Double, val lo52: Double) {
    companion object {
        fun from(q: JSONObject) = Quote(q.optDouble("ltp", 0.0), q.optDouble("close", 0.0), q.optDouble("open", 0.0),
            q.optDouble("high", 0.0), q.optDouble("low", 0.0), q.optDouble("avgPrice", 0.0), q.optLong("tradeVolume"),
            q.optDouble("52WeekHigh", 0.0), q.optDouble("52WeekLow", 0.0))
    }
}

/** A stock's momentum row (same as live/cash.py rows()). */
data class MomRow(
    val symbol: String, val name: String, val ltp: Double?, val chg: Double?, val score: Double?, val view: String,
    val tags: List<String>, val rvol: Double? = null, val rsi: Double? = null, val ret20: Double? = null,
    val vwapPct: Double? = null, val rs: Double? = null, val rangePos: Double? = null, val ema20: Double? = null,
    val dma50: Double? = null, val dma200: Double? = null, val gap: Double? = null,
)

/** A cash-market signal: one per stock and horizon, with every trigger that fired. */
data class StockSignal(
    val symbol: String, val name: String, val side: String, val horizon: String, val kinds: List<String>,
    val ltp: Double, val chg: Double, val stop: Double, val target: Double, val score: Double, val rvol: Double?,
    val why: List<String>, val fno: Boolean, val since: String = "",
) {
    val key get() = "$symbol|$horizon|$side"
}

/** An index for the Momentum tab: NIFTY 50, NIFTY 500 and the sectors. */
val MOM_INDICES = listOf(Sector("NIFTY 50", "99926000", "nifty50"), Sector("NIFTY 500", "99926004", "nifty500")) +
    Rotation.SECTORS

/**
 * Momentum score (-100 .. +100), as live/cash.py:
 *   day change 20 (±3%), relative strength vs NIFTY 50 15 (±2%), price vs VWAP 15 (±1%),
 *   trend 20 (above 20 EMA, 50 DMA, 200 DMA), daily RSI 10 ((RSI-50)/20), 1-month return 10 (±10%),
 *   position in the day range 10. Relative volume is the conviction filter for "Strong" and breakouts.
 */
object Momentum {
    private fun clip(x: Double?) = if (x == null || x.isNaN()) 0.0 else x.coerceIn(-1.0, 1.0)

    /** Share of the session gone (09:15-15:30), 0.05 .. 1; a weekend counts as a full day. */
    fun sessionFraction(t: Long): Double {
        val z = Instant.ofEpochSecond(t).atZone(IST)
        if (z.dayOfWeek.value > 5) return 1.0
        return ((secOfDay(t) - SESSION_START) / (375.0 * 60)).coerceIn(0.05, 1.0)
    }

    fun row(sym: String, name: String, q: Quote?, f: Feat?, bench: Double?, frac: Double): MomRow {
        val ltp = q?.ltp?.takeIf { it > 0 }
        val pc = q?.prevClose?.takeIf { it > 0 } ?: f?.prevClose
        if (ltp == null || pc == null) return MomRow(sym, name, ltp, null, null, "", emptyList())
        val chg = (ltp / pc - 1) * 100
        if (abs(chg) > 20) return MomRow(sym, name, ltp, chg, null, "Check", listOf("corporate action? (split / bonus)"))
        val hi = q.high.takeIf { it > 0 } ?: ltp; val lo = q.low.takeIf { it > 0 } ?: ltp
        val op = q.open.takeIf { it > 0 }; val vwap = q.vwap.takeIf { it > 0 }
        val rng = if (hi > lo) (ltp - lo) / (hi - lo) else 0.5
        val vwapPct = vwap?.let { (ltp / it - 1) * 100 }
        val rs = bench?.let { chg - it }
        val gap = op?.let { (it / pc - 1) * 100 }
        var trend: Double? = null; var rsi: Double? = null; var ret20: Double? = null; var rvol: Double? = null
        var ema20: Double? = null; var dma50: Double? = null; var dma200: Double? = null
        val tags = ArrayList<String>()
        if (f != null) {
            val a = 2.0 / 21
            ema20 = f.ema20 * (1 - a) + ltp * a
            dma50 = (f.sum49 + ltp) / (f.n49 + 1)
            dma200 = f.sum199?.let { (it + ltp) / 200 }
            val ch = ltp - f.prevClose
            val ag = (f.ag * 13 + max(ch, 0.0)) / 14; val al = (f.al * 13 + max(-ch, 0.0)) / 14
            rsi = if (al == 0.0) 100.0 else 100 - 100 / (1 + ag / al)
            ret20 = (ltp / f.c20 - 1) * 100
            val vol = q.volume
            rvol = if (vol > 0 && f.avgvol20 > 0) vol / (f.avgvol20 * frac) else null
            val parts = mutableListOf(if (ltp > ema20) 1 else -1, if (ltp > dma50) 1 else -1)
            dma200?.let { parts.add(if (ltp > it) 1 else -1) }
            trend = parts.sum().toDouble() / parts.size
            val strong = rvol != null && rvol >= 1.5
            if (ltp > f.high20 && chg > 0) tags.add("20D breakout" + if (strong) "" else " (low vol)")
            if (ltp < f.low20 && chg < 0) tags.add("20D breakdown" + if (strong) "" else " (low vol)")
            if (max(hi, ltp) >= f.hi52) tags.add("52W high") else if (ltp >= f.hi52 * 0.98) tags.add("near 52W high")
            if (min(lo, ltp) <= f.lo52) tags.add("52W low")
            if (dma200 != null && ltp > ema20 && ema20 > dma50 && dma50 > dma200) tags.add("uptrend")
            if (dma200 != null && ltp < ema20 && ema20 < dma50 && dma50 < dma200) tags.add("downtrend")
            if (rsi >= 75) tags.add("overbought") else if (rsi <= 25) tags.add("oversold")
            if (rvol != null && rvol >= 2) tags.add("volume x%.1f".format(rvol))
        }
        if (gap != null && abs(gap) >= 2) tags.add((if (gap > 0) "gap up " else "gap down ") + "%+.1f%%".format(gap))
        val score = 20 * clip(chg / 3) + 15 * clip((rs ?: 0.0) / 2) + 15 * clip(vwapPct ?: 0.0) + 20 * (trend ?: 0.0) +
            10 * clip(((rsi ?: 50.0) - 50) / 20) + 10 * clip((ret20 ?: 0.0) / 10) + 10 * (2 * rng - 1)
        val conviction = rvol != null && rvol >= 1.2
        val view = when {
            score >= 50 && conviction -> "Strong bullish"
            score >= 25 -> "Bullish"
            score <= -50 && conviction -> "Strong bearish"
            score <= -25 -> "Bearish"
            else -> "Neutral"
        }
        return MomRow(sym, name, ltp, chg, Math.round(score * 10) / 10.0, view, tags, rvol, rsi, ret20, vwapPct, rs, rng,
            ema20, dma50, dma200, gap)
    }

    /** Did a series cross `level` between bar i-1 and bar i? +1 up, -1 down, 0 no. */
    fun crossed(v: DoubleArray, i: Int, level: Double = 0.0): Int {
        if (i < 1 || i >= v.size || v[i].isNaN() || v[i - 1].isNaN()) return 0
        return if (v[i - 1] < level && v[i] >= level) 1 else if (v[i - 1] > level && v[i] <= level) -1 else 0
    }

    /**
     * Intraday and swing signals from a momentum row.
     * Intraday: 20D breakout / breakdown on volume (RVOL >= 1.5), new 52W high / low, gap held vs VWAP,
     *   15m MACD crossing its signal line or 15m RSI crossing 60 / 40 on the last completed candle (F&O stocks);
     *   needs a momentum score of at least +25 (long) or -25 (short).
     *   Stop: half the 20-day average daily range; target 2x the risk.
     * Swing: daily MACD crossing its signal line or daily RSI crossing 60 / 40 today (with today's price),
     *   or a 20D breakout / breakdown on volume, on the right side of the 50 DMA.
     *   Stop: 1.5x the 20-day average daily range; target 2x the risk.
     */
    fun signals(r: MomRow, f: Feat?, daily: List<Bar>?, m15: List<Bar>?, fno: Boolean): List<StockSignal> {
        val ltp = r.ltp ?: return emptyList(); val chg = r.chg ?: return emptyList()
        val score = r.score ?: return emptyList()
        if (f == null) return emptyList()
        val out = ArrayList<StockSignal>()
        val vol = (r.rvol ?: 0.0) >= 1.5
        fun has(t: String) = r.tags.any { it == t }

        // ---- intraday
        for (d in listOf(1, -1)) {
            val trig = ArrayList<String>()
            if (d == 1) {
                if (has("20D breakout") && vol) trig.add("20D breakout")
                if (has("52W high") && chg > 0) trig.add("52W high")
                if ((r.gap ?: 0.0) >= 2 && (r.vwapPct ?: 0.0) > 0) trig.add("Gap up held")
            } else {
                if (has("20D breakdown") && vol) trig.add("20D breakdown")
                if (has("52W low") && chg < 0) trig.add("52W low")
                if ((r.gap ?: 0.0) <= -2 && (r.vwapPct ?: 0.0) < 0) trig.add("Gap down held")
            }
            if (m15 != null && m15.size >= 40) {
                val done = m15.dropLast(1)  // the last bar is still forming
                val c = DoubleArray(done.size) { done[it].c }
                val m = Ind.macd(c); val rs = Ind.rsiSeries(c); val i = c.size - 1
                if (crossed(m.hist, i) == d) trig.add("15m MACD cross")
                if (crossed(rs, i, if (d == 1) 60.0 else 40.0) == d) trig.add(if (d == 1) "15m RSI above 60" else "15m RSI below 40")
            }
            if (trig.isNotEmpty() && d * score >= 25) out.add(make(r, f, d, "Intraday", trig, 0.5, fno))
        }

        // ---- swing
        if (daily != null && daily.size >= 60) {
            val c = DoubleArray(daily.size + 1) { if (it < daily.size) daily[it].c else ltp }
            val m = Ind.macd(c); val rs = Ind.rsiSeries(c); val i = c.size - 1
            for (d in listOf(1, -1)) {
                val trig = ArrayList<String>()
                if (crossed(m.hist, i) == d) trig.add("Daily MACD cross")
                if (crossed(rs, i, if (d == 1) 60.0 else 40.0) == d) trig.add(if (d == 1) "Daily RSI above 60" else "Daily RSI below 40")
                if (d == 1 && has("20D breakout") && vol) trig.add("20D breakout")
                if (d == -1 && has("20D breakdown") && vol) trig.add("20D breakdown")
                val side = r.dma50?.let { d * (ltp - it) > 0 } ?: false
                if (trig.isNotEmpty() && side && d * score > 0) out.add(make(r, f, d, "Swing", trig, 1.5, fno))
            }
        }
        return out
    }

    private fun make(r: MomRow, f: Feat, d: Int, horizon: String, trig: List<String>, k: Double, fno: Boolean): StockSignal {
        val ltp = r.ltp!!
        val risk = ltp * f.rng20 / 100 * k
        val why = ArrayList(trig)
        r.rvol?.let { why.add("RVOL %.1fx".format(it)) }
        r.rs?.let { why.add("vs NIFTY %+.1f%%".format(it)) }
        r.vwapPct?.let { why.add((if (it >= 0) "above" else "below") + " VWAP %+.2f%%".format(it)) }
        r.rsi?.let { why.add("daily RSI %.0f".format(it)) }
        r.tags.filter { it == "uptrend" || it == "downtrend" }.forEach { why.add(it) }
        return StockSignal(r.symbol, r.name, if (d == 1) "LONG" else "SHORT", horizon, trig, ltp, r.chg!!,
            ltp - d * risk, ltp + d * 2 * risk, r.score!!, r.rvol, why, fno)
    }

    /** Weekly candles from daily (weeks end on Friday). */
    fun weekly(d: List<Bar>): List<Bar> {
        val out = ArrayList<Bar>()
        var wk: java.time.LocalDate? = null
        for (b in d) {
            val w = Rotation.weekEnd(Instant.ofEpochSecond(b.t).atZone(IST).toLocalDate())
            if (w != wk || out.isEmpty()) { out.add(Bar(b.t, b.o, b.h, b.l, b.c, b.v)); wk = w }
            else out.last().apply { h = max(h, b.h); l = min(l, b.l); c = b.c; v += b.v }
        }
        return out
    }

    /** Hourly candles from 15m (four 15m candles per hour from 09:15). */
    fun hourly(m15: List<Bar>): List<Bar> {
        val out = ArrayList<Bar>()
        var key = -1L
        for (b in m15) {
            val k = b.t - (secOfDay(b.t) - SESSION_START) % 3600
            if (k != key || out.isEmpty()) { out.add(Bar(k, b.o, b.h, b.l, b.c, b.v)); key = k }
            else out.last().apply { h = max(h, b.h); l = min(l, b.l); c = b.c; v += b.v }
        }
        return out
    }
}

/**
 * The cash market: index members (NIFTY 50, NIFTY 500, sectors), every NSE equity for Search, live quotes
 * for NIFTY 500 + the watchlist (once a minute), daily history (cached per day), momentum rows and signals.
 * F&O stocks get their quotes and history from the Engine, which pushes them in.
 */
class Cash(private val dir: File, private val api: () -> Angel?, private val err: (String) -> Unit,
           private val demo: Boolean, private val watch: () -> Set<String>) {
    val members = ConcurrentHashMap<String, List<String>>()
    val names = ConcurrentHashMap<String, String>()
    @Volatile var equities: Map<String, String> = emptyMap()
    val quotes = ConcurrentHashMap<String, Quote>()
    val daily = ConcurrentHashMap<String, List<Bar>>()
    val feat = ConcurrentHashMap<String, Feat>()
    val fno: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile var histStatus = "not loaded"
    @Volatile var rows: Map<String, MomRow> = emptyMap(); private set
    @Volatile var signals: List<StockSignal> = emptyList(); private set
    private val since = ConcurrentHashMap<String, String>()
    private val seenFile get() = File(dir, "alerts_${todayIst()}.json")
    private val seen: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var primed = false
    private val chartCache = ConcurrentHashMap<String, Pair<Long, List<Bar>>>()

    val tracked get() = (members["NIFTY 500"] ?: emptyList()).toSet() + watch()

    fun loadMembers() {
        val f = File(dir, "index_${todayIst()}.json")
        val cache = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject().put("m", JSONObject()).put("n", JSONObject()))
        dir.listFiles { x -> (x.name.startsWith("index_") || x.name.startsWith("members_")) && x.name != f.name }?.forEach { it.delete() }
        runCatching { dir.listFiles { x -> x.name.startsWith("alerts_") && x.name != seenFile.name }?.forEach { it.delete() } }
        runCatching { JSONArray(seenFile.readText()).let { a -> (0 until a.length()).forEach { seen.add(a.getString(it)) } } }
        val m = cache.getJSONObject("m"); val n = cache.getJSONObject("n")
        for (ix in MOM_INDICES) {
            val list = m.optJSONArray(ix.name)?.let { a -> (0 until a.length()).map { a.getString(it) } }
                ?: runCatching { Nse.members(ix.file) }.onFailure { err("Index list ${ix.label}: ${it.message}") }.getOrNull()
                    ?.also { l -> m.put(ix.name, JSONArray(l.map { it.first })); l.forEach { (s, nm) -> n.put(s, nm) } }
                    ?.map { it.first } ?: continue
            members[ix.name] = list
        }
        n.keys().forEach { k -> names[k] = n.getString(k) }
        runCatching { f.writeText(cache.toString()) }
    }

    // ------------------------------------------------------------------ quotes
    fun poll() {
        val a = api() ?: return
        val toks = tracked.filter { it !in fno }.mapNotNull { s -> equities[s]?.let { it to s } }.toMap()
        if (toks.isEmpty()) return
        for (q in a.quotes("NSE", toks.keys.toList())) {
            val s = toks[q.optString("symbolToken")] ?: continue
            quotes[s] = Quote.from(q)
        }
    }

    // ------------------------------------------------------------------ daily history
    fun loadHistory(running: () -> Boolean) {
        val a = api() ?: return
        val file = File(dir, "cashdaily_${todayIst()}.json")
        val cache = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
        dir.listFiles { x -> x.name.startsWith("cashdaily_") && x.name != file.name }?.forEach { it.delete() }
        val todo = tracked.filter { it !in fno && !daily.containsKey(it) }.sorted()
        var done = 0; var dirty = 0
        for (s in todo) {
            if (!running()) break
            histStatus = "loading daily history ${done}/${todo.size}"
            val raw = cache.optJSONArray(s) ?: runCatching {
                a.candles("NSE", equities[s] ?: throw IOException("no token"), "ONE_DAY", 400)
            }.onFailure { if (done < 3) err("Daily $s: ${it.message}") }.getOrNull()?.also { cache.put(s, it); dirty++ }
            raw?.let { setDaily(s, parseBars(it)) }
            done++
            if (dirty >= 25) { runCatching { file.writeText(cache.toString()) }; dirty = 0 }
        }
        runCatching { file.writeText(cache.toString()) }
        histStatus = "ready (${daily.size} stocks)"
    }

    /** Keeps completed sessions only (today's comes from the live quote). */
    fun setDaily(s: String, bars: List<Bar>) {
        val today = Ind.dayOf(System.currentTimeMillis() / 1000)
        val d = bars.filter { Ind.dayOf(it.t) < today }
        if (d.size >= 21) { daily[s] = d; feat[s] = Feat(d) }
    }

    /** Daily history for one stock now (Search, watchlist). */
    fun ensureDaily(s: String) {
        if (daily.containsKey(s) || demo) return
        val a = api() ?: return
        val tok = equities[s] ?: return
        runCatching { setDaily(s, parseBars(a.candles("NSE", tok, "ONE_DAY", 400))) }.onFailure { err("Daily $s: ${it.message}") }
    }

    // ------------------------------------------------------------------ compute
    fun compute(bench: Double?, m15: (String) -> List<Bar>?, onSignal: (StockSignal, Boolean) -> Unit) {
        val frac = Momentum.sessionFraction(System.currentTimeMillis() / 1000)
        val r = HashMap<String, MomRow>()
        val sig = ArrayList<StockSignal>()
        val w = watch()
        val now = ZonedDateTime.now(IST).toLocalTime().toString().take(5)
        for (s in tracked + fno) {
            val row = Momentum.row(s, names[s] ?: "", quotes[s], feat[s], bench, frac)
            r[s] = row
            for (x in Momentum.signals(row, feat[s], daily[s], if (s in fno) m15(s) else null, s in fno)) {
                val t = since.getOrPut(x.key) { now }
                sig.add(x.copy(since = t))
            }
        }
        rows = r
        signals = sig.sortedByDescending { abs(it.score) }
        // Alerts: once per stock, horizon and side per day. Signals already there when history finishes loading are not alerted.
        val ready = histStatus.startsWith("ready") || demo
        var changed = false
        for (x in signals) if (seen.add(x.key)) { changed = true; if (primed) onSignal(x, x.symbol in w) }
        if (ready) primed = true
        if (changed) runCatching { seenFile.writeText(JSONArray(seen.toList()).toString()) }
    }

    // ------------------------------------------------------------------ charts for Search
    /** Candles for the stock page: 15m (10 days), 1h (60 days), 1D (400 days), 1W (from 1000 days of daily). */
    fun chart(s: String, tf: String, fnoBars: List<Bar>?): List<Bar> {
        val key = "$s|$tf"
        chartCache[key]?.let { (t, b) -> if (System.currentTimeMillis() - t < (if (tf == "15m" || tf == "1h") 60_000 else 900_000)) return b }
        val bars = if (demo) demoChart(s, tf, fnoBars) else {
            val a = api() ?: throw IOException("start the app to load charts")
            val tok = equities[s] ?: throw IOException("unknown stock")
            when (tf) {
                "15m" -> parseBars(a.candles("NSE", tok, "FIFTEEN_MINUTE", 10))
                "1h" -> parseBars(a.candles("NSE", tok, "ONE_HOUR", 60))
                "1W" -> Momentum.weekly(parseBars(a.candles("NSE", tok, "ONE_DAY", 1000)))
                else -> parseBars(a.candles("NSE", tok, "ONE_DAY", 400))
            }
        }
        chartCache[key] = System.currentTimeMillis() to bars
        return bars
    }

    /** A fresh quote for one stock (Search). */
    fun quote(s: String): Quote? {
        quotes[s]?.let { if (!demo || it.ltp > 0) return it }
        if (demo) return null
        val a = api() ?: return null
        val tok = equities[s] ?: return null
        return runCatching { a.quotes("NSE", listOf(tok)).firstOrNull()?.let { Quote.from(it) } }.getOrNull()?.also { quotes[s] = it }
    }

    // ------------------------------------------------------------------ demo
    private val rnd = kotlin.random.Random(7)

    fun demoInit(specs: List<Demo.Spec>) {
        val all = specs.map { it.name to it.sector } + Demo.CASH.map { it.name to it.sector }
        members["NIFTY 500"] = all.map { it.first }
        members["NIFTY 50"] = all.map { it.first }.filterIndexed { i, _ -> i % 2 == 0 }
        for (sec in Rotation.SECTORS) members[sec.name] = all.filter { it.second == sec.name }.map { it.first }
        all.forEach { (s, _) -> names[s] = s.lowercase().replaceFirstChar { it.uppercase() } + " Ltd (demo)" }
        equities = all.mapIndexed { i, (s, _) -> s to "C$i" }.toMap()
        for (c in Demo.CASH) {
            val d = Demo.daily(rnd, c.price, c.role * 0.0015 + rnd.nextDouble(-0.0005, 0.0005))
            setDaily(c.name, d)
            val pc = d.last().c
            val px = pc * (1 + c.role * 0.025 + rnd.nextDouble(-0.006, 0.006))
            val hi = max(pc, px) * 1.004; val lo = min(pc, px) * 0.996
            quotes[c.name] = Quote(px, pc, pc * (1 + c.role * 0.004), hi, lo, (hi + lo + px) / 3,
                ((feat[c.name]?.avgvol20 ?: 1e6) * (if (c.role != 0) 2.2 else 0.7)).toLong(), feat[c.name]!!.hi52, feat[c.name]!!.lo52)
        }
        histStatus = "ready (demo)"
    }

    fun demoTick() {
        for (c in Demo.CASH) quotes.computeIfPresent(c.name) { _, q ->
            val px = q.ltp * (1 + c.role * 0.0002 + rnd.nextDouble(-0.001, 0.001))
            q.copy(ltp = px, high = max(q.high, px), low = min(q.low, px), volume = q.volume + 5_000)
        }
    }

    private fun demoChart(s: String, tf: String, fnoBars: List<Bar>?): List<Bar> {
        val d = daily[s] ?: emptyList()
        val q = quotes[s]
        val todayBar = q?.let { Bar(System.currentTimeMillis() / 1000, it.open, it.high, it.low, it.ltp, it.volume) }
        return when (tf) {
            "15m" -> fnoBars ?: demo15(s)
            "1h" -> Momentum.hourly(fnoBars ?: demo15(s))
            "1W" -> Momentum.weekly(d + listOfNotNull(todayBar))
            else -> d + listOfNotNull(todayBar)
        }
    }

    private fun demo15(s: String): List<Bar> {
        val q = quotes[s] ?: return emptyList()
        val now = System.currentTimeMillis() / 1000
        val start = now - now % 900 - 899 * 120L
        var px = q.prevClose * 0.98
        return (0 until 120).map { i ->
            val o = px; px *= 1 + (q.ltp / (q.prevClose * 0.98) - 1) / 120 + rnd.nextDouble(-0.002, 0.002)
            Bar(start + i * 900L, o, max(o, px) * 1.001, min(o, px) * 0.999, px, 20_000)
        }
    }

    companion object {
        fun parseBars(a: JSONArray): List<Bar> = (0 until a.length()).mapNotNull { i ->
            val r = a.optJSONArray(i) ?: return@mapNotNull null
            Bar(OffsetDateTime.parse(r.getString(0)).toEpochSecond(), r.getDouble(1), r.getDouble(2), r.getDouble(3),
                r.getDouble(4), r.optLong(5))
        }
    }
}
