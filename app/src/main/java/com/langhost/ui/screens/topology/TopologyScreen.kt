package com.langhost.ui.screens.topology

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.langhost.ui.components.rememberVisibleClock

import android.graphics.Paint as AndroidPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.langhost.data.NetworkRepository
import com.langhost.data.AppSettings
import com.langhost.data.AppSettingsData
import com.langhost.data.PrivacyFormatter
import com.langhost.data.model.Device
import com.langhost.data.model.DeviceType
import com.langhost.ui.components.ContentPanel
import com.langhost.ui.theme.GridLine
import com.langhost.ui.components.EmptyState
import com.langhost.ui.components.DataQualityNotice
import com.langhost.ui.components.DataNoticeTone
import com.langhost.ui.components.PageHeading
import com.langhost.ui.components.SectionHeading
import com.langhost.ui.components.StatusBadge
import com.langhost.ui.components.StatusTone
import com.langhost.ui.theme.Background
import com.langhost.ui.theme.Border
import com.langhost.ui.theme.LanGhostShapes
import com.langhost.ui.theme.Primary
import com.langhost.ui.theme.Success
import com.langhost.ui.theme.Surface
import com.langhost.ui.theme.SurfaceElevated
import com.langhost.ui.theme.TextPrimary
import com.langhost.ui.theme.TextSecondary
import com.langhost.ui.theme.TextTertiary
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private enum class TopologyPresentation(val label: String) {
    GRAPH("Схема"),
    LIST("Список")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopologyScreen(
    onBack: () -> Unit,
    onDeviceClick: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { NetworkRepository.getInstance(context) }
    val appSettings by remember(context) { AppSettings(context.applicationContext).settingsFlow }.collectAsStateWithLifecycle(initialValue = AppSettingsData(maskNetworkIdentifiers = true))
    val inventory by repository.devices.collectAsStateWithLifecycle()
    val network by repository.networkInfo.collectAsStateWithLifecycle()
    val isScanning by repository.isScanning.collectAsStateWithLifecycle()
    val coverage by repository.scanCoverage.collectAsStateWithLifecycle()
    val lastScanTime by repository.lastScanTime.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val devices = if (network.isConnected) inventory else emptyList()
    val clock by rememberVisibleClock()
    val gateway = devices.firstOrNull { it.isGateway }
    val discoveredDevices = devices.filterNot { it.isGateway }
        .sortedWith(compareByDescending<Device> { it.isOnline }.thenBy { PrivacyFormatter.deviceName(it, appSettings.maskNetworkIdentifiers).lowercase() })
    var presentation = remember { androidx.compose.runtime.mutableStateOf(TopologyPresentation.GRAPH) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("Топология", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (appSettings.maskNetworkIdentifiers) "СЕТЕВОЕ ОКРУЖЕНИЕ" else network.ssid.takeIf { it.isNotBlank() && it != "—" } ?: "СЕТЕВОЕ ОКРУЖЕНИЕ",
                            style = MaterialTheme.typography.labelSmall,
                            color = Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = TextPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { repository.scanDevices() } }, enabled = !isScanning) {
                        if (isScanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Primary)
                        else Icon(Icons.Default.Radar, contentDescription = "Сканировать сеть", tint = Primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background, titleContentColor = TextPrimary)
            )
        },
        containerColor = Background
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
        val isWideLayout = maxWidth >= 680.dp
        LazyColumn(
            modifier = Modifier.widthIn(max = 1120.dp).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                PageHeading(
                    title = "Карта локальной сети",
                    subtitle = "Обнаруженные узлы и их логическая группировка",
                    eyebrow = "NETWORK TOPOLOGY"
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    TopologyMetric(
                        value = devices.size.toString(),
                        label = "Обнаружено",
                        modifier = Modifier.weight(1f)
                    )
                    TopologyMetric(
                        value = devices.count { it.isOnline }.toString(),
                        label = "Подтверждено",
                        accent = Success,
                        modifier = Modifier.weight(1f)
                    )
                    TopologyMetric(
                        value = if (gateway == null) "—" else "1",
                        label = "Шлюз",
                        accent = Primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                ContentPanel {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Достоверность схемы", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            StatusBadge(
                                if (gateway == null) "Шлюз не найден" else "Узлы обнаружены",
                                if (gateway == null) StatusTone.Warning else StatusTone.Success
                            )
                        }
                        Text(
                            "LanGhost показывает обнаруженные устройства и их принадлежность к локальной сети. " +
                                "Физические подключения и связи между клиентами этим сканированием не подтверждаются.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        if (lastScanTime > 0L) {
                            Text(
                                "Последнее сканирование: ${java.text.SimpleDateFormat("HH:mm · dd.MM", java.util.Locale.getDefault()).format(java.util.Date(lastScanTime))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        } else {
                            Text("Данные появятся после первого сканирования.", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                        }
                        if (coverage.truncated) {
                            StatusBadge("Обнаружение ограничено лимитом сканирования", StatusTone.Warning)
                        }
                        if (isScanning) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Primary)
                                Text("Обновляем карту сети…", style = MaterialTheme.typography.labelMedium, color = Primary)
                            }
                        }
                    }
                }
            }

            if (lastScanTime <= 0L) {
                item {
                    DataQualityNotice(
                        title = "Схема ещё не подтверждена сканированием",
                        description = "Список устройств может содержать сохранённые сведения. Запустите обнаружение, чтобы получить актуальную картину текущей сети.",
                        tone = DataNoticeTone.Info
                    )
                }
            } else if (clock < lastScanTime || clock - lastScanTime > 5 * 60 * 1000L) {
                item {
                    DataQualityNotice(
                        title = "Данные топологии устарели",
                        description = "Последнее сканирование старше пяти минут. Статусы и состав узлов могут уже не отражать текущее состояние сети.",
                        tone = DataNoticeTone.Warning
                    )
                }
            }
            if (coverage.truncated) {
                item {
                    DataQualityNotice(
                        title = "Обнаружение неполное",
                        description = "Сканирование достигло установленного лимита. На карте могут отсутствовать устройства за пределами обработанного диапазона.",
                        tone = DataNoticeTone.Warning
                    )
                }
            }

            if (!isWideLayout) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    SectionHeading(title = "Представление")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TopologyPresentation.entries.forEach { option ->
                            FilterChip(
                                selected = presentation.value == option,
                                onClick = { presentation.value = option },
                                label = { Text(option.label) },
                                leadingIcon = {
                                    Icon(
                                        if (option == TopologyPresentation.GRAPH) Icons.Default.AccountTree else Icons.Default.List,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            }
            if (devices.isEmpty()) {
                item {
                    EmptyState(
                        title = if (isScanning) "Исследуем сеть" else "Карта пока пуста",
                        description = if (isScanning) {
                            "Обнаруженные устройства появятся здесь по мере завершения сканирования."
                        } else {
                            "Запустите сканирование, чтобы LanGhost обнаружил доступные устройства локальной сети."
                        },
                        icon = Icons.Default.Radar,
                        actionLabel = if (isScanning) null else "Начать сканирование",
                        onAction = if (isScanning) null else ({ scope.launch { repository.scanDevices() } })
                    )
                }
            } else if (isWideLayout) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        TopologyGraph(
                            gateway = gateway,
                            devices = discoveredDevices.take(96),
                            maskIdentifiers = appSettings.maskNetworkIdentifiers,
                            onDeviceClick = onDeviceClick,
                            modifier = Modifier.weight(1.15f)
                        )
                        ContentPanel(modifier = Modifier.weight(0.85f).height(520.dp)) {
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SectionHeading(
                                    title = "Узлы сети",
                                    actionLabel = devices.size.toString() + " всего"
                                )
                                if (gateway != null) {
                                    TopologyDeviceRow(
                                        device = gateway,
                                        isGateway = true,
                                        maskIdentifiers = appSettings.maskNetworkIdentifiers,
                                        onClick = { onDeviceClick(gateway.ip) }
                                    )
                                }
                                discoveredDevices.forEach { device ->
                                    TopologyDeviceRow(
                                        device = device,
                                        isGateway = false,
                                        maskIdentifiers = appSettings.maskNetworkIdentifiers,
                                        onClick = { onDeviceClick(device.ip) }
                                    )
                                }
                            }
                        }
                    }
                }
                if (discoveredDevices.size > 96) {
                    item {
                        Text(
                            "На схеме показаны первые 96 устройств; список справа содержит все обнаруженные узлы.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            } else if (presentation.value == TopologyPresentation.GRAPH) {
                item {
                    TopologyGraph(
                        gateway = gateway,
                        devices = discoveredDevices.take(96),
                            maskIdentifiers = appSettings.maskNetworkIdentifiers,
                        onDeviceClick = onDeviceClick
                    )
                }
                if (discoveredDevices.size > 96) {
                    item {
                        Text(
                            "На схеме показаны первые 96 устройств. Полный список доступен в режиме «Список».",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                item {
                    SectionHeading(
                        title = "Обнаруженные устройства",
                        actionLabel = "${devices.size} всего"
                    )
                }
                if (gateway != null) {
                    item {
                        TopologyDeviceRow(device = gateway, isGateway = true, maskIdentifiers = appSettings.maskNetworkIdentifiers, onClick = { onDeviceClick(gateway.ip) })
                    }
                }
                items(discoveredDevices, key = { it.stableId }) { device ->
                    TopologyDeviceRow(device = device, isGateway = false, maskIdentifiers = appSettings.maskNetworkIdentifiers, onClick = { onDeviceClick(device.ip) })
                }
            }
        }
        }
    }
}

@Composable
private fun TopologyMetric(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    accent: Color = TextPrimary
) {
    ContentPanel(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = accent, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
    }
}

@Composable
private fun TopologyGraph(
    gateway: Device?,
    devices: List<Device>,
    maskIdentifiers: Boolean,
    onDeviceClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val nodes = remember(gateway, devices) { (listOfNotNull(gateway) + devices).distinctBy { it.stableId } }
    val keys = nodes.map { it.stableId }
    val currentNodes by androidx.compose.runtime.rememberUpdatedState(nodes)
    var zoom by remember(keys) { mutableStateOf(1f) }
    var pan by remember(keys) { mutableStateOf(Offset.Zero) }
    var selectedId by remember(keys) { mutableStateOf<String?>(null) }
    val selected = nodes.firstOrNull { it.stableId == selectedId }

    ContentPanel(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("ЛОГИЧЕСКАЯ КАРТА · ${nodes.size}", style = MaterialTheme.typography.labelMedium, color = Primary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { zoom = (zoom / 1.25f).coerceIn(0.5f, 4f) }) { Text("−") }
                Text("${(zoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { zoom = (zoom * 1.25f).coerceIn(0.5f, 4f) }) { Text("+") }
                TextButton(onClick = { zoom = 1f; pan = Offset.Zero; selectedId = null }) { Text("Сброс") }
            }
            Canvas(
                modifier = Modifier.fillMaxWidth().height(380.dp).clipToBounds()
                    .pointerInput(keys) {
                        detectTransformGestures { centroid, delta, scale, _ ->
                            val next = (zoom * scale).coerceIn(0.5f, 4f)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val moved = centroid - center - (centroid - center - pan) * (next / zoom) + delta
                            val bound = 1800.dp.toPx()
                            pan = Offset(moved.x.coerceIn(-bound, bound), moved.y.coerceIn(-bound, bound))
                            zoom = next
                        }
                    }
                    .pointerInput(keys) {
                        detectTapGestures { tap ->
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val positions = topologyPositions(currentNodes, 104.dp.toPx())
                            val nearest = positions.minByOrNull { (_, point) -> (center + pan + point * zoom - tap).getDistance() }
                            selectedId = nearest?.takeIf { (center + pan + it.value * zoom - tap).getDistance() <= 24.dp.toPx() * zoom.coerceAtLeast(0.75f) }?.key
                        }
                    }
            ) {
                clipRect {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val step = 24.dp.toPx()
                    var x = 0f
                    while (x < size.width) {
                        var y = 0f
                        while (y < size.height) {
                            drawCircle(GridLine, 1.dp.toPx(), Offset(x,y))
                            y += step
                        }
                        x += step
                    }
                    val positions = topologyPositions(nodes, 104.dp.toPx()).mapValues { center + pan + it.value * zoom }
                    val root = gateway?.let { positions[it.stableId] }
                    if (root != null) {
                        nodes.filterNot { it.isGateway }.forEach { device ->
                            positions[device.stableId]?.let { point ->
                                drawLine(Primary.copy(alpha = 0.28f), root, point, strokeWidth = 1.dp.toPx(),
                                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())))
                            }
                        }
                    }
                    val paint = AndroidPaint().apply {
                        isAntiAlias = true
                        color = android.graphics.Color.rgb(225, 233, 245)
                        textSize = 11.dp.toPx() * zoom.coerceIn(0.7f, 1.5f)
                        textAlign = AndroidPaint.Align.CENTER
                    }
                    nodes.forEach { device ->
                        val point = positions[device.stableId] ?: return@forEach
                        val accent = if (device.isGateway || device.stableId == selectedId) Primary else if (device.isOnline) Success else TextTertiary
                        val radius = 20.dp.toPx() * zoom
                        drawCircle(SurfaceElevated, radius, point)
                        drawCircle(accent, radius, point, style = Stroke(1.5.dp.toPx()))
                        drawCircle(accent, 4.dp.toPx() * zoom, point)
                        if (zoom >= 0.85f) {
                            val label = if (device.isGateway) "Шлюз" else PrivacyFormatter.deviceName(device, maskIdentifiers).take(12)
                            drawContext.canvas.nativeCanvas.drawText(label, point.x, point.y + radius + 14.dp.toPx(), paint)
                        }
                    }
                }
            }
            Text("Перемещайте карту одним пальцем, масштабируйте двумя. Нажмите на узел для просмотра.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            selected?.let { device ->
                TopologyDeviceRow(device, device.isGateway, maskIdentifiers) { onDeviceClick(device.ip) }
                TextButton(onClick = { onDeviceClick(device.ip) }) { Text("Открыть профиль устройства") }
            }
            Text("Розовый — шлюз или выбор; зелёный — недавнее подтверждение; серый — нет недавнего подтверждения.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(if (gateway == null) "Шлюз не обнаружен. Связи не предполагаются." else "Пунктир — логическая группировка, не физические соединения.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
        }
    }
}

