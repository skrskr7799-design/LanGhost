package com.langhost.ui.screens.device

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.langhost.data.model.Device
import com.langhost.ui.theme.*

internal enum class DiagnosticPhase { IDLE, RUNNING, READY, FAILED }

internal fun diagnosticPhase(running: Boolean, failed: Boolean, hasResults: Boolean): DiagnosticPhase = when {
    running -> DiagnosticPhase.RUNNING
    failed -> DiagnosticPhase.FAILED
    hasResults -> DiagnosticPhase.READY
    else -> DiagnosticPhase.IDLE
}

/** Provisional IP-only records must not inherit UI state after a new observation. */
internal data class DiagnosticEndpointKey(
    val stableId: String, val ip: String, val bssid: String, val observation: Long?
)

internal fun diagnosticEndpointKey(device: Device) = DiagnosticEndpointKey(
    device.stableId, device.ip, device.networkBssid,
    device.lastSeen.takeIf { device.mac.isBlank() }
)

@Composable
internal fun DiagnosticAction(label: String, running: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !running, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Primary)) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Primary)
        }
        Spacer(Modifier.width(8.dp))
        Text(label)
        Spacer(Modifier.width(26.dp))
    }
}

@Composable
internal fun DiagnosticStatus(phase: DiagnosticPhase, message: String) {
    val tint = when (phase) {
        DiagnosticPhase.FAILED -> Warning
        DiagnosticPhase.RUNNING -> Primary
        else -> TextSecondary
    }
    Text(message, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        minLines = 2, style = MaterialTheme.typography.bodySmall, color = tint)
}

@Composable
internal fun PortDiagnosticSection(state: DeviceDetailUiState, onScan: () -> Unit) {
    var showPorts by remember { mutableStateOf(false) }
    val phase = diagnosticPhase(state.isScanningPorts, state.portScanError != null, state.hasScannedPorts)
    val ports = state.openPorts.distinct().sorted()
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface),
        shape = CutCornerShape(12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Сканер портов", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            DiagnosticAction("Сканировать", state.isScanningPorts, onScan)
            DiagnosticStatus(phase, when (phase) {
                DiagnosticPhase.RUNNING -> "Проверяем TCP-порты…"
                DiagnosticPhase.FAILED -> "Проверка не завершена. Повторите."
                DiagnosticPhase.READY -> "Последняя проверка завершена"
                DiagnosticPhase.IDLE -> "Проверка ещё не выполнялась"
            })
            Text(if (state.hasScannedPorts) "Открытые порты: ${ports.size}" else "Открытые порты: —",
                style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Text(when {
                ports.isNotEmpty() -> ports.joinToString(" · ")
                state.hasScannedPorts -> "Не обнаружены в проверенном наборе"
                else -> "Нет результатов"
            }, minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = TechnicalTypography, color = if (ports.isNotEmpty()) Primary else TextSecondary)
            OutlinedButton(onClick = { showPorts = true }, enabled = ports.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) { Text("Все открытые порты") }
            Text("Наблюдения TCP, не оценка уязвимости. При повторной проверке виден предыдущий результат.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
    if (showPorts && ports.isNotEmpty()) {
        AlertDialog(onDismissRequest = { showPorts = false },
            title = { Text("Открытые TCP-порты") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(ports.joinToString(" · "), style = TechnicalTypography)
                }
            },
            confirmButton = { TextButton(onClick = { showPorts = false }) { Text("Закрыть") } })
    }
}
