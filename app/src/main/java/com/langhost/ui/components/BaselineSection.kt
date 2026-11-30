package com.langhost.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.langhost.data.PrivacyFormatter
import com.langhost.data.model.BaselineComparison
import com.langhost.data.model.BaselineChangeKind
import com.langhost.ui.theme.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun BaselineSection(baseline: BaselineComparison?, mask: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("ЭТАЛОН СЕТИ", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        if (baseline == null) {
            Text("Сохраните последнее сканирование для последующего сравнения.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            return@Column
        }
        fun date(at: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(at))
        Text("Сохранён ${date(baseline.capturedAt)} · ${baseline.baselineCount} MAC-идентификаторов", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
        if (baseline.baselinePartial) Text("Эталон имеет неполный охват.", style = MaterialTheme.typography.bodySmall, color = Warning)
        if (baseline.comparedAt == null) {
            Text("Нет сохранённого сканирования для сравнения. Запустите новое.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Text("Сравнение: ${date(baseline.comparedAt)} · ${baseline.currentCount} подтверждённых MAC", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        if (baseline.comparisonPartial) Text("Последний снимок неполный.", color = Warning, style = MaterialTheme.typography.bodySmall)
        if (baseline.totalChanges == 0) Text("Отличий по доступным наблюдениям нет.", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
        else Text("Отличий наблюдений: ${baseline.totalChanges}", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
        baseline.changes.take(10).forEach { change ->
            val address = PrivacyFormatter.ip(change.address,mask)
            val label = when (change.kind) {
                BaselineChangeKind.NEW_CONFIRMED -> "Подтверждён вне эталона: $address"
                BaselineChangeKind.ADDRESS_CHANGED -> "Изменение адреса: ${PrivacyFormatter.ip(change.previousAddress.orEmpty(),mask)} → $address"
                BaselineChangeKind.SERVICE_OBSERVED -> "Дополнительные объявления $address: ${change.services.joinToString(", ")}"
                BaselineChangeKind.NOT_RECONFIRMED -> "Не подтверждён в последнем снимке: $address"
            }
            Text(label,color = TextSecondary,style = MaterialTheme.typography.bodySmall)
        }
        if (baseline.totalChanges > 10) Text("Показаны первые 10 отличий.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
        Text("Отличие не означает угрозу. Отсутствие ответа не доказывает отключение устройства.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
    }
}
