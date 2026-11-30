package com.langhost.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.langhost.data.NetworkRepository
import com.langhost.data.model.*
import com.langhost.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun NetworkDoctorPanel(repository: NetworkRepository) {
    val route by repository.diagnosticRouteRevision.collectAsState()
    val scanning by repository.isScanning.collectAsState()
    val historyRevision by repository.historyRevision.collectAsState()
    var history by remember(route) { mutableStateOf(DoctorHistory()) }
    LaunchedEffect(route,historyRevision) { history = repository.readDoctorHistory() }
    var report by remember(route) { mutableStateOf<DoctorReport?>(null) }
    var stage by remember(route) { mutableStateOf<DoctorStage?>(null) }
    var error by remember(route) { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var external by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(route) { job?.cancel(); job = null }
    Surface(shape=CutCornerShape(16.dp),color=Surface,border=BorderStroke(1.dp,Border)) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("NETWORK DOCTOR",color = Primary,style = MaterialTheme.typography.labelMedium)
            Text("Почему сеть работает плохо?",color = TextPrimary,style = MaterialTheme.typography.titleLarge)
            Text("Проверка текущего маршрута Android. VPN не обходится. Результат отражает только измеренные участки.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(checked = external,onCheckedChange = { external = it },enabled = stage == null)
                Column {
                    Text("Проверять интернет",color = TextPrimary,style = MaterialTheme.typography.bodyMedium)
                    Text("TCP: 1.1.1.1, 8.8.8.8, IPv6 Cloudflare; DNS: example.com / example.org; TLS: example.com. Без HTTP-запросов.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
                }
            }
            Button(onClick = {
                if(job?.isActive == true) return@Button
                val capturedRoute = route
                val includeExternal = external
                error = ""; report = null; stage = DoctorStage.LOCAL
                job = scope.launch {
                    try {
                        val result = repository.runNetworkDoctor(includeExternal) { next ->
                            // Snapshot state updates are thread-safe; never attach stale report after a route switch.
                            if (repository.diagnosticRouteRevision.value == capturedRoute) stage = next
                        }
                        if (repository.diagnosticRouteRevision.value == capturedRoute) {
                            report = result
                            if (result == null) error = "Другая проверка уже выполняется. Повторите после её завершения."
                        }
                    } catch (cancelled: CancellationException) {
                        if (repository.diagnosticRouteRevision.value == capturedRoute) error = "Проверка отменена или маршрут недоступен."
                        throw cancelled
                    } catch (_: Exception) { if(repository.diagnosticRouteRevision.value == capturedRoute) error = "Не удалось выполнить диагностику." }
                    finally { if (repository.diagnosticRouteRevision.value == capturedRoute) stage = null }
                }
            },enabled = stage == null && !scanning,shape=CutCornerShape(10.dp),modifier = Modifier.fillMaxWidth()) { Text("Запустить диагностику") }
            stage?.let {
                DoctorProgress(it,external)
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(),color=Primary)
                Text(when(it) {
                    DoctorStage.LOCAL -> "Локальная сеть и шлюз"
                    DoctorStage.INTERNET -> "Доступность внешних адресов"
                    DoctorStage.DNS -> "DNS-разрешение"
                    DoctorStage.TLS -> "TLS-соединение"
                    DoctorStage.COMPLETE -> "Формирование результата"
                },color = TextSecondary,style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { job?.cancel() }) { Text("Отменить") }
            }
            if (error.isNotBlank()) Text(error,color = Warning,style = MaterialTheme.typography.bodySmall)
            report?.let { DoctorResults(it) }
            DoctorHistorySection(history)
        }
    }
}

