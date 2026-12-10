package com.saket.stockmarket

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SysSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.concurrent.thread
import kotlinx.coroutines.launch

private val MUTED = Palette.Muted
private val RED = Palette.Sell

@Composable
fun SettingsScreen(snap: Snapshot, onBack: () -> Unit, onTheme: (String) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { SecureStore(ctx) }
    val st = remember { Settings(ctx) }
    var saved by remember { mutableStateOf(SecureStore.FIELDS.associate { (k, _) -> k to store.has(k) }) }
    val input = remember { mutableStateMapOf<String, String>() }
    var test by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    Scaffold(topBar = { BackBar("Settings", onBack = onBack) }) { pad ->
    Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Data source", fontWeight = FontWeight.Bold)
        Toggle("Demo data (try the app without keys; made-up prices)", st.demo) {
            st.demo = it
            if (Hub.running) { Hub.stop(); Hub.start(ctx) }
        }
        HorizontalDivider()
        Text("Angel One SmartAPI keys", fontWeight = FontWeight.Bold)
        Text("Saved encrypted on this phone only (Android Keystore). They are sent only to Angel One's login, never " +
                "anywhere else, and are never shown again after saving. Leave a field empty to keep its saved value.",
            fontSize = 12.sp, color = MUTED)
        SecureStore.FIELDS.forEach { (k, label) ->
            OutlinedTextField(value = input[k] ?: "", onValueChange = { input[k] = it.trim() },
                label = { Text(label + if (saved[k] == true) "  ✓ saved" else "") },
                placeholder = { Text(if (saved[k] == true) "•••••• (saved)" else "") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = if (k == SecureStore.MPIN) KeyboardType.NumberPassword else KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val bad = input[SecureStore.TOTP]?.takeIf { it.isNotEmpty() }?.let { runCatching { Totp.code(it) }.exceptionOrNull()?.message }
                if (bad != null) { test = "✗ $bad"; return@Button }
                input.forEach { (k, v) -> if (v.isNotEmpty()) store.put(k, v) }
                input.clear()
                saved = SecureStore.FIELDS.associate { (k, _) -> k to store.has(k) }
                test = "Saved."
            }) { Text("Save keys") }
            OutlinedButton(onClick = {
                test = "Testing login…"
                thread {
                    test = runCatching { Angel(store.creds).login(); "✓ Logged in to Angel One" }
                        .getOrElse { "✗ ${it.message}" }
                }
            }, enabled = saved.values.all { it }) { Text("Test login") }
        }
        if (test.isNotEmpty()) Text(test, fontSize = 13.sp)
        TextButton(onClick = { confirmClear = true }) { Text("Delete saved keys", color = RED) }
        if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
            title = { Text("Delete saved keys?") },
            text = { Text("All four keys are removed from this phone. You'll need to enter them again.") },
            confirmButton = { TextButton(onClick = {
                store.clearAll(); saved = SecureStore.FIELDS.associate { (k, _) -> k to false }; confirmClear = false
                MarketService.stop(ctx)
            }) { Text("Delete", color = RED) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })

        HorizontalDivider()
        Text("Alerts", fontWeight = FontWeight.Bold)
        Toggle("Notify when a stock enters the buy / sell zone", st.notifyReady) { st.notifyReady = it }
        Toggle("F&O signal alerts", st.notifyFno) { st.notifyFno = it }
        Toggle("Watchlist alerts (any signal on a ★ stock)", st.notifyWatch) { st.notifyWatch = it }
        Toggle("Stock signal alerts for all NIFTY 500 (can be many)", st.notifyStocks) { st.notifyStocks = it }
        Toggle("Notify on exits", st.notifyExit) { st.notifyExit = it }
        Toggle("Show selling zone (shorts)", st.shorts) { st.shorts = it }
        Toggle("Start automatically at 09:10 on weekdays", st.autoStart) { st.autoStart = it; Schedule.next(ctx) }

        HorizontalDivider()
        Text("F&O thresholds (same as the Mac app)", fontWeight = FontWeight.Bold)
        Num("Day move ≥ %", st.pricePct) { st.pricePct = it }
        Num("Futures OI rise ≥ %", st.oiPct) { st.oiPct = it }
        Num("RSI level", st.rsiLevel) { st.rsiLevel = it }
        Num("MACD cross within last N candles", st.crossWithin.toDouble()) { st.crossWithin = it.toInt().coerceIn(1, 8) }
        Num("Refresh prices every (seconds)", st.pollSecs.toDouble()) { st.pollSecs = it.toInt().coerceIn(10, 120) }
        Toggle("Require 15m RSI past the level for Ready", st.useRsi) { st.useRsi = it }
        Toggle("Require LTP on the right side of SMA 20D for Ready", st.useSma) { st.useSma = it }
        var rule by remember { mutableStateOf(st.macdRule) }
        Text("MACD rule", fontSize = 13.sp)
        listOf("today0" to "MACD or signal line crossed 0 today", "macd0" to "MACD line crosses 0",
            "signal0" to "Signal line crosses 0", "cross" to "MACD crosses signal line").forEach { (k, label) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { rule = k; st.macdRule = k }) {
                RadioButton(selected = rule == k, onClick = { rule = k; st.macdRule = k }); Text(label, fontSize = 13.sp)
            }
        }
        HorizontalDivider()
        Text("Appearance", fontWeight = FontWeight.Bold)
        var dark by remember { mutableStateOf(st.dark) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (k, label) ->
                FilterChip(selected = dark == k, onClick = { dark = k; st.dark = k; onTheme(k) }, label = { Text(label) })
            }
        }
        HorizontalDivider()
        UpdateSection()
        HorizontalDivider()
        StatusSection(snap)
        Text("Changes apply on the next refresh. Signals only, not a recommendation to buy or sell.", fontSize = 11.sp, color = MUTED)
    }
    }
}

