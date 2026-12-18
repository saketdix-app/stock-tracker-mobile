package com.saket.stockmarket

import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random

/**
 * Smart Picks: the two rules that held up in testing (same as the Mac app's live/smart.py), instead of threshold settings.
 *
 * 1. Momentum leaders (all stocks, held about a month), buy side only. Score = return from 12 months ago to 1 month
 *    ago (the latest month skipped). Tested 2020-2026 on NIFTY 500: the top 20, refreshed every 20 trading days, beat
 *    the average stock by about 1.2% per 20 days after costs, in 5 of 7 years. The weakest stocks showed no edge as shorts.
 * 2. Opening-range breakout on F&O stocks in play, experimental. At 09:30, the top 20 F&O stocks by volume of the
 *    09:15 candle vs its average over the last 14 sessions (at least normal volume). Long if that candle closed up,
 *    short if down; entry 09:30 open, stop at the other end of the first candle, exit 15:15. 44-day test: about
 *    +0.07% a trade after 0.10% costs, 42% winners, not proven. Every pick and result is saved, so the live record builds up.
 * Signals only, not a recommendation to buy or sell.
 */
data class Leader(val symbol: String, val fno: Boolean, val mom: Double, val ltp: Double, val chg: Double,
                  val ret1m: Double, val vs200: Double, val fromHi52: Double, val rank: Int)

data class OrbPick(val symbol: String, val side: String, val rvol: Double, val entry: Double, val stop: Double,
                   val lot: Int, val time: String, var status: String = "open", var exitPx: Double? = null,
                   var exitTime: String = "", var last: Double = entry, var pnl: Double = 0.0,
                   var mfe: Double = 0.0, var mae: Double = 0.0) {
    val sign get() = if (side == "LONG") 1 else -1
    fun json(): JSONObject = JSONObject().put("symbol", symbol).put("side", side).put("rvol", rvol).put("entry", entry)
        .put("stop", stop).put("lot", lot).put("time", time).put("status", status).put("exit_px", exitPx ?: JSONObject.NULL)
        .put("exit_time", exitTime).put("last", last).put("pnl", pnl).put("mfe", mfe).put("mae", mae)

    companion object {
        fun from(j: JSONObject) = OrbPick(j.getString("symbol"), j.getString("side"), j.getDouble("rvol"),
            j.getDouble("entry"), j.getDouble("stop"), j.optInt("lot"), j.optString("time"), j.optString("status", "open"),
            if (j.isNull("exit_px")) null else j.getDouble("exit_px"), j.optString("exit_time"), j.optDouble("last"),
            j.optDouble("pnl"), j.optDouble("mfe"), j.optDouble("mae"))
    }
}

data class OrbDay(val day: String, val trades: Int, val avgNet: Double, val winPct: Double, val stopped: Int)

object SmartRules {
    const val LOOKBACK = 252; const val SKIP = 21
    const val ORB_TOP = 20; const val ORB_MIN_RVOL = 1.0; const val ORB_BASE_DAYS = 14; const val COST = 0.10
    const val FIRST = 9 * 3600 + 15 * 60; const val EXIT = 15 * 3600 + 15 * 60

    /** 12-1 momentum, %, from completed daily bars; null without a year of history. */
    fun momentum(d: List<Bar>): Double? =
        if (d.size < LOOKBACK + 1) null else (d[d.size - 1 - SKIP].c / d[d.size - 1 - LOOKBACK].c - 1) * 100

    fun leaders(daily: Map<String, List<Bar>>, ltpOf: (String) -> Double?, fno: Set<String>): List<Leader> {
        val rows = daily.mapNotNull { (s, d) ->
            val m = momentum(d) ?: return@mapNotNull null
            val prev = d.last().c
            val ltp = ltpOf(s)?.takeIf { it > 0 } ?: prev
            val sma200 = d.takeLast(200).map { it.c }.average()
            val hi52 = maxOf(d.takeLast(252).maxOf { it.h }, ltp)
            Leader(s, s in fno, m, ltp, (ltp / prev - 1) * 100, (ltp / d[d.size - 22].c - 1) * 100,
                (ltp / sma200 - 1) * 100, (ltp / hi52 - 1) * 100, 0)
        }.sortedByDescending { it.mom }
        return rows.mapIndexed { i, r -> r.copy(rank = i + 1) }
    }

    /** Average volume of the 09:15 candle over the last 14 earlier sessions (needs 8+). */
    fun firstBarBase(bars: List<Bar>, today: Long): Double? {
        val v = bars.filter { secOfDay(it.t) == FIRST && Ind.dayOf(it.t) < today && it.v > 0 }.takeLast(ORB_BASE_DAYS).map { it.v }
        return if (v.size >= 8) v.average() else null
    }

