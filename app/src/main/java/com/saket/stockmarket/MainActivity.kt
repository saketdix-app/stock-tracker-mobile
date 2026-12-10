package com.saket.stockmarket

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notify.channels(this)
        Schedule.next(this)
        setContent {
            var mode by remember { mutableStateOf(Settings(this).dark) }
            AppTheme(mode) { App(onTheme = { mode = it }) }
        }
    }
}

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home), FNO("F&O", Icons.Filled.CandlestickChart),
    STOCKS("Stocks", Icons.AutoMirrored.Filled.TrendingUp), SEARCH("Search", Icons.Filled.Search),
    MOMENTUM("Momentum", Icons.Filled.Insights)
}

/** Screens shown over the tabs. */
sealed class Route {
    data object Settings : Route()
    data class Detail(val symbol: String) : Route()
}

/** The tab bar's selection, shared so Home can jump to F&O Signals with a sub-tab picked. */
object Nav {
    val tab = mutableStateOf(Tab.HOME)
    val fnoTab = mutableStateOf<FnoTab?>(null)
}

@Composable
fun App(onTheme: (String) -> Unit) {
    val ctx = LocalContext.current
    val snap by Hub.state().collectAsStateWithLifecycle()
    var route by remember { mutableStateOf<Route?>(null) }
    LaunchedEffect(Unit) {
        if (!Settings(ctx).demo && SecureStore(ctx).creds.missing.isNotEmpty()) route = Route.Settings
    }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    BackHandler(enabled = route != null) { route = null }

    when (val r = route) {
        is Route.Settings -> SettingsScreen(snap, onBack = { route = null }, onTheme = onTheme)
        is Route.Detail -> DetailScreen(r.symbol, snap, onBack = { route = null })
        null -> Tabs(snap) { route = it }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(snap: Snapshot, open: (Route) -> Unit) {
    val ctx = LocalContext.current
    var tab by Nav.tab
    val running = snap.status != "stopped"
    Scaffold(
        topBar = {
            TopAppBar(title = {
                Column {
                    Text("Stock Market", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(headerLine(snap, running), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, actions = {
                if (running) TextButton(onClick = { MarketService.stop(ctx) }) { Text("Stop") }
                else FilledTonalButton(onClick = { MarketService.start(ctx) }) { Text("Start") }
                IconButton(onClick = { open(Route.Settings) }) { Icon(Icons.Filled.Settings, "Settings") }
            })
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = { Icon(t.icon, null) },
                        label = { Text(t.label) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            DemoBanner(snap.demo)
            when (tab) {
                Tab.HOME -> HomeScreen(open)
                Tab.FNO -> FnoScreen(open)
                Tab.STOCKS -> ComingNext("Stock signals",
                    "Intraday and swing signals across NIFTY 500: 20-day breakouts and breakdowns with volume, " +
                        "52-week highs and lows, and RSI / MACD crosses on daily and 15m candles.")
                Tab.SEARCH -> ComingNext("Search any share",
                    "Look up any NSE stock: price, ranges, VWAP, volume, candle chart (15m to weekly) with SMA 20/50/200, " +
                        "RSI and MACD, levels, futures and OI, its signal, and a watchlist with alerts.")
                Tab.MOMENTUM -> ComingNext("Momentum by index",
                    "Pick an index to see its breadth, sector rotation quadrant and every member ranked by momentum, " +
                        "as a list or heatmap.")
            }
        }
    }
}

private fun headerLine(s: Snapshot, running: Boolean): String = when {
    !running -> "Not running · auto-start ${Schedule.nextText()} IST"
    s.status != "live" -> s.status
    else -> "● Live · updated ${s.lastPoll}"
}

@Composable
fun ComingNext(title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        AppCard {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(body, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Tag("Coming in the next update", Palette.Brand)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, subtitle: String = "", onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = {
        Column {
            Text(title, fontWeight = FontWeight.Bold)
            if (subtitle.isNotEmpty()) Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, actions = actions)
}
