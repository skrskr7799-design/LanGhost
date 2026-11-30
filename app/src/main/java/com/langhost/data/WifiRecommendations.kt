package com.langhost.data
import com.langhost.data.model.WifiNetwork

internal data class WifiRecommendation(val title:String,val evidence:String,val action:String,val review:Boolean=false)
internal fun wifiRecommendations(networks:List<WifiNetwork>,bssid:String?,samples:List<WifiSignalSample>,updated:Boolean):List<WifiRecommendation> {
    if(!updated || networks.isEmpty()) return listOf(WifiRecommendation("Нужен свежий снимок","Нет подтверждённых свежих результатов.","Повторите сканирование."))
    val current = networks.singleOrNull { it.isCurrent && !bssid.isNullOrBlank() && it.bssid.equals(bssid,true) }
        ?: return listOf(WifiRecommendation("Текущая точка не подтверждена","Нет однозначного совпадения BSSID.","Подключитесь к своей сети и повторите сканирование."))
    return buildList {
        if(current.security.equals("Open",true) || current.security.equals("WEP",true) || current.security.equals("WPA",true))
            add(WifiRecommendation("Проверьте защиту","Точка объявляет ${current.security}.","Для своей сети рассмотрите WPA2-AES или WPA3 при совместимости устройств.",true))
        if(current.wpsAdvertised) add(WifiRecommendation("Проверьте WPS","Точка объявляет WPS; режим и доступность PIN не подтверждены.","Если WPS не нужен, проверьте возможность отключения в настройках своего роутера.",true))
        if(current.signalDbm in -100..-75) add(WifiRecommendation("Слабый сигнал","Последнее наблюдение: ${current.signalDbm} dBm.","Сравните сигнал ближе к точке доступа и проверьте размещение.",true))
        val stats = wifiSignalStats(samples)
        if(stats != null && stats.spreadDb >= 12) add(WifiRecommendation("Сигнал меняется","Разброс ${stats.spreadDb} dB по ${samples.size} наблюдениям.","Повторите замеры в одном месте; проверьте локальный путь в Network Doctor.",true))
        val neighbors = networks.filter { !it.bssid.equals(current.bssid,true) && it.frequencyBand == current.frequencyBand }
        if(current.frequencyBand == "2.4 GHz" && current.channelWidthMhz == 40 && neighbors.any { spectralOverlap(it,current.frequencyMhz,20)>0 })
            add(WifiRecommendation("Рассмотрите ширину 20 МГц","Объявлена полоса 40 МГц и наблюдаются перекрывающиеся точки.","Сравните работу на 20 МГц в настройках своего роутера.",true))
        if(neighbors.isNotEmpty()) {
            val advice = ChannelAnalyzer.analyze(neighbors,0)
            val loads = when(current.frequencyBand) { "2.4 GHz" -> advice.band24; "5 GHz" -> advice.band5; "6 GHz" -> advice.band6; else -> emptyList() }
            val present = loads.firstOrNull { it.channel == current.channel }
            val best = loads.minByOrNull { it.score }
            if(present != null && best != null && present.score >= 100 && best.score*2 <= present.score)
                add(WifiRecommendation("Сравните альтернативный канал","Канал ${best.channel} имеет меньшую оценку перекрытия соседями для полосы 20 МГц.","Проверьте допустимость канала, DFS и ширину полосы в настройках роутера; повторите замеры.",true))
        }
        if(isEmpty()) add(WifiRecommendation("Явных признаков по снимку нет","Доступные наблюдения не дали оснований для конкретного изменения.","При проблемах со скоростью используйте Network Doctor; отсутствие признаков не гарантирует качество связи."))
    }
}
