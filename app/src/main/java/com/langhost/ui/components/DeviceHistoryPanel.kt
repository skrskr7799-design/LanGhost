package com.langhost.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.langhost.data.NetworkRepository
import com.langhost.data.PrivacyFormatter
import com.langhost.data.model.Device
import com.langhost.data.model.DeviceHistory
import com.langhost.data.model.HistoryStatus
import com.langhost.ui.theme.*
import java.text.DateFormat
import java.util.Date

@Composable
fun DeviceHistoryPanel(device: Device, repository: NetworkRepository, mask: Boolean) {
    val revision by repository.historyRevision.collectAsState()
    val network by repository.networkInfo.collectAsState()
    var history by remember(device.stableId, network.bssid, network.isConnected, network.transport, network.gateway, network.ssid, network.ipAddress, network.netmask) {
        mutableStateOf<DeviceHistory?>(null)
    }
    LaunchedEffect(device.stableId, revision, network.bssid, network.isConnected, network.transport, network.gateway, network.ssid, network.ipAddress, network.netmask) {
        history = repository.readDeviceHistory(device)
    }
    fun time(at: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))
    Surface(shape=CutCornerShape(12.dp),color=Surface,border=BorderStroke(1.dp,Border)) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ИСТОРИЯ УСТРОЙСТВА", style = MaterialTheme.typography.labelSmall, color = Primary)
            when (val current = history) {
                null -> Text("Загрузка…", color = TextSecondary)
                else -> when (current.status) {
                    HistoryStatus.UNAVAILABLE -> Text("История недоступна.", color = Warning)
                    HistoryStatus.UNTRUSTED_NETWORK -> Text("Нет надёжной привязки к текущей сети и MAC.", color = TextSecondary)
                    HistoryStatus.READY -> {
                        if (current.observations.isEmpty()) Text("Пока нет сохранённых наблюдений.", color = TextSecondary)
                        current.events.take(5).forEach { HistoryEventRow(it, mask) }
                        current.observations.take(8).forEach {
                            HorizontalDivider()
                            Text("${time(it.at)} · ${PrivacyFormatter.ip(it.address, mask)}", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                            Text(if (it.confirmed) "Подтверждён в сканировании" else "Наблюдение без подтверждения", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                            if (it.serviceTypes.isNotEmpty()) Text(it.serviceTypes.joinToString(" · "), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (current.serviceChecks.isNotEmpty()) {
                            Text("ПРОВЕРКИ TCP-ПОРТОВ", style = MaterialTheme.typography.labelSmall, color = Primary)
                            current.serviceChecks.take(5).forEach {
                                Text("${time(it.at)} · ${PrivacyFormatter.ip(it.address, mask)}", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                                Text(if (it.openPorts.isEmpty()) "Открытые порты не подтверждены" else "Открытые: ${it.openPorts.joinToString(", ")}",
                                    color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text("Отсутствие ответа не доказывает отключение устройства или закрытие порта.", color = TextTertiary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
