package com.saket.stockmarket

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Demo data: made-up prices, candles and OI for a set of F&O stocks, so every screen can be tried without
 * broker keys. A few stocks are shaped into long / short set-ups so the zones and alerts have something to show.
 * Nothing here is real market data.
 */
object Demo {
    data class Spec(val name: String, val price: Double, val lot: Int, val sector: String, val role: Int)

    // role: 1 = long set-up, -1 = short set-up, 0 = random
    val STOCKS = listOf(
        Spec("TATAELXSI", 4128.0, 100, "NIFTY IT", 1), Spec("MPHASIS", 2478.0, 275, "NIFTY IT", 1),
        Spec("INFY", 1205.0, 400, "NIFTY IT", 0), Spec("TCS", 3290.0, 175, "NIFTY IT", 0), Spec("WIPRO", 248.0, 3000, "NIFTY IT", 0),
        Spec("JSWSTEEL", 1333.0, 675, "NIFTY METAL", 1), Spec("TATASTEEL", 168.0, 5500, "NIFTY METAL", 0),
        Spec("HINDALCO", 798.0, 1400, "NIFTY METAL", 0), Spec("VEDL", 512.0, 1150, "NIFTY METAL", 0),
        Spec("HDFCBANK", 863.0, 550, "NIFTY BANK", 0), Spec("ICICIBANK", 1342.0, 700, "NIFTY BANK", 0),
        Spec("AXISBANK", 1236.0, 625, "NIFTY BANK", -1), Spec("SBIN", 965.0, 750, "NIFTY PSU BANK", 0),
        Spec("BANKBARODA", 287.0, 2925, "NIFTY PSU BANK", 0), Spec("CANBK", 152.0, 6750, "NIFTY PSU BANK", 0),
        Spec("BAJFINANCE", 1065.0, 750, "NIFTY FINANCIAL SERVICES", 0), Spec("CHOLAFIN", 1688.0, 625, "NIFTY FINANCIAL SERVICES", 0),
        Spec("SUNPHARMA", 1812.0, 350, "NIFTY PHARMA", 0), Spec("CIPLA", 1484.0, 375, "NIFTY PHARMA", 0),
        Spec("DRREDDY", 1276.0, 625, "NIFTY PHARMA", 0), Spec("MARUTI", 13569.0, 50, "NIFTY AUTO", 0),
        Spec("M&M", 3612.0, 200, "NIFTY AUTO", -1), Spec("EICHERMOT", 7044.0, 175, "NIFTY AUTO", 0),
        Spec("BAJAJ-AUTO", 9020.0, 75, "NIFTY AUTO", 0), Spec("HINDUNILVR", 2380.0, 300, "NIFTY FMCG", 0),
        Spec("BRITANNIA", 5884.0, 125, "NIFTY FMCG", 0), Spec("NESTLEIND", 1250.0, 500, "NIFTY FMCG", 0),
        Spec("DLF", 728.0, 825, "NIFTY REALTY", -1), Spec("LODHA", 1190.0, 450, "NIFTY REALTY", 0),
        Spec("GODREJPROP", 2105.0, 275, "NIFTY REALTY", 0), Spec("RELIANCE", 1412.0, 500, "NIFTY ENERGY", 0),
        Spec("ONGC", 248.0, 2250, "NIFTY ENERGY", 0), Spec("NTPC", 321.0, 1500, "NIFTY ENERGY", 0),
        Spec("OIL", 436.0, 1400, "NIFTY ENERGY", 1), Spec("LT", 3940.0, 175, "NIFTY INFRASTRUCTURE", 0),
        Spec("BHARTIARTL", 2104.0, 475, "NIFTY INFRASTRUCTURE", 0),
    )

    // Cash-only (non-F&O) stocks for the Stocks, Search and Momentum tabs
    val CASH = listOf(
        Spec("COCHINSHIP", 1712.0, 0, "NIFTY CPSE", 1), Spec("IRFC", 128.0, 0, "NIFTY FINANCIAL SERVICES", 0),
        Spec("NHPC", 82.0, 0, "NIFTY ENERGY", 0), Spec("SJVN", 97.0, 0, "NIFTY ENERGY", -1),
        Spec("BEML", 4120.0, 0, "NIFTY CPSE", 1), Spec("KPITTECH", 1290.0, 0, "NIFTY IT", 1),
        Spec("ZENSARTECH", 742.0, 0, "NIFTY IT", 0), Spec("JKCEMENT", 5640.0, 0, "NIFTY INFRASTRUCTURE", 0),
        Spec("RADICO", 2860.0, 0, "NIFTY FMCG", 1), Spec("SOBHA", 1488.0, 0, "NIFTY REALTY", -1),
        Spec("BRIGADE", 1052.0, 0, "NIFTY REALTY", 0), Spec("GLAND", 1734.0, 0, "NIFTY PHARMA", -1),
        Spec("NATCOPHARM", 905.0, 0, "NIFTY PHARMA", 0), Spec("JBMA", 682.0, 0, "NIFTY AUTO", 1),
        Spec("RATNAMANI", 2915.0, 0, "NIFTY METAL", 0), Spec("JSL", 712.0, 0, "NIFTY METAL", 1),
        Spec("UJJIVANSFB", 46.0, 0, "NIFTY BANK", 0), Spec("SAREGAMA", 512.0, 0, "NIFTY MEDIA", -1),
    )

