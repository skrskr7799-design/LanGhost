package com.langhost.data
import com.langhost.data.model.*

internal fun doctorStats(samples: List<DoctorSample>): DoctorStats {
    val responses = samples.filter { it.responded() }
    val times = responses.mapNotNull { it.latencyMs?.takeIf { ms -> ms >= 0 } }.sorted()
    val median = if (times.isEmpty()) null else times[(times.size-1)/2] + (times[times.size/2]-times[(times.size-1)/2])/2
    return DoctorStats(samples.count { it.status != DoctorCheck.SKIPPED },responses.size,
        samples.count { it.status == DoctorCheck.TIMEOUT },samples.count { it.status == DoctorCheck.UNAVAILABLE },
        median,if(times.size >= 2) times.last()-times.first() else null)
}
