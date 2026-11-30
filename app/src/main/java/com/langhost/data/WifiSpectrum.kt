package com.langhost.data
import com.langhost.data.model.WifiNetwork
import kotlin.math.abs

internal fun spectrumSegments(network: WifiNetwork): List<Pair<Int,Int>> {
    val primary = network.frequencyMhz
    val band24 = primary in 2400..2500
    val width = network.channelWidthMhz?.takeIf { it in listOf(20,40,80,160,320) && (!band24 || it <= 40) && (it != 320 || primary >= 5955) }
    val center = network.centerFrequency0Mhz
    val segmentWidth = if(network.nonContiguous80) 80 else width ?: 20
    val validCenter = center != null && abs(center-primary) < segmentWidth/2
    val segments = if(width != null && validCenter) {
        val first = center!! to segmentWidth
        val second = network.centerFrequency1Mhz
        if(network.nonContiguous80 && width == 160 && second != null && abs(second-center) >= 80 && second in 4900..7125 &&
            ((primary < 5900 && second < 5900) || (primary >= 5900 && second >= 5900))) listOf(first,second to 80)
        else listOf(first)
    } else listOf(primary to if(band24) 22 else 20)
    return segments
}

internal fun spectralOverlap(network: WifiNetwork, candidateCenter: Int, candidateWidth: Int): Double {
    val segments = spectrumSegments(network)
    val low = candidateCenter-candidateWidth/2.0
    val high = candidateCenter+candidateWidth/2.0
    return segments.sumOf { (c,w) -> (minOf(high,c+w/2.0)-maxOf(low,c-w/2.0)).coerceAtLeast(0.0) }.div(candidateWidth).coerceIn(0.0,1.0)
}
