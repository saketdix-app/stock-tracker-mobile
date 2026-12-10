package com.saket.stockmarket

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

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

data class HomeUi(val snap: Snapshot = Snapshot(), val topFno: List<Pick> = emptyList(), val movers: List<Pick> = emptyList())

class HomeVM : RefreshVM() {
    val ui: StateFlow<HomeUi> = Hub.state().map { s ->
        landed(s)
        val ranked = s.picks.filter { it.status == "Ready" || it.status == "Watch" }.sortedByDescending { it.score }
        HomeUi(s, ranked.take(3), s.picks.filter { it.avoid.isEmpty() }.sortedByDescending { kotlin.math.abs(it.chg) }.take(3))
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
