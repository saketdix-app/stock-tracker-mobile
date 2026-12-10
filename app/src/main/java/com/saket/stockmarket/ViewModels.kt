package com.saket.stockmarket

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Pull to refresh: ask the engine for fresh prices and show the spinner until the next update lands. */
abstract class RefreshVM : ViewModel() {
    val refreshing = MutableStateFlow(false)
    private var asked = 0L
    fun refresh() {
        val e = Hub.engine ?: return
        asked = System.currentTimeMillis(); refreshing.value = true
        e.refreshNow()
    }
    protected fun landed(s: Snapshot) { if (refreshing.value && s.updatedAt > asked) refreshing.value = false }
}

data class HomeUi(val snap: Snapshot = Snapshot(), val topFno: List<Pick> = emptyList(), val movers: List<Pick> = emptyList(),
                  val topStocks: List<StockSignal> = emptyList())

class HomeVM : RefreshVM() {
    val ui: StateFlow<HomeUi> = Hub.state().map { s ->
        landed(s)
        val ranked = s.picks.filter { it.status == "Ready" || it.status == "Watch" }.sortedByDescending { it.score }
        HomeUi(s, ranked.take(3), s.picks.filter { it.avoid.isEmpty() }.sortedByDescending { kotlin.math.abs(it.chg) }.take(3),
            s.stockSignals.filter { !it.fno }.sortedByDescending { kotlin.math.abs(it.score) }.distinctBy { it.symbol }.take(3))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUi())
}

enum class FnoTab(val label: String) { BUY("Buy"), SELL("Sell"), ACTIVE("Active"), CLOSED("Closed") }

data class FnoFilter(val tab: FnoTab = FnoTab.BUY, val sector: String = "All", val minScore: Int = 45, val readyOnly: Boolean = false)

data class FnoUi(val snap: Snapshot = Snapshot(), val filter: FnoFilter = FnoFilter(), val picks: List<Pick> = emptyList(),
                 val zones: List<Track> = emptyList(), val sectors: List<String> = emptyList())

class FnoVM : RefreshVM() {
    val filter = MutableStateFlow(FnoFilter())
    val ui: StateFlow<FnoUi> = combine(Hub.state(), filter) { s, f ->
        landed(s)
        val sectors = listOf("All") + s.picks.map { it.sector }.filter { it.isNotEmpty() }.distinct().sorted()
        val bySector = { p: Pick -> f.sector == "All" || p.sector == f.sector }
        val picks = when (f.tab) {
            FnoTab.BUY, FnoTab.SELL -> s.picks.filter {
                it.side == (if (f.tab == FnoTab.BUY) "LONG" else "SHORT") && bySector(it) && it.score >= f.minScore &&
                    (if (f.readyOnly) it.status == "Ready" else it.status == "Ready" || it.status == "Watch")
            }.sortedWith(compareBy({ if (it.status == "Ready") 0 else 1 }, { -it.score }))
            else -> emptyList()
        }
        val sectorOf = s.picks.associate { it.symbol to it.sector }
        val zones = when (f.tab) {
            FnoTab.ACTIVE -> s.zones.filter { it.exit.isEmpty() }
            FnoTab.CLOSED -> s.zones.filter { it.exit.isNotEmpty() }
            else -> emptyList()
        }.filter { f.sector == "All" || sectorOf[it.symbol] == f.sector }
        FnoUi(s, f, picks, zones, sectors)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FnoUi())

    fun set(f: FnoFilter) { filter.value = f }
}

// ---------------------------------------------------------------- watchlist (shared by Search, Stocks, stock page)
object Watch {
    private var settings: Settings? = null
    val list = MutableStateFlow<Set<String>>(emptySet())
    fun init(ctx: android.content.Context) {
        if (settings == null) { settings = Settings(ctx.applicationContext); list.value = settings!!.watchlist }
    }
    fun toggle(sym: String) {
        val s = settings ?: return
        val v = list.value.let { if (sym in it) it - sym else it + sym }
        s.watchlist = v; list.value = v
    }
}

// ---------------------------------------------------------------- Stocks
data class StocksFilter(val horizon: String = "Intraday", val side: String = "All", val kind: String = "All", val watchOnly: Boolean = false)

