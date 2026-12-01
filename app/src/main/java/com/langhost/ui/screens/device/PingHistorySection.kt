package com.langhost.ui.screens.device

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.langhost.data.NetworkRepository
import com.langhost.data.endpointHistoryId
import com.langhost.data.model.Device
import kotlinx.coroutines.flow.flowOf
import com.langhost.data.PingHistoryStore
import com.langhost.data.PingSample
import com.langhost.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun PingHistorySection(device: Device) {
    val context = LocalContext.current
    val store = remember(context) { PingHistoryStore(context.applicationContext) }
    val repository = remember(context) { NetworkRepository.getInstance(context) }
    val historyId = remember(device) { endpointHistoryId(device) }
    val historyFlow = remember(historyId) { historyId?.let(store::historyFlow) ?: flowOf(emptyList<PingSample>()) }
    val storedSamples by historyFlow.collectAsState(initial = emptyList())
    var transientSamples by remember(diagnosticEndpointKey(device)) { mutableStateOf(emptyList<PingSample>()) }
    val samples = if (historyId == null) transientSamples else storedSamples
    val stats = remember(samples) { store.computeStats(samples) }
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(false) }
    var probeError by remember { mutableStateOf(false) }

    fun checkResponse() {
        if (probing) return
        probing = true
        probeError = false
        scope.launch {
            try {
                val ms = repository.probeDeviceTcp(device)
                if (historyId != null) store.addSample(historyId, ms)
                else transientSamples = (transientSamples + PingSample(System.currentTimeMillis(), ms)).takeLast(100)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                probeError = true
            } finally {
                probing = false
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface),
        shape = CutCornerShape(12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("История TCP-отклика", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            DiagnosticAction("Проверить", probing, ::checkResponse)
            val phase = diagnosticPhase(probing, probeError, samples.isNotEmpty())
            DiagnosticStatus(phase, when (phase) {
                DiagnosticPhase.RUNNING -> "Проверяем TCP-отклик…"
                DiagnosticPhase.FAILED -> "Проверка не завершена. Повторите."
                DiagnosticPhase.READY -> "Последние результаты TCP"
                DiagnosticPhase.IDLE -> "Проверка ещё не выполнялась"
            })
            val summary = when {
                samples.isEmpty() -> "Среднее — · мин. — · макс. —\nНеуспешные пробы —"
                samples.none { it.latencyMs != null } -> "Нет успешных TCP-подключений\nНеуспешные пробы 100%"
                else -> "Среднее ${stats.avgMs.toInt()} мс · мин. ${stats.minMs} · макс. ${stats.maxMs}\nНеуспешные пробы ${stats.lossPercent.toInt()}%"
            }
            Text(summary, minLines = 3, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            val okSamples = samples.mapNotNull { it.latencyMs?.toFloat() }
            // The chart slot exists even before the first measurement.
            Box(Modifier.fillMaxWidth().height(88.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    for (fraction in listOf(.25f, .5f, .75f)) {
                        val y = size.height * fraction
                        drawLine(Border, Offset(0f, y), Offset(size.width, y))
                    }
                    if (okSamples.isNotEmpty()) {
                        val maxY = (okSamples.maxOrNull() ?: 1f).coerceAtLeast(1f)
                        val points = okSamples.mapIndexed { index, value ->
                            Offset(if (okSamples.size == 1) size.width / 2 else size.width * index / (okSamples.size - 1),
                                (size.height - 8f).coerceAtLeast(0f) * (1f - value / maxY) + 4f)
                        }
                        if (points.size == 1) drawCircle(Primary, radius = 4f, center = points.single())
                        else {
                            val path = Path().apply {
                                points.forEachIndexed { index, point ->
                                    if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                                }
                            }
                            drawPath(path, color = Primary, style = Stroke(width = 3f))
                        }
                    }
                }
                if (okSamples.isEmpty()) Text("Нет успешных измерений", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
            }
            Text("TCP 80 / 443 / 22, не ICMP. Отсутствие ответа не доказывает недоступность устройства.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            if (historyId == null) Text("История только для текущего наблюдения.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}