@Composable
fun Toggle(label: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked = v, onCheckedChange = { v = it; onChange(it) })
    }
}

@Composable
fun Num(label: String, initial: Double, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(if (initial % 1.0 == 0.0) initial.toInt().toString() else initial.toString()) }
    OutlinedTextField(value = text, onValueChange = { text = it; it.toDoubleOrNull()?.let(onChange) }, label = { Text(label) },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
}


@Composable
fun StatusSection(s: Snapshot) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Engine: ${if (s.status != "stopped") s.status else "not running"}", fontWeight = FontWeight.Bold)
        s.progress?.let { (d, t) ->
            Text("${s.progressText}: $d/$t", fontSize = 13.sp)
            LinearProgressIndicator(progress = { if (t > 0) d.toFloat() / t else 0f }, modifier = Modifier.fillMaxWidth())
        }
        Text("Last quote update: ${s.lastPoll.ifEmpty { "—" }} · updates: ${s.polls}")
        Text("Stocks with 15m candles: ${s.candles}/${s.total}")
        Text("NIFTY 500 daily history: ${s.cashStatus.ifEmpty { "—" }}")
        Text("Previous-day OI: ${s.prevOiSource.ifEmpty { "—" }}")
        Text("NIFTY ${s.nifty?.let { "%.0f".format(it) } ?: "—"} · India VIX ${s.vix?.let { "%.1f".format(it) } ?: "—"}")
        Text("Auto-start: ${if (Settings(ctx).autoStart) "${Schedule.nextText()} IST on weekdays, stops 15:40" else "off"}")
        HorizontalDivider()
        Text("Phone setup", fontWeight = FontWeight.Bold)
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
            Text("Battery optimisation can pause the app with the screen off. Allow it to run in the background:", fontSize = 13.sp)
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(SysSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }) { Text("Allow background running") }
        } else Text("✓ Background running allowed", fontSize = 13.sp)
        if (Build.VERSION.SDK_INT >= 31 && !ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
            Text("Allow alarms so the app can start itself at 09:10:", fontSize = 13.sp)
            OutlinedButton(onClick = { ctx.startActivity(Intent(SysSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) }) {
                Text("Allow alarms")
            }
        } else Text("✓ 09:10 alarm allowed", fontSize = 13.sp)
        HorizontalDivider()
        Text("Recent errors", fontWeight = FontWeight.Bold)
        if (s.errors.isEmpty()) Text("None", color = MUTED) else s.errors.forEach { Text(it, fontSize = 12.sp) }
    }
}

// ---------------------------------------------------------------- settings

/** App updates: check GitHub for a newer release, download it and open Android's installer. */
@Composable
fun UpdateSection() {
    val ctx = LocalContext.current
    val u by Updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    val io = { f: () -> Unit -> scope.launch(kotlinx.coroutines.Dispatchers.IO) { f() }; Unit }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("App updates", fontWeight = FontWeight.Bold)
        Text("Installed: version ${Updater.installed(ctx)}", fontSize = 13.sp)
        when (u.step) {
            "checking" -> Text("Checking GitHub…", fontSize = 13.sp)
            "latest" -> Text("✓ You have the latest version (${u.release?.version}).", fontSize = 13.sp)
            "available" -> Text("Version ${u.release?.version} is available (${u.release?.published}, " +
                "%.1f MB).".format((u.release?.size ?: 0) / 1e6), fontSize = 13.sp, color = Palette.Buy)
            "downloading" -> LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
            "ready" -> Text("Downloaded ${u.release?.version}. Tap Install; Android asks you to confirm. " +
                "Your keys and settings stay.", fontSize = 13.sp)
            "keyMismatch" -> Text("This update is signed with a different key from the app on this phone, so Android " +
                "won't install it over it. One time only: uninstall Stock Market, then install the downloaded file " +
                "from the release page (you'll enter your keys again). After the permanent signing key is set up, " +
                "updates install over the app.", fontSize = 13.sp, color = Palette.Sell)
            "error" -> Text(u.message, fontSize = 13.sp, color = Palette.Sell)
        }
        if (u.message.isNotEmpty() && u.step != "error") Text(u.message, fontSize = 13.sp, color = Palette.Watch)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (u.step) {
                "available" -> Button(onClick = { io { Updater.download(ctx) } }) { Text("Download and install") }
                "ready" -> Button(onClick = { Updater.install(ctx) }) { Text("Install") }
                "keyMismatch" -> OutlinedButton(onClick = { Updater.openPage(ctx) }) { Text("Open release page") }
                "downloading", "checking" -> {}
                else -> OutlinedButton(onClick = { io { Updater.check(ctx) } }) { Text("Check for updates") }
            }
        }
    }
}

/** A thin bar over the tabs when a newer version is out. */
@Composable
fun UpdateBanner(openSettings: () -> Unit) {
    val u by Updater.state.collectAsState()
    if (u.step != "available" && u.step != "ready") return
    Row(Modifier.fillMaxWidth().background(Palette.BuyBg).clickable(onClick = openSettings).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Update available: version ${u.release?.version}", fontSize = 13.sp, color = Palette.Buy,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("Update ›", fontSize = 13.sp, color = Palette.Buy, fontWeight = FontWeight.Bold)
    }
}
