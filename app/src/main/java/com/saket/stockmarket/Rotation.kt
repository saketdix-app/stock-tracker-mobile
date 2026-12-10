package com.saket.stockmarket

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import kotlin.math.sqrt

/** A sector index: NSE name, Angel One index token, NSE constituent file id. */
data class Sector(val name: String, val token: String, val file: String) {
    val label get() = if (name.removePrefix("NIFTY ").all { it.isDigit() }) name   // NIFTY 50, NIFTY 500 keep their names
        else name.removePrefix("NIFTY ").replace("FINANCIAL SERVICES", "FIN SERVICES").replace("INFRASTRUCTURE", "INFRA")
}

/**
 * Sector rotation (same maths as the Mac app's live/rotation.py, weekly, N = 10):
 *   RS = 100 * sector / NIFTY 50, smoothed (3 EMA); RS-Ratio = 100 + z-score of RS over N weeks;
 *   RS-Momentum = 100 + z-score of the (3 EMA smoothed) change of RS-Ratio.
 *   Leading (ratio >= 100, momentum >= 100), Weakening, Lagging, Improving.
 */
object Rotation {
    // Most specific sector first, so a private bank maps to BANK rather than FIN SERVICES (as in live/picks.py)
    val SECTORS = listOf(
        Sector("NIFTY PSU BANK", "99926025", "niftypsubank"), Sector("NIFTY BANK", "99926009", "niftybank"),
        Sector("NIFTY IT", "99926008", "niftyit"), Sector("NIFTY PHARMA", "99926023", "niftypharma"),
        Sector("NIFTY AUTO", "99926029", "niftyauto"), Sector("NIFTY FMCG", "99926021", "niftyfmcg"),
        Sector("NIFTY METAL", "99926030", "niftymetal"), Sector("NIFTY REALTY", "99926018", "niftyrealty"),
        Sector("NIFTY ENERGY", "99926020", "niftyenergy"), Sector("NIFTY MEDIA", "99926031", "niftymedia"),
        Sector("NIFTY FINANCIAL SERVICES", "99926037", "niftyfinance"), Sector("NIFTY INFRASTRUCTURE", "99926019", "niftyinfra"),
        Sector("NIFTY CPSE", "99926041", "niftycpse"), Sector("NIFTY PSE", "99926024", "niftypse"),
    )
    const val WEEKS = 10

    fun quadrant(rsr: Double, rsm: Double) = if (rsr >= 100) (if (rsm >= 100) "Leading" else "Weakening")
                                             else (if (rsm >= 100) "Improving" else "Lagging")

    /** pandas ewm(span, adjust=False) that starts at the first non-NaN value. */
    fun ewm(x: DoubleArray, span: Int): DoubleArray {
        val a = 2.0 / (span + 1)
        val out = DoubleArray(x.size) { Double.NaN }
        var prev = Double.NaN
        for (i in x.indices) {
            if (x[i].isNaN()) { out[i] = prev; continue }
            prev = if (prev.isNaN()) x[i] else a * x[i] + (1 - a) * prev
            out[i] = prev
        }
        return out
    }

    /** z-score of each value against the trailing window of n values (pandas rolling(n), std ddof = 1). */
    private fun zscore(x: DoubleArray, n: Int): DoubleArray = DoubleArray(x.size) { i ->
        if (i < n - 1) return@DoubleArray Double.NaN
        val w = (i - n + 1..i).map { x[it] }
        if (w.any { it.isNaN() }) return@DoubleArray Double.NaN
        val m = w.average()
        val sd = sqrt(w.sumOf { (it - m) * (it - m) } / (n - 1))
        100 + (x[i] - m) / sd
    }

    /** Returns (RS-Ratio, RS-Momentum) of the latest week, or null when there is too little history. */
    fun rrg(sec: DoubleArray, bench: DoubleArray, n: Int = WEEKS): Pair<Double, Double>? {
        val len = minOf(sec.size, bench.size)
        if (len < 2 * n + 4) return null
        val s = sec.takeLast(len); val b = bench.takeLast(len)
        val rs = ewm(DoubleArray(len) { 100 * s[it] / b[it] }, 3)
        val rsr = zscore(rs, n)
        val diff = DoubleArray(len) { if (it == 0 || rsr[it].isNaN() || rsr[it - 1].isNaN()) Double.NaN else rsr[it] - rsr[it - 1] }
        val roc = ewm(diff, 3)
        val rsm = zscore(roc, n)
        val valid = (0 until len).filter { !rsr[it].isNaN() && !rsm[it].isNaN() }
        if (valid.size < 4) return null
        val i = valid.last()
        return rsr[i] to rsm[i]
    }

    /** Weekly closes (weeks ending Friday, last close of each week), from daily bars plus today's live value. */
    fun weekly(daily: List<Bar>, today: Double?): DoubleArray {
        val pts = daily.map { Instant.ofEpochSecond(it.t).atZone(IST).toLocalDate() to it.c }.toMutableList()
        if (today != null && today > 0) {
            val d = todayIst()
            if (pts.isEmpty() || pts.last().first.isBefore(d)) pts.add(d to today)
        }
        val byWeek = LinkedHashMap<LocalDate, Double>()
        for ((d, c) in pts) byWeek[weekEnd(d)] = c
        return byWeek.values.toDoubleArray()
    }

    fun weekEnd(d: LocalDate): LocalDate {
        val ahead = (DayOfWeek.FRIDAY.value - d.dayOfWeek.value + 7) % 7
        return d.plusDays(ahead.toLong())
    }
}
