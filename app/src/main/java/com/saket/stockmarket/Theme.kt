package com.saket.stockmarket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap

/** Stock Market's own palette: deep navy brand, green for buy, red for sell, amber for watch. */
object Palette {
    val Brand = Color(0xFF1E3A8A)
    val Buy = Color(0xFF15803D)
    val Sell = Color(0xFFDC2626)
    val Watch = Color(0xFFD97706)
    val Muted = Color(0xFF6B7280)
    val BuyBg = Color(0x1A15803D)
    val SellBg = Color(0x1ADC2626)
    val WatchBg = Color(0x1FD97706)
}

@Composable
fun AppTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF93C5FD), secondary = Color(0xFF86EFAC),
        background = Color(0xFF0B1220), surface = Color(0xFF0B1220), surfaceContainerLow = Color(0xFF111A2E),
        surfaceContainer = Color(0xFF16213A))
    else lightColorScheme(primary = Palette.Brand, secondary = Palette.Buy, background = Color(0xFFF4F6FA),
        surface = Color(0xFFF4F6FA), surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFEEF2F8))
    MaterialTheme(colorScheme = scheme, content = content)
}

fun sideColor(side: String) = if (side == "LONG") Palette.Buy else Palette.Sell
fun changeColor(x: Double?) = if ((x ?: 0.0) >= 0) Palette.Buy else Palette.Sell
fun Double.px(): String = if (this >= 1000) "%,.1f".format(this) else "%.2f".format(this)
fun pct(x: Double?) = x?.let { "%+.2f%%".format(it) } ?: "—"

/** White card with a hairline border, the building block of every screen. */
@Composable
fun AppCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    val border = CardDefaults.outlinedCardBorder()
    if (onClick != null) OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors, border = border,
        shape = RoundedCornerShape(14.dp)) { Column(Modifier.padding(14.dp), content = content) }
    else OutlinedCard(modifier = modifier.fillMaxWidth(), colors = colors, border = border, shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun Tag(text: String, color: Color, filled: Boolean = false) {
    Text(text, color = if (filled) Color.White else color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(if (filled) color else color.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp))
}

@Composable
fun SideTag(side: String) = Tag(if (side == "LONG") "BUY" else "SELL", sideColor(side), filled = true)

@Composable
fun StatusTag(status: String) = when (status) {
    "Ready" -> Tag("Ready", Palette.Buy)
    "Watch" -> Tag("Watch", Palette.Watch)
    "Avoid" -> Tag("Avoid", Palette.Muted)
    else -> {}
}

/** Score 0-100 as a ring. */
@Composable
fun ScoreRing(score: Double, size: Dp = 42.dp) {
    val c = when { score >= Engine.READY -> Palette.Buy; score >= Engine.WATCH -> Palette.Watch; else -> Palette.Muted }
    val track = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 4.dp.toPx()
            drawArc(track, 0f, 360f, false, style = Stroke(w))
            drawArc(c, -90f, (score.coerceIn(0.0, 100.0) * 3.6).toFloat(), false, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text("%.0f".format(score), fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

@Composable
fun KV(k: String, v: String, color: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    Column(modifier) {
        Label(k)
        Text(v, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = color)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun Disclaimer() = Text("Signal only, not a recommendation to buy or sell. The app never places orders.",
    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))

@Composable
fun DemoBanner(show: Boolean) {
    if (!show) return
    Text("Demo data: made-up prices to try the app. Turn off in Settings.", fontSize = 12.sp, color = Palette.Watch,
        modifier = Modifier.fillMaxWidth().background(Palette.WatchBg).padding(horizontal = 16.dp, vertical = 6.dp))
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

@Composable
fun Hairline() = Box(Modifier.fillMaxWidth().height(0.5.dp).border(0.5.dp, MaterialTheme.colorScheme.outlineVariant))
