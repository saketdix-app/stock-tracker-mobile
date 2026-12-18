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
import androidx.compose.material.icons.filled.AutoAwesome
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
    HOME("Home", Icons.Filled.Home), SMART("Smart", Icons.Filled.AutoAwesome), FNO("F&O", Icons.Filled.CandlestickChart),
    STOCKS("Stocks", Icons.AutoMirrored.Filled.TrendingUp), SEARCH("Search", Icons.Filled.Search),
    MOMENTUM("Momentum", Icons.Filled.Insights)
}

/** Screens shown over the tabs. */
sealed class Route {
    data object Settings : Route()
    data class Detail(val symbol: String) : Route()
    data class Stock(val symbol: String) : Route()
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
    // Screens opened over the tabs, newest last; Back closes the newest
    val stack = remember { mutableStateListOf<Route>() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Updater.checkIfDue(ctx) }
    }
    LaunchedEffect(Unit) {
        Watch.init(ctx)
        if (!Settings(ctx).demo && SecureStore(ctx).creds.missing.isNotEmpty()) stack.add(Route.Settings)
    }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    val back = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    val open = { r: Route -> stack.add(r); Unit }

    when (val r = stack.lastOrNull()) {
        is Route.Settings -> SettingsScreen(snap, onBack = { back() }, onTheme = onTheme)
        is Route.Detail -> DetailScreen(r.symbol, snap, onBack = { back() })
        is Route.Stock -> StockPage(r.symbol, snap, open, onBack = { back() })
        null -> Tabs(snap, open)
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
                        label = { Text(t.label, maxLines = 1, fontSize = 11.sp) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            DemoBanner(snap.demo)
            UpdateBanner { open(Route.Settings) }
            when (tab) {
                Tab.HOME -> HomeScreen(open)
                Tab.SMART -> SmartScreen(open)
                Tab.FNO -> FnoScreen(open)
                Tab.STOCKS -> StocksScreen(open)
                Tab.SEARCH -> SearchScreen(open)
                Tab.MOMENTUM -> MomentumScreen(open)
            }
        }
    }
}

private fun headerLine(s: Snapshot, running: Boolean): String = when {
    !running -> "Not running · auto-start ${Schedule.nextText()} IST"
    s.status != "live" -> s.status
    else -> "● Live · updated ${s.lastPoll}"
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