    // Sector drift per day vs NIFTY, so the rotation quadrants differ
    private val SECTOR_DRIFT = mapOf("NIFTY IT" to 0.0009, "NIFTY METAL" to 0.0006, "NIFTY BANK" to -0.0002,
        "NIFTY PSU BANK" to 0.0003, "NIFTY FINANCIAL SERVICES" to 0.0, "NIFTY PHARMA" to -0.0004,
        "NIFTY AUTO" to -0.0007, "NIFTY FMCG" to -0.0003, "NIFTY REALTY" to -0.001, "NIFTY ENERGY" to 0.0002,
        "NIFTY INFRASTRUCTURE" to 0.0001, "NIFTY MEDIA" to -0.0005, "NIFTY CPSE" to 0.0004, "NIFTY PSE" to 0.0003)

    /** The last n weekday sessions before today, oldest first. */
    fun sessions(n: Int): List<LocalDate> {
        val out = ArrayList<LocalDate>()
        var d = todayIst().minusDays(1)
        while (out.size < n) { if (d.dayOfWeek.value <= 5) out.add(d); d = d.minusDays(1) }
        return out.reversed()
    }

    private fun epoch(d: LocalDate, t: LocalTime) = d.atTime(t).atZone(IST).toEpochSecond()

    /** Daily bars ending at `last` with a daily drift. */
    fun daily(rnd: Random, last: Double, drift: Double, days: Int = 300, vol: Double = 0.014): List<Bar> {
        val dates = sessions(days)
        val closes = DoubleArray(days)
        closes[days - 1] = last
        for (i in days - 2 downTo 0) closes[i] = closes[i + 1] / (1 + drift + rnd.nextDouble(-vol, vol))
        return dates.mapIndexed { i, d ->
            val c = closes[i]; val o = if (i == 0) c else closes[i - 1]
            val h = max(o, c) * (1 + rnd.nextDouble(0.002, vol)); val l = min(o, c) * (1 - rnd.nextDouble(0.002, vol))
            Bar(epoch(d, LocalTime.of(9, 15)), o, h, l, c, (rnd.nextDouble(0.6, 1.4) * 2_000_000).toLong())
        }
    }

    /** Fills a stock with demo history and today's state. */
    fun fill(s: Stock, spec: Spec, rnd: Random, now: Long) {
        val p = spec.price
        val d = spec.role
        val dd = daily(rnd, p, if (d == 0) rnd.nextDouble(-0.0008, 0.0008) else d * 0.0012, vol = 0.012)
        s.daily = dd; s.feat = Feat(dd)
        s.prevClose = p
        // 15m bars: continuous every 15 min, the last completed one just before now
        val n = 175
        val lastStart = now - now % 900 - 900
        val closes = DoubleArray(n)
        val turn = n - 35
        for (i in 0 until n) {
            closes[i] = when {
                d == 0 -> if (i == 0) p else closes[i - 1] * (1 + rnd.nextDouble(-0.0025, 0.0025))
                i < turn -> p * (1 + d * (0.005 - 0.015 * i / turn)) * (1 + rnd.nextDouble(-0.0012, 0.0012))
                else -> p * (1 + d * (-0.01 + 0.035 * (i - turn + 1) / 35.0)) * (1 + rnd.nextDouble(-0.0008, 0.0008))
            }
        }
        s.bars = ArrayList((0 until n).map { i ->
            val c = closes[i]; val o = if (i == 0) c else closes[i - 1]
            val vol = (rnd.nextDouble(0.7, 1.3) * 40_000 * (if (d != 0 && i >= turn) 2.2 else 1.0)).toLong()
            Bar(lastStart - (n - 1 - i) * 900L, o, max(o, c) * 1.0008, min(o, c) * 0.9992, c, vol)
        })
        val ltp = closes.last()
        s.bars.add(Bar(lastStart + 900, ltp, ltp, ltp, ltp, 0))  // the bar in progress
        s.barsReady = true
        s.ltp = ltp
        val today = s.bars.filter { Ind.dayOf(it.t) == Ind.dayOf(now) }
        s.open = if (d != 0) p * (1 - d * 0.002) else today.firstOrNull()?.o ?: p
        s.high = max(today.maxOfOrNull { it.h } ?: ltp, ltp); s.low = min(today.minOfOrNull { it.l } ?: ltp, ltp)
        s.vwap = if (d != 0) ltp * (1 - d * 0.006) else (s.high + s.low + ltp) / 3
        s.volume = 3_000_000
        val fut = s.u.futures.first().token
        val prev = (rnd.nextDouble(0.5, 2.0) * 10_000_000).toLong()
        s.prevOi[fut] = prev
        s.oi[fut] = if (d != 0) (prev * 1.085).toLong() else (prev * (1 + rnd.nextDouble(-0.04, 0.04))).toLong()
        s.futPx[fut] = ltp * 1.0012; s.futLtp = ltp * 1.0012; s.futVolume = 3_000_000
        s.hi52q = s.feat!!.hi52; s.lo52q = s.feat!!.lo52
    }

    /** One refresh: small random moves, set-ups keep a slight lean their way. */
    fun tick(s: Stock, spec: Spec, rnd: Random, now: Long) {
        val px = s.ltp * (1 + spec.role * 0.00015 + rnd.nextDouble(-0.0009, 0.0009))
        s.ltp = px
        s.high = max(s.high, px); s.low = min(s.low, px)
        val last = s.bars.last()
        if (now - last.t >= 900) s.bars.add(Bar(last.t + 900, px, px, px, px, 30_000))
        else { last.c = px; last.h = max(last.h, px); last.l = min(last.l, px); last.v += 2_000 }
        val fut = s.u.futures.first().token
        s.oi[fut] = ((s.oi[fut] ?: 0L) * (1 + rnd.nextDouble(-0.0004, 0.0008))).toLong()
        s.futLtp = px * 1.0012; s.futPx[fut] = s.futLtp
    }

    fun indexDaily(rnd: Random, last: Double, drift: Double) = daily(rnd, last, drift, days = 300, vol = 0.008)
    fun sectorDrift(name: String) = SECTOR_DRIFT[name] ?: 0.0
}
