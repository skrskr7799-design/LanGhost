package com.langhost.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.langhost.data.model.ScanProgress
import com.langhost.data.model.ScanStage
import com.langhost.ui.theme.*

@Composable
fun InventoryScanProgress(progress: ScanProgress, onCancel: () -> Unit) {
    val label = when (progress.stage) {
        ScanStage.IDLE, ScanStage.COMPLETED -> return
        ScanStage.PREPARING -> "Подготовка сетевого интерфейса"
        ScanStage.TCP_FIRST_PASS -> "TCP · первый проход"
        ScanStage.TCP_RETRY -> "TCP · повторные проверки"
        ScanStage.SUPPLEMENTAL -> "ARP, DNS-SD, SSDP и доступность"
        ScanStage.IPV6_VERIFY -> "IPv6 · проверка обнаруженных адресов"
        ScanStage.ENRICHING -> "Обработка устройств"
        ScanStage.FINALIZING -> "Сохранение результатов"
        ScanStage.CANCELLING -> "Остановка сканирования"
        ScanStage.CANCELLED -> "Сканирование отменено"
        ScanStage.NETWORK_CHANGED -> "Сеть изменилась — проверка остановлена"
        ScanStage.UNAVAILABLE -> "Локальная сеть недоступна"
        ScanStage.FAILED -> "Сканирование завершилось ошибкой"
    }
    ContentPanel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (progress.running) {
                if (progress.total > 0 && progress.stage != ScanStage.CANCELLING) {
                    LinearProgressIndicator(progress = { progress.completed.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth(), color = Primary)
                    Text("${progress.completed} / ${progress.total} задач текущего этапа", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
                }
                if (progress.canCancel) OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text("Отменить")
                }
            } else {
                Text("Последний завершённый отчёт сохранён, если сеть не изменилась.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