data class StocksUi(val snap: Snapshot = Snapshot(), val filter: StocksFilter = StocksFilter(), val signals: List<StockSignal> = emptyList(),
                    val counts: Map<String, Int> = emptyMap(), val kinds: List<String> = emptyList())

class StocksVM : RefreshVM() {
    val filter = MutableStateFlow(StocksFilter())
    val ui: StateFlow<StocksUi> = combine(Hub.state(), filter, Watch.list) { s, f, w ->
        landed(s)
        val byH = s.stockSignals.filter { it.horizon == f.horizon }
        val list = byH.filter {
            (f.side == "All" || (f.side == "Bullish") == (it.side == "LONG")) && (f.kind == "All" || f.kind in it.kinds) &&
                (!f.watchOnly || it.symbol in w)
        }
        StocksUi(s, f, list, s.stockSignals.groupingBy { it.horizon }.eachCount(), listOf("All") + byH.flatMap { it.kinds }.distinct().sorted())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StocksUi())

    fun set(f: StocksFilter) { filter.value = f }
}

// ---------------------------------------------------------------- Search
data class SearchUi(val query: String = "", val results: List<String> = emptyList(), val watch: List<String> = emptyList(),
                    val snap: Snapshot = Snapshot(), val total: Int = 0)

class SearchVM(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    val query = MutableStateFlow("")
    private val fileEquities = MutableStateFlow<Map<String, String>>(emptyMap())

    init {
        Watch.init(app)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { fileEquities.value = Universe.equities(app.filesDir) }
    }

    val ui: StateFlow<SearchUi> = combine(query, Hub.state(), Watch.list, fileEquities) { q, s, w, fe ->
        val eq = Hub.engine?.cash?.equities?.takeIf { it.isNotEmpty() } ?: fe
        val names = Hub.engine?.cash?.names ?: emptyMap()
        val t = q.trim().uppercase()
        val res = if (t.isEmpty()) emptyList() else eq.keys.asSequence().mapNotNull { sym ->
            val nm = names[sym]?.uppercase() ?: ""
            val rank = when { sym == t -> 0; sym.startsWith(t) -> 1; nm.startsWith(t) -> 2; t in sym -> 3; t in nm -> 4; else -> -1 }
            if (rank < 0) null else rank to sym
        }.sortedWith(compareBy({ it.first }, { it.second.length }, { it.second })).take(40).map { it.second }.toList()
        SearchUi(q, res, w.sorted(), s, eq.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchUi())
}

data class StockPageUi(val loading: Boolean = true, val quote: Quote? = null, val bars: List<Bar> = emptyList(),
                       val error: String = "", val tf: String = "15m")

class StockPageVM(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    val ui = MutableStateFlow(StockPageUi())
    private var sym = ""

    init { Watch.init(app) }

    fun load(symbol: String, tf: String = ui.value.tf) {
        sym = symbol
        ui.value = ui.value.copy(loading = true, tf = tf, error = "")
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val e = Hub.engine
            ui.value = if (e == null) ui.value.copy(loading = false, error = "Start the app to load prices and charts.")
            else runCatching { e.stockPage(symbol, tf) }.fold(
                { (q, b) -> ui.value.copy(loading = false, quote = q, bars = b) },
                { ui.value.copy(loading = false, error = it.message ?: "could not load") })
        }
    }
}

// ---------------------------------------------------------------- Momentum
data class MomUi(val snap: Snapshot = Snapshot(), val index: Sector = MOM_INDICES.first(), val rows: List<MomRow> = emptyList(),
                 val up: Int = 0, val down: Int = 0, val heatmap: Boolean = false, val sortByChange: Boolean = false)

class MomentumVM : RefreshVM() {
    val index = MutableStateFlow(MOM_INDICES.first())
    val heatmap = MutableStateFlow(false)
    val sortByChange = MutableStateFlow(false)

    val ui: StateFlow<MomUi> = combine(Hub.state(), index, heatmap, sortByChange) { s, ix, h, byChg ->
        landed(s)
        val rows = (s.members[ix.name] ?: emptyList()).mapNotNull { s.momRows[it] }
        val sorted = if (byChg) rows.sortedByDescending { it.chg ?: -999.0 } else rows.sortedByDescending { it.score ?: -999.0 }
        MomUi(s, ix, sorted, rows.count { (it.chg ?: 0.0) > 0 }, rows.count { (it.chg ?: 0.0) < 0 }, h, byChg)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MomUi())
}