    /** The 09:30 list: (symbol, today's bars, previous-session bars, lot) -> top picks; empty until enough first candles. */
    fun pick(stocks: Map<String, Pair<List<Bar>, Int>>, today: Long, now: Long): List<OrbPick> {
        val cand = stocks.mapNotNull { (s, v) ->
            val (bars, lot) = v
            val base = firstBarBase(bars, today) ?: return@mapNotNull null
            val todays = bars.filter { Ind.dayOf(it.t) == today && secOfDay(it.t) >= FIRST }
            if (todays.size < 2 || secOfDay(todays[0].t) != FIRST) return@mapNotNull null
            val f = todays[0]
            if (f.c == f.o || f.v <= 0) return@mapNotNull null
            val rvol = f.v / base
            if (rvol < ORB_MIN_RVOL) return@mapNotNull null
            val long = f.c > f.o
            OrbPick(s, if (long) "LONG" else "SHORT", rvol, todays[1].o, if (long) f.l else f.h, lot,
                Instant.ofEpochSecond(now).atZone(IST).toLocalTime().withNano(0).toString(), last = todays.last().c)
        }
        return if (cand.size < 5) emptyList() else cand.sortedByDescending { it.rvol }.take(ORB_TOP)
    }

    /** Updates one open pick with bars after entry and the live price; true if it changed status. */
    fun track(p: OrbPick, after: List<Bar>, ltp: Double, now: Long): Boolean {
        if (p.status != "open" || ltp <= 0) return false
        val hi = (after.map { it.h } + ltp).max(); val lo = (after.map { it.l } + ltp).min()
        p.last = ltp
        p.mfe = maxOf(p.mfe, p.sign * ((if (p.sign > 0) hi else lo) / p.entry - 1) * 100)
        p.mae = minOf(p.mae, p.sign * ((if (p.sign > 0) lo else hi) / p.entry - 1) * 100)
        val time = Instant.ofEpochSecond(now).atZone(IST).toLocalTime().withNano(0).toString()
        var closed = false
        if ((p.sign > 0 && lo <= p.stop) || (p.sign < 0 && hi >= p.stop)) {
            p.status = "stopped"; p.exitPx = p.stop; p.exitTime = time; closed = true
        } else if (secOfDay(now) >= EXIT) {
            p.status = "closed 15:15"; p.exitPx = ltp; p.exitTime = time; closed = true
        }
        p.pnl = p.sign * ((p.exitPx ?: p.last) / p.entry - 1) * 100
        return closed
    }
}

/** Opening-range picks for today, saved as orb_<date>.json in the app's files, plus the record of earlier days. */
class OrbBook(private val dir: File) {
    var day: LocalDate? = null; private set
    var picks: List<OrbPick> = emptyList(); private set

    fun forDay(d: LocalDate) {
        if (day == d) return
        day = d
        picks = runCatching {
            val j = JSONObject(File(dir, "orb_$d.json").readText())
            j.keys().asSequence().map { OrbPick.from(j.getJSONObject(it)) }.sortedByDescending { it.rvol }.toList()
        }.getOrDefault(emptyList())
    }

    fun set(list: List<OrbPick>) { picks = list; save() }

    fun save() {
        val d = day ?: return
        val j = JSONObject(); picks.forEach { j.put(it.symbol, it.json()) }
        runCatching { File(dir, "orb_$d.json").writeText(j.toString()) }
    }

    fun record(): List<OrbDay> = (dir.listFiles { f -> f.name.matches(Regex("orb_\\d{4}-\\d\\d-\\d\\d\\.json")) } ?: emptyArray())
        .sortedByDescending { it.name }.mapNotNull { f ->
            val j = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return@mapNotNull null
            val done = j.keys().asSequence().map { OrbPick.from(j.getJSONObject(it)) }.filter { it.status != "open" }.toList()
            if (done.isEmpty()) null else {
                val net = done.map { it.pnl - SmartRules.COST }
                OrbDay(f.name.substring(4, 14), done.size, net.average(), 100.0 * net.count { it > 0 } / net.size,
                    done.count { it.status == "stopped" })
            }
        }

    /** Demo mode: a made-up list so the screen can be tried without keys. */
    fun demo(stocks: Map<String, Stock>, rnd: Random) {
        if (picks.isNotEmpty()) return
        picks = stocks.values.filter { it.ltp > 0 }.shuffled(rnd).take(ORB_DEMO).mapIndexed { i, s ->
            val long = rnd.nextBoolean(); val e = s.ltp * (1 + rnd.nextDouble(-0.006, 0.006))
            val st = e * (1 - (if (long) 1 else -1) * rnd.nextDouble(0.004, 0.012))
            OrbPick(s.u.name, if (long) "LONG" else "SHORT", 6.0 - i * 0.25, e, st, s.u.futures.firstOrNull()?.lot ?: 0, "09:30:05")
        }
    }

    companion object { const val ORB_DEMO = 14 }
}