@Composable
private fun DoctorResults(report: DoctorReport) {
    fun sample(s: DoctorSample): String = when(s.status) {
        DoctorCheck.OPEN -> "Ответ / подключение"
        DoctorCheck.REFUSED -> "Отказ TCP (ответ)"
        DoctorCheck.TIMEOUT -> "Нет ответа"
        DoctorCheck.FAILED -> "Ошибка"
        DoctorCheck.UNAVAILABLE -> "Недоступна проверка"
        DoctorCheck.SKIPPED -> "Не проверялось"
    } + (s.latencyMs?.let { " · $it мс" } ?: "")
    if (report.archiveFailed) Text("Результат получен, но не сохранён в архив.",color = Warning,style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    Text("РЕЗУЛЬТАТЫ",color = TextSecondary,style = MaterialTheme.typography.labelMedium)
    Text("Маршрут: ${report.transport.name} · Android Internet: ${when(report.validated) { true -> "подтверждён"; false -> "не подтверждён"; null -> "неизвестно" }}",color = TextPrimary,style = MaterialTheme.typography.bodySmall)
    report.signalDbm?.let { Text("Wi-Fi: $it dBm · PHY: ${report.linkSpeedMbps?.let { speed -> "$speed Мбит/с" } ?: "—"}",color = TextSecondary,style = MaterialTheme.typography.bodySmall) }
    Text("Шлюз TCP/443: " + if (report.gateway.isEmpty()) "нет применимой проверки" else statsText(com.langhost.data.doctorStats(report.gateway)),color = TextSecondary,style = MaterialTheme.typography.bodySmall)
    if (report.externalEnabled) {
        if (report.externalSeries.isEmpty()) Text("Внешний TCP: нет применимого маршрута",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
        report.externalSeries.forEach { series -> Text("${series.target}: ${statsText(com.langhost.data.doctorStats(series.samples))}",color = TextSecondary,style = MaterialTheme.typography.bodySmall) }
        report.dns.forEachIndexed { index, dns ->
            Text("DNS ${if(index == 0) "example.com" else "example.org"}: ${sample(DoctorSample(dns.status,dns.latencyMs))} · адресов: ${dns.addressCount}",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
        }
        Text("TLS example.com: ${sample(report.tls)}",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
    } else Text("Внешние проверки не запускались.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    val focus = com.langhost.data.doctorFocus(report)
    Surface(shape=CutCornerShape(12.dp),color=SurfaceHighlight,border=BorderStroke(1.dp,Primary.copy(alpha=.35f))) {
    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(SurfaceHighlight,SurfaceElevated))).padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
    Text("ЛОКАЛИЗАЦИЯ ПРОБЛЕМЫ",color=Primary,style=MaterialTheme.typography.labelSmall)
    Text(when(focus) {
        DoctorFocus.PORTAL -> "Приоритет: авторизация сети"
        DoctorFocus.DNS -> "Приоритет: проверить DNS"
        DoctorFocus.TLS -> "Приоритет: проверить TLS"
        DoctorFocus.LOCAL_LINK -> "Приоритет: локальное Wi-Fi соединение"
        DoctorFocus.EXTERNAL_PATH -> "Приоритет: внешний маршрут или фильтрация"
        DoctorFocus.TARGET_SPECIFIC -> "Различия между внешними целями; проверьте маршруты и фильтрацию"
        DoctorFocus.TESTED_OK -> "Проверенные внешние участки доступны"
        DoctorFocus.UNKNOWN -> "Причина пока не локализована"
    },color = TextPrimary,style = MaterialTheme.typography.titleMedium)
    Text("Приоритет проверки — гипотеза, а не доказанная причина.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
    }
    }
    Text("ВЫВОДЫ И РЕКОМЕНДАЦИИ",color = TextSecondary,style = MaterialTheme.typography.labelMedium)
    report.findings.forEach { finding ->
        val (title,body) = when(finding) {
            DoctorFinding.NO_DEFAULT_NETWORK -> "Нет маршрута" to "Подключитесь к сети и повторите."
            DoctorFinding.VPN_ACTIVE -> "Активен VPN" to "Проверки идут через него. Сравните результаты без VPN только если это допустимо."
            DoctorFinding.CAPTIVE_PORTAL -> "Android обнаружил captive portal" to "Проверьте страницу авторизации сети."
            DoctorFinding.WEAK_WIFI -> "Слабый Wi-Fi сигнал" to "Приблизьтесь к точке доступа и повторите. RSSI не измеряет загруженность канала."
            DoctorFinding.GATEWAY_UNCONFIRMED -> "Шлюз не ответил на TCP/443" to "Проверьте локальное соединение; порт может фильтроваться даже на исправном шлюзе."
            DoctorFinding.GATEWAY_VARIABLE -> "Нестабильные ответы шлюза" to "Повторите рядом с точкой доступа или по Ethernet. Это не измерение ICMP-потерь."
            DoctorFinding.EXTERNAL_UNCONFIRMED -> "Внешние TCP-подключения не подтверждены" to "Проверьте маршрутизацию, ограничения сети и провайдера. Выбранные адреса могут блокироваться."
            DoctorFinding.DNS_SUSPECTED -> "Возможна проблема DNS" to "Числовой внешний адрес доступен, но оба DNS-запроса неуспешны. Проверьте Private DNS и настройки резолвера."
            DoctorFinding.TLS_UNCONFIRMED -> "TLS не подтверждён" to "DNS дал ответ, но проверка TLS не удалась. Возможны проблемы маршрута, времени устройства, сертификатов или фильтрации."
            DoctorFinding.TESTED_PATH_OK -> "Проверенные внешние участки работают" to "TCP, DNS и TLS подтверждены для выбранных целей. Скорость и остальные сервисы не измерялись."
            DoctorFinding.INSUFFICIENT_EVIDENCE -> "Недостаточно данных для диагноза" to "Повторите проверку или включите внешние тесты, если это допустимо."
        }
        Surface(shape=LanGhostShapes.card,color=SurfaceElevated,border=BorderStroke(1.dp,Border)) {
            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(title,color = if(finding == DoctorFinding.TESTED_PATH_OK) Success else TextPrimary,style = MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
                Text(body,color = TextSecondary,style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Text("Задержки относятся к TCP/DNS/TLS, не к ICMP ping. PHY-скорость не равна скорости интернета.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
}

private fun statsText(stats: DoctorStats): String =
    "${stats.responses}/${stats.attempted} ответов · тайм-ауты: ${stats.timeouts} · недоступно: ${stats.unavailable}" +
        (stats.medianMs?.let { " · медиана $it мс" } ?: "") +
        (stats.spreadMs?.let { " · разброс $it мс" } ?: "")

@Composable
private fun DoctorHistorySection(history: DoctorHistory) {
    HorizontalDivider()
    Text("ИСТОРИЯ ДИАГНОСТИКИ",color = TextSecondary,style = MaterialTheme.typography.labelMedium)
    if (!history.available) {
        Text("История доступна только для надёжно идентифицированной сети Wi-Fi; либо архив недоступен.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
        return
    }
    Text("До 12 последних записей текущей сети. Хранятся до 30 дней, максимум 256 записей для всех сетей.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
    if (history.entries.isEmpty()) Text("Пока нет записей.",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
    history.entries.forEach { entry ->
        val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(entry.checkedAt))
        Surface(shape=LanGhostShapes.card,color=SurfaceElevated,border=BorderStroke(1.dp,Border)) {
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Text("$date · ${if(entry.externalEnabled) "с интернетом" else "локально"}",color = TextPrimary,style = MaterialTheme.typography.titleSmall)
        Text("Шлюз: ${statsText(entry.gateway)} · RSSI: ${entry.signalDbm?.let { "$it dBm" } ?: "—"}",color = TextSecondary,style = MaterialTheme.typography.bodySmall)
        entry.targets.forEach { target -> Text("${target.target}: ${target.opened} подключений · ${statsText(target.stats)}",color = TextSecondary,style = MaterialTheme.typography.bodySmall) }
        Text("Выводы: ${entry.findings.size}",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
        }
        }
    }
    Text("Разброс — максимум минус минимум измеренных TCP-задержек, не ICMP jitter. История не доказывает непрерывную доступность.",color = TextTertiary,style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DoctorProgress(stage:DoctorStage,external:Boolean) {
    val stages=if(external) listOf(DoctorStage.LOCAL to "Локальная сеть",DoctorStage.INTERNET to "Внешний TCP",DoctorStage.DNS to "DNS",DoctorStage.TLS to "TLS",DoctorStage.COMPLETE to "Результат") else listOf(DoctorStage.LOCAL to "Локальная сеть",DoctorStage.COMPLETE to "Результат")
    val active=stages.indexOfFirst { it.first==stage }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        stages.forEachIndexed { index,item ->
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val tone=if(index==active) Primary else TextSecondary
                Box(Modifier.size(24.dp).background(tone.copy(alpha=.12f),CutCornerShape(5.dp)),contentAlignment=Alignment.Center) {
                    Text((index+1).toString(),color=tone,style=TechnicalTypography)
                }
                Text(item.second,modifier=Modifier.weight(1f),color=if(index==active) TextPrimary else TextSecondary,style=MaterialTheme.typography.bodySmall)
                Text(if(index==active) "Выполняется" else if(active>=0 && index<active) "Этап пройден" else "Ожидает",color=tone,style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}
