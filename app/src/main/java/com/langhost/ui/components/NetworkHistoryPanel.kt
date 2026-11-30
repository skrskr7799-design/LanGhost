package com.langhost.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.langhost.data.model.HistoryStatus
import com.langhost.data.model.NetworkHistory
import com.langhost.ui.screens.dashboard.DashboardViewModel
import com.langhost.ui.theme.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun NetworkHistoryPanel(viewModel: DashboardViewModel, lastScanTime: Long, scanning: Boolean, mask: Boolean) {
    var history by remember { mutableStateOf<NetworkHistory?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(lastScanTime, scanning, revision) {
        if (!scanning && !clearing) history = viewModel.readNetworkHistory()
    }
    ContentPanel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ИСТОРИЯ СЕТИ", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            when (val current = history) {
                null -> Text("Загрузка истории…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                else -> when (current.status) {
                    HistoryStatus.UNTRUSTED_NETWORK -> Text("История доступна для Wi-Fi с известным BSSID. Неоднозначные сети не объединяются.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    HistoryStatus.UNAVAILABLE -> Text("Не удалось прочитать локальную историю.", style = MaterialTheme.typography.bodySmall, color = Warning)
                    HistoryStatus.READY -> {
                        Text("${current.totalScans} сканирований · ${current.retainedIdentities} MAC-идентификаторов", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (current.scans.isEmpty()) Text("Завершите сканирование для создания первой записи.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        if (current.events.isNotEmpty()) {
                            Text("СЕТЕВЫЕ СОБЫТИЯ", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            current.events.take(5).forEach { event -> HistoryEventRow(event, mask) }
                        }
                        current.scans.forEach { scan ->
                            HorizontalDivider()
                            Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(scan.finishedAt)), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                            Text("IPv4: ${scan.confirmedIpv4} подтверждено / ${scan.observedIpv4} наблюдений · проверено ${scan.checkedIpv4}/${scan.plannedIpv4}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Text("IPv6: ${scan.confirmedIpv6} TCP-ответов / ${scan.observedIpv6} адресов" + if (scan.partial) " · частичный охват" else "", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
            if (history?.lastWriteFailed == true) Text("Последнее сканирование не удалось записать в архив. Текущий инвентарь доступен.", style = MaterialTheme.typography.bodySmall, color = Warning)
            Text("До 30 дней, максимум 256 сканирований на все сети. Наблюдение адреса не доказывает физическую идентичность.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
            if (error) Text("Очистка не выполнена. Повторите после окончания сканирования.", style = MaterialTheme.typography.bodySmall, color = Warning)
            TextButton(onClick = { confirm = true }, enabled = !scanning && !clearing) { Text("Очистить историю всех сетей") }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Очистить историю?") },
        text = { Text("Будут удалены все записи сканирований и наблюдений. Пользовательские имена, заметки и настройки останутся.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            clearing = true
            scope.launch {
                try { error = !viewModel.clearNetworkHistory() }
                finally { clearing = false; revision++ }
            }
        }) { Text("Очистить") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } }
    )
}

@Composable
internal fun HistoryEventRow(event: com.langhost.data.model.HistoryEvent, mask: Boolean) {
    val address = com.langhost.data.PrivacyFormatter.ip(event.address, mask)
    val description = when (event.kind) {
        com.langhost.data.model.HistoryEventKind.NEW_CONFIRMED -> "Впервые подтверждён в сохранённой истории: $address"
        com.langhost.data.model.HistoryEventKind.ADDRESS_CHANGED ->
            "Адрес MAC-идентификатора изменился: ${com.langhost.data.PrivacyFormatter.ip(event.previousAddress.orEmpty(), mask)} → $address"
    }
    Text(description, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(event.at)),
        style = MaterialTheme.typography.labelSmall, color = TextTertiary)
}
