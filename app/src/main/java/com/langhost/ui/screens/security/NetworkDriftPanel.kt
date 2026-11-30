package com.langhost.ui.screens.security
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.langhost.data.*
import com.langhost.data.model.*
import com.langhost.ui.theme.*

@Composable
internal fun NetworkDriftPanel(history: NetworkHistory, now: Long, scanning: Boolean, mask: Boolean) {
    com.langhost.ui.components.ContentPanel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("NETWORK DRIFT", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            val comparison = if (scanning) null else currentDrift(history,now)
            if (comparison == null) {
                Text(when {
                    scanning -> "Ожидаем завершения сканирования."
                    history.lastWriteFailed -> "Архив не обновлён. Сравнение недоступно."
                    history.status != HistoryStatus.READY -> "История текущей сети недоступна."
                    history.baseline == null -> "Сохраните эталон сети на главном экране."
                    else -> "Обновите инвентаризацию для актуального сравнения."
                }, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            } else {
                Text("Эталон: ${comparison.baselineCount} · подтверждено сейчас: ${comparison.currentCount}",color = TextSecondary)
                if (comparison.baselinePartial || comparison.comparisonPartial) Text("Неполное покрытие: изменения могут быть пропущены.",color = Warning)
                Text("Изменений: ${comparison.totalChanges}",color = TextPrimary)
                comparison.changes.take(12).forEach { change ->
                    HorizontalDivider()
                    val review = driftPriority(change.kind) == DriftPriority.REVIEW
                    Text(when(change.kind) {
                        BaselineChangeKind.NEW_CONFIRMED -> "Устройство вне эталона"
                        BaselineChangeKind.ADDRESS_CHANGED -> "Изменение IP"
                        BaselineChangeKind.SERVICE_OBSERVED -> "Дополнительное объявление DNS-SD"
                        BaselineChangeKind.NOT_RECONFIRMED -> "Не подтверждено повторно"
                    },color = if(review) Warning else TextPrimary)
                    Text(PrivacyFormatter.ip(change.address,mask) + (change.previousAddress?.let { " · ранее " + PrivacyFormatter.ip(it,mask) } ?: ""),color = TextSecondary)
                    Text(when(change.kind) {
                        BaselineChangeKind.NEW_CONFIRMED -> "Сверьте устройство с ожидаемыми клиентами. MAC может изменяться."
                        BaselineChangeKind.ADDRESS_CHANGED -> "Возможное обычное изменение DHCP."
                        BaselineChangeKind.SERVICE_OBSERVED -> "Объявление в архиве: ${change.services.joinToString()}. Не подтверждает открытый порт; старые записи могли содержать кеш."
                        BaselineChangeKind.NOT_RECONFIRMED -> "Не означает отключение устройства."
                    },color = TextSecondary,style = MaterialTheme.typography.bodySmall)
                }
                Text("Изменения не доказывают вторжение. Показано до 12 записей.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
