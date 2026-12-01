package com.langhost.ui.screens.security
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.langhost.data.*
import com.langhost.data.model.*
import com.langhost.ui.theme.*

@Composable
internal fun NetworkDriftPanel(history: NetworkHistory, now: Long, scanning: Boolean, mask: Boolean, acknowledged: Set<String>, onAcknowledge: (String, Boolean) -> Unit) {
    com.langhost.ui.components.ContentPanel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("NETWORK DRIFT", style = MaterialTheme.typography.labelSmall, color = Primary)
            Text("Изменения относительно эталона",style=MaterialTheme.typography.titleMedium,color=TextPrimary)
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
                    Surface(shape=CutCornerShape(10.dp),color=SurfaceElevated,border=BorderStroke(1.dp,Border)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    val accepted = change.kind == BaselineChangeKind.NEW_CONFIRMED && change.identityToken in acknowledged
                    val review = driftPriority(change.kind) == DriftPriority.REVIEW && !accepted
                    Text(when(change.kind) {
                        BaselineChangeKind.NEW_CONFIRMED -> if (accepted) "Знакомое устройство вне эталона" else "Устройство вне эталона"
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
                    if (change.kind == BaselineChangeKind.NEW_CONFIRMED) change.identityToken?.let { token ->
                        TextButton(onClick = { onAcknowledge(token,!accepted) }) {
                            Text(if(accepted) "Отменить подтверждение" else "Подтвердить знакомое устройство")
                        }
                    }
                    }
                    }
                }
                Text("Подтверждение не скрывает другие находки безопасности.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
                Text("Изменения не доказывают вторжение. Показано до 12 записей.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
