package com.langhost.data
import com.langhost.data.model.WifiNetwork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class WifiSignalSample(val scope:String,val bssid:String,val elapsedMs:Long,val dbm:Int)
internal data class WifiSignalStats(val medianDbm:Int,val spreadDb:Int)
internal fun wifiSignalStats(samples:List<WifiSignalSample>):WifiSignalStats? {
    if(samples.size < 3) return null
    val values = samples.map { it.dbm }.sorted()
    val median = if(values.size%2==1) values[values.size/2] else (values[values.size/2-1]+values[values.size/2])/2
    return WifiSignalStats(median,values.last()-values.first())
}
internal class WifiSignalHistory {
    private val state = MutableStateFlow(emptyList<WifiSignalSample>())
    val samples = state.asStateFlow()
    @Synchronized fun observe(scope:String?,bssid:String?,networks:List<WifiNetwork>,updated:Boolean,now:Long) {
        if(scope == null || bssid.isNullOrBlank()) { state.value = emptyList(); return }
        val old = state.value.filter { it.scope == scope && it.bssid.equals(bssid,true) && now-it.elapsedMs in 0..1800000 }
        state.value = old
        if(!updated) return
        val network = networks.singleOrNull { it.bssid.equals(bssid,true) && it.isCurrent } ?: return
        val at = network.observedElapsedMs ?: return
        if(now-at !in 0..30000 || network.signalDbm !in -100..-20 || old.any { it.elapsedMs >= at }) return
        state.value = (old+WifiSignalSample(scope,bssid,at,network.signalDbm)).takeLast(120)
    }
}