internal fun topologyPositions(nodes: List<Device>, spacing: Float): Map<String, Offset> {
    val gateway = nodes.firstOrNull { it.isGateway }
    val clients = nodes.filterNot { it.isGateway }
    return buildMap {
        gateway?.let { put(it.stableId, Offset.Zero) }
        var index = 0
        var ring = 1
        while (index < clients.size) {
            val capacity = ring * 6
            val count = minOf(capacity, clients.size - index)
            repeat(count) { slot ->
                val angle = 2.0 * PI * slot / count - PI / 2.0
                val radius = spacing * ring
                put(clients[index++].stableId, Offset(radius * cos(angle).toFloat(), radius * sin(angle).toFloat()))
            }
            ring++
        }
    }
}

@Composable
private fun TopologyDeviceRow(device: Device, isGateway: Boolean, maskIdentifiers: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = Surface,
        contentColor = TextPrimary,
        shape = LanGhostShapes.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, Border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(42.dp).background(SurfaceElevated, LanGhostShapes.control),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isGateway) Icons.Default.AccountTree else Icons.Default.Devices,
                    contentDescription = null,
                    tint = if (isGateway) Primary else TextSecondary
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(PrivacyFormatter.deviceName(device, maskIdentifiers), style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${PrivacyFormatter.ip(device.ip, maskIdentifiers)} · ${typeLabel(device.deviceType)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            StatusBadge(
                if (isGateway) "Шлюз" else if (device.isOnline) "Подтверждено" else "Не подтверждено",
                when {
                    isGateway -> StatusTone.Info
                    device.isOnline -> StatusTone.Success
                    else -> StatusTone.Neutral
                }
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

private fun typeLabel(type: DeviceType): String = when (type) {
    DeviceType.PHONE -> "Телефон"
    DeviceType.TABLET -> "Планшет"
    DeviceType.TV -> "ТВ"
    DeviceType.PC -> "ПК"
    DeviceType.LAPTOP -> "Ноутбук"
    DeviceType.ROUTER -> "Роутер"
    DeviceType.PRINTER -> "Принтер"
    DeviceType.NAS -> "NAS"
    DeviceType.CAMERA -> "Камера"
    DeviceType.IOT -> "IoT"
    DeviceType.SERVER -> "Сервер"
    DeviceType.UNKNOWN -> "Устройство"
}
