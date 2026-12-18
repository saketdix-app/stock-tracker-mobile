package com.saket.stockmarket

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sin

/** Reference values come from the Mac app's Python functions (live/indicators.py, live/charts.py). */
class LogicTest {
    private val c = DoubleArray(120) { 100 + 10 * sin(it / 6.0) + it * 0.05 }
    private val t0 = java.time.Instant.parse("2026-12-01T03:45:00Z").epochSecond

    @Test fun totpMatchesRfc6238() {
        // RFC 6238 SHA-1 test vector: secret "12345678901234567890", T = 59 s -> 94287082 (last 6 digits)
        assertEquals("287082", Totp.code("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", 59_000))
        assertEquals("081804", Totp.code("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", 1_111_111_109_000))
    }

    @Test fun macdAndRsiMatchPython() {
        val m = Ind.macd(c.copyOf(80))
        assertEquals(1.4589086582393662, m.macd.last(), 1e-9)
        assertEquals(-0.3055191800748458, m.signal.last(), 1e-9)
        assertEquals(75.74865873474627, Ind.rsi(c.copyOf(80))!!, 1e-9)
    }

    @Test fun zeroCrossTodayMatchesPython() {
        val expect = mapOf(40 to ("BEAR" to 16), 47 to ("BULL" to 3), 54 to ("BULL" to 10), 61 to (null to null),
            68 to ("BEAR" to 4), 75 to ("BEAR" to 11), 82 to ("BULL" to 1), 89 to ("BULL" to 8), 96 to ("BULL" to 15),
            103 to ("BEAR" to 2), 110 to ("BEAR" to 9), 117 to (null to null))
        for ((n, e) in expect) {
            val x = c.copyOf(n)
            val r = Ind.zeroCrossToday(Ind.macd(x), LongArray(n) { t0 + it * 900L }, 3)
            assertEquals("n=$n side", e.first, r.side)
            assertEquals("n=$n ago", e.second, r.ago)
        }
    }

    @Test fun bucketsFollowNseSession() {
        val t = java.time.ZonedDateTime.of(2026, 12, 8, 10, 7, 30, 0, IST).toEpochSecond()
        val b = bucketStart(t)
        assertEquals(java.time.ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, IST).toEpochSecond(), b)
        assertEquals(true, sessionOpen(t))
        assertEquals(false, sessionOpen(java.time.ZonedDateTime.of(2026, 12, 12, 10, 0, 0, 0, IST).toEpochSecond())) // Saturday
    }

    @Test fun rotationMatchesPython() {
        // live/rotation.py rrg(sec, bench, 10) on the same series: rsr 101.56992023498658, rsm 102.41259041879921, Leading
        val sec = DoubleArray(60) { 1000 + 50 * kotlin.math.sin(it / 5.0) + it * 1.5 }
        val ben = DoubleArray(60) { 2000 + 30 * kotlin.math.cos(it / 7.0) + it * 2.0 }
        val (r, m) = Rotation.rrg(sec, ben, 10)!!
        assertEquals(101.56992023498658, r, 1e-9)
        assertEquals(102.41259041879921, m, 1e-9)
        assertEquals("Leading", Rotation.quadrant(r, m))
        assertEquals("Improving", Rotation.quadrant(99.0, 101.0))
        assertEquals("Weakening", Rotation.quadrant(101.0, 99.0))
        assertEquals("Lagging", Rotation.quadrant(99.0, 99.0))
    }

    @Test fun weekEndsOnFriday() {
        val wed = java.time.LocalDate.of(2026, 12, 9)
        assertEquals(java.time.LocalDate.of(2026, 12, 11), Rotation.weekEnd(wed))
        assertEquals(java.time.LocalDate.of(2026, 12, 11), Rotation.weekEnd(java.time.LocalDate.of(2026, 12, 11)))
        assertEquals(java.time.LocalDate.of(2026, 12, 18), Rotation.weekEnd(java.time.LocalDate.of(2026, 12, 12)))
    }

    @Test fun rsiSeriesEndsAtRsi() {
        val c = DoubleArray(80) { 100 + 10 * kotlin.math.sin(it / 6.0) + it * 0.05 }
        assertEquals(Ind.rsi(c)!!, Ind.rsiSeries(c).last(), 1e-9)
    }

    @Test fun momentumMatchesPython() {
        // live/cash.py _features + rows on the same data (RVOL at half a session):
        // score 87.0, Strong bullish, rvol 1.575492341356674, rsi 93.41506722614685, ret20 12.054930241166485
        val n = 300
        val c = DoubleArray(n) { 500 + 40 * kotlin.math.sin(it / 9.0) + it * 0.4 }
        val bars = (0 until n).map { i ->
            Bar(i * 86400L, if (i == 0) c[0] else c[i - 1], c[i] * 1.012, c[i] * 0.988, c[i], 1_000_000L + (i % 7) * 50_000L)
        }
        val f = Feat(bars)
        val last = c.last()
        val q = Quote(last * 1.021, last, last * 1.003, last * 1.025, last * 0.999, last * 1.012, 900_000, 0.0, 0.0)
        val r = Momentum.row("X", "", q, f, 0.4, 0.5)
        assertEquals(87.0, r.score!!, 1e-9)
        assertEquals("Strong bullish", r.view)
        assertEquals(1.575492341356674, r.rvol!!, 1e-9)
        assertEquals(93.41506722614685, r.rsi!!, 1e-9)
        assertEquals(12.054930241166485, r.ret20!!, 1e-9)
        assertEquals(listOf("20D breakout", "52W high", "uptrend", "overbought"), r.tags)
        // Intraday long: breakout on volume and a new 52W high, momentum >= 25
        val sig = Momentum.signals(r, f, bars, null, false)
        val intra = sig.first { it.horizon == "Intraday" }
        assertEquals("LONG", intra.side)
        assertEquals(listOf("20D breakout", "52W high"), intra.kinds)
        assertEquals(intra.ltp + 2 * (intra.ltp - intra.stop), intra.target, 1e-9)
    }

    @Test fun weeklyAndHourlyCandles() {
        val mon = java.time.ZonedDateTime.of(2026, 12, 7, 9, 15, 0, 0, IST).toEpochSecond()
        val days = (0 until 7).map { d -> Bar(mon + d * 86400L, 10.0 + d, 12.0 + d, 9.0 + d, 11.0 + d, 100) }
            .filter { java.time.Instant.ofEpochSecond(it.t).atZone(IST).dayOfWeek.value <= 5 }
        val w = Momentum.weekly(days)
        assertEquals(1, w.size)
        assertEquals(10.0, w[0].o, 0.0); assertEquals(15.0, w[0].c, 0.0); assertEquals(16.0, w[0].h, 0.0); assertEquals(500L, w[0].v)
        val m15 = (0 until 8).map { Bar(mon + it * 900L, 1.0 + it, 2.0 + it, 0.5 + it, 1.5 + it, 10) }
        val h = Momentum.hourly(m15)
        assertEquals(2, h.size)
        assertEquals(mon + 3600, h[1].t); assertEquals(8.5, h[1].c, 0.0); assertEquals(40L, h[1].v)
    }

    @Test fun versionCompare() {
        assertEquals(true, Updater.newer("1.0.12", "1.0.9"))
        assertEquals(true, Updater.newer("v1.0.4", "1.0.3"))
        assertEquals(true, Updater.newer("1.0.3", "1.0"))
        assertEquals(false, Updater.newer("1.0.3", "1.0.3"))
        assertEquals(false, Updater.newer("1.0.2", "1.0.10"))
    }

    // ---- Smart Picks
    private fun dayBars(day: Long, firstVol: Long, o: Double, c: Double, n: Int = 4): List<Bar> {
        val t0 = day * 86400 - 19800 + SmartRules.FIRST
        return (0 until n).map { k -> if (k == 0) Bar(t0, o, maxOf(o, c) + 1, minOf(o, c) - 1, c, firstVol)
            else Bar(t0 + 900L * k, c, c + 2, c - 2, c, 1000) }
    }

    @Test fun momentumSkipsLastMonth() {
        val d = (0..300).map { Bar(it.toLong() * 86400, 0.0, it + 101.0, it + 99.0, it + 100.0, 1) }
        // close 21 bars before the last (index 279 -> 379) vs 252 bars before (index 48 -> 148)
        assertEquals((379.0 / 148.0 - 1) * 100, SmartRules.momentum(d)!!, 1e-9)
        assertEquals(null, SmartRules.momentum(d.take(252)))
    }

    @Test fun orbPicksByOpeningVolumeAndTracksStop() {
        val today = 20_000L
        val stocks = (1..8).associate { k ->
            val hist = (1..14).flatMap { d -> dayBars(today - 15 + d, 1000, 100.0, 100.5, 2) }
            val todays = dayBars(today, 1000L * k, 100.0, if (k % 2 == 0) 101.0 else 99.0)
            "S$k" to ((hist + todays) to 10)
        }
        val now = today * 86400 - 19800 + SmartRules.FIRST + 1000
        val picks = SmartRules.pick(stocks, today, now)
        assertEquals(listOf("S8", "S7", "S6", "S5", "S4", "S3", "S2", "S1"), picks.map { it.symbol })
        val s8 = picks[0]
        assertEquals("LONG", s8.side); assertEquals(8.0, s8.rvol, 1e-9); assertEquals(101.0, s8.entry, 1e-9); assertEquals(99.0, s8.stop, 1e-9)
        assertEquals("SHORT", picks[1].side)
        // price falls through the stop: stopped at the stop price
        val bar = Bar(now, 101.0, 101.5, 98.5, 98.8, 10)
        assertEquals(true, SmartRules.track(s8, listOf(bar), 98.8, now))
        assertEquals("stopped", s8.status); assertEquals((99.0 / 101.0 - 1) * 100, s8.pnl, 1e-9)
        // fewer than 5 candidates: no list yet
        assertEquals(0, SmartRules.pick(stocks.entries.take(4).associate { it.toPair() }, today, now).size)
    }
}
