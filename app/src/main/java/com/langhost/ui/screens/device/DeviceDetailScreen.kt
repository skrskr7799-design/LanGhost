package com.langhost.ui.screens.device

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.langhost.data.NetworkRepository
import com.langhost.data.canPersistDeviceIdentity
import com.langhost.data.AppSettings
import com.langhost.data.AppSettingsData
import com.langhost.data.PrivacyFormatter
import com.langhost.data.WolProfile
import com.langhost.data.WolProfiles
import com.langhost.data.model.DeviceType
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource
import com.langhost.ui.theme.*
import com.langhost.ui.components.ContentPanel
import com.langhost.ui.components.ErrorState
import com.langhost.ui.components.LoadingState
import com.langhost.ui.theme.TechnicalTypography
import com.langhost.ui.components.StatusBadge
import com.langhost.ui.components.StatusTone
import com.langhost.ui.util.QuickActions
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceDetailScreen(
    deviceIp: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appSettings by remember(context) { AppSettings(context.applicationContext).settingsFlow }.collectAsState(initial = AppSettingsData(maskNetworkIdentifiers = true))
    val scope = rememberCoroutineScope()
    val viewModel: DeviceDetailViewModel = viewModel(
        key = deviceIp,
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DeviceDetailViewModel(
                    context.applicationContext as android.app.Application,
                    deviceIp
                ) as T
            }
        }
    )

    val state by viewModel.uiState.collectAsState()
    val device = state.device
    val canCustomize = device?.let(::canPersistDeviceIdentity) == true
    val repository = remember(context) { NetworkRepository.getInstance(context) }
    var wolSending by remember { mutableStateOf(false) }

    fun copyToClipboard(label: String, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val safeValue = when (label) {
            "IP" -> PrivacyFormatter.ip(value, appSettings.maskNetworkIdentifiers)
            "MAC" -> PrivacyFormatter.mac(value, appSettings.maskNetworkIdentifiers)
            else -> value
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, safeValue))
        Toast.makeText(context, "$label скопирован", Toast.LENGTH_SHORT).show()
    }

    fun formatTime(timestamp: Long): String {
        if (timestamp == 0L) return "—"
        return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("ru")).format(Date(timestamp))
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Профиль устройства",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text("DEVICE DOSSIER",style=MaterialTheme.typography.labelSmall,color=Primary)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = TextPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.toggleFavorite() }, enabled = canCustomize && !state.isSaving) {
                        Icon(if (state.isFavorite) Icons.Default.Star else Icons.Default.StarBorder, "Избранное", tint = if (state.isFavorite) Secondary else TextPrimary)
                    }
                    IconButton(onClick = { viewModel.toggleWatched() }, enabled = canCustomize && !state.isSaving) {
                        Icon(if (state.isWatched) Icons.Default.Visibility else Icons.Default.VisibilityOff, "Наблюдение", tint = if (state.isWatched) Primary else TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background, titleContentColor = TextPrimary)
            )
        },
        containerColor = Background
    ) { padding ->
        if (device == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Устройство не найдено", color = TextSecondary)
            }
            return@Scaffold
        }

        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val wide=maxWidth>=680.dp
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            state.saveError?.let { message ->
                ErrorState(
                    title = "Не удалось сохранить изменения",
                    description = message,
                    onRetry = { viewModel.saveCustomization() }
                )
            }
            androidx.compose.material3.Surface(shape=CutCornerShape(16.dp),color=Surface,border=BorderStroke(1.dp,Border)) {
                Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(SurfaceElevated,Surface,Background))).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        androidx.compose.material3.Surface(
                            color = if (device.isOnline) Primary.copy(alpha = 0.12f) else SurfaceElevated,
                            shape = LanGhostShapes.card
                        ) {
                            Box(modifier = Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                                Icon(deviceTypeIcon(device.deviceType), contentDescription = null, tint = if (device.isOnline) Primary else TextSecondary, modifier = Modifier.size(29.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(PrivacyFormatter.deviceName(device, appSettings.maskNetworkIdentifiers), style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text(device.vendor.ifBlank { typeLabel(device.deviceType) }, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        IconButton(onClick = { viewModel.toggleFavorite() }, enabled = canCustomize && !state.isSaving) {
                            Icon(if (state.isFavorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = "Избранное", tint = if (state.isFavorite) Secondary else TextSecondary)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusBadge(if (device.isOnline) "Подтверждено" else "Не подтверждено", if (device.isOnline) StatusTone.Success else StatusTone.Neutral)
                        if (device.isGateway) StatusBadge("Шлюз", StatusTone.Info)
                        if (device.isLocalDevice) StatusBadge("Это устройство", StatusTone.Warning)
                        if (state.isWatched) StatusBadge("Наблюдение", StatusTone.Info)
                    }
                    Text("Последнее подтверждение · "+formatTime(device.lastConfirmedOnline),style=MaterialTheme.typography.labelSmall,color=TextSecondary)
                    HorizontalDivider(color = Divider)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("IP-АДРЕС", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            Text(PrivacyFormatter.ip(device.ip, appSettings.maskNetworkIdentifiers), style = TechnicalTypography, color = TextPrimary, fontWeight = FontWeight.Medium)
                        }
                        IconButton(onClick = { copyToClipboard("IP", device.ip) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Скопировать IP", tint = Primary)
                        }
                    }
                    if (device.mac.isNotBlank()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("MAC-АДРЕС", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                                Text(PrivacyFormatter.mac(device.mac, appSettings.maskNetworkIdentifiers), style = TechnicalTypography, color = TextSecondary)
                            }
                            IconButton(onClick = { copyToClipboard("MAC", device.mac) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Скопировать MAC", tint = Primary)
                            }
                        }
                    }
                }
            }
            val identity: @Composable () -> Unit = {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = LanGhostShapes.card, border = androidx.compose.foundation.BorderStroke(1.dp, Border.copy(alpha = 0.72f))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Информация об устройстве", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    HorizontalDivider(color = Divider)
                    InfoRow("Имя хоста", if(appSettings.maskNetworkIdentifiers) "Скрыто" else device.hostname.ifBlank { "—" })
                    InfoRow("Владелец MAC-префикса", device.vendor.takeUnless { it == "Random MAC" }.orEmpty().ifBlank { "Неизвестно" })
                    if (!appSettings.maskNetworkIdentifiers) {
                        if (device.advertisedName.isNotBlank()) InfoRow("Объявленное имя", device.advertisedName)
                        if (device.advertisedManufacturer.isNotBlank()) InfoRow("Производитель (UPnP)", device.advertisedManufacturer)
                        if (device.advertisedModel.isNotBlank()) InfoRow("Модель (UPnP)", device.advertisedModel)
                    }
                    if (device.virtualHardwareHint.isNotBlank()) InfoRow("Признак виртуального адаптера", device.virtualHardwareHint)
                    InfoRow("Тип", typeLabel(device.deviceType))
                    InfoRow(
                        "Уверенность определения",
                        if (device.typeConfidence > 0) "${device.typeConfidence}/100 · эвристика" else "Недостаточно данных"
                    )
                    if (device.typeEvidence.isNotEmpty()) {
                        InfoRow("Основание", device.typeEvidence.joinToString(" · ") { typeEvidenceLabel(it) })
                    }
                    InfoRow("ОС (предположение)", device.osGuess.takeUnless { it == "Unknown" }.orEmpty().ifBlank { "Неизвестно" })
                    if (device.platformEvidence.isNotEmpty()) InfoRow("Основание ОС", device.platformEvidence.joinToString(" · ") { typeEvidenceLabel(it) })
                    InfoRow("Статус", if (device.isOnline) "Подтверждено" else "Не подтверждено")
                    if (device.isRandomMac) InfoRow("MAC", "Локально назначенный (возможна рандомизация)")
                    if (!appSettings.maskNetworkIdentifiers && device.httpFingerprint.isNotBlank()) InfoRow("HTTP", device.httpFingerprint)
                    if (device.protocolEvidence.isNotEmpty()) {
                        HorizontalDivider(color = Divider)
                        Text("Протокольные признаки", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        device.protocolEvidence.forEach { evidence ->
                            ProtocolEvidenceInfo(evidence,appSettings.maskNetworkIdentifiers)
                        }
                    }
                    when {
                        device.isGateway -> InfoRow("Роль", "Шлюз / Роутер")
                        device.isLocalDevice -> InfoRow("Роль", "Это устройство")
                    }
                    HorizontalDivider(color = Divider)
                    InfoRow("Впервые замечен", formatTime(device.firstSeen))
                    InfoRow("Последний раз", formatTime(device.lastSeen))
                }
            }


            }
            val operations: @Composable () -> Unit = {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = LanGhostShapes.card) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Быстрые действия", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Открытие внешних приложений. Доступность служб не гарантируется.",style=MaterialTheme.typography.bodySmall,color=TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { QuickActions.openHttpAdmin(context, device) }, modifier = Modifier.weight(1f)) { Text("Админка") }
                        if (22 in device.openPorts || device.openPorts.isEmpty()) {
                            OutlinedButton(onClick = { QuickActions.openSsh(context, device) }, modifier = Modifier.weight(1f)) { Text("SSH") }
                        }
                        if (3389 in device.openPorts || device.openPorts.isEmpty()) {
                            OutlinedButton(onClick = { QuickActions.openRdp(context, device) }, modifier = Modifier.weight(1f)) { Text("RDP") }
                        }
                    }
                }
            }


            }
            if(wide) {
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top) {
                    Column(Modifier.weight(1.2f)) { identity() }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) { operations() }
                }
            } else { identity(); operations() }

            key(device.stableId, device.ip, device.networkBssid) { PingHistorySection(device = device) }
            com.langhost.ui.components.DeviceHistoryPanel(device, repository, appSettings.maskNetworkIdentifiers)

            if (device.mac.isNotBlank() && !device.isLocalDevice) {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = LanGhostShapes.card) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Wake-on-LAN", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Button(
                            onClick = {
                                scope.launch {
                                    wolSending = true
                                    val ok = try {
                                        repository.sendWakePacket(device.mac, expectedScope = device.networkScope, device = device)
                                    } finally { wolSending = false }
                                    Toast.makeText(context, if (ok) "Magic packet отправлен" else "Не удалось отправить", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = !wolSending,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Primary)
                        ) {
                            if (wolSending) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = OnPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Icon(Icons.Default.Power, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (wolSending) "Отправка..." else "Разбудить сейчас")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    WolProfiles(context).add(WolProfile(id = UUID.randomUUID().toString(), name = device.displayName, mac = device.mac, networkScope = device.networkScope))
                                    Toast.makeText(context, "Профиль WoL сохранён", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Сохранить в профили WoL") }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = LanGhostShapes.card) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Сканер портов", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Button(onClick = { viewModel.scanPorts() }, enabled = !state.isScanningPorts, colors = ButtonDefaults.buttonColors(containerColor = Primary)) {
                            if (state.isScanningPorts) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = OnPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("...")
                            } else Text("Сканировать")
                        }
                    }
                    if (state.isScanningPorts) {
                        LoadingState(
                            title = "Проверяем доступные порты",
                            description = "Результат появится после завершения сетевых проб."
                        )
                    }
                    state.portScanError?.let { message ->
                        ErrorState(
                            title = "Проверка портов не завершена",
                            description = message,
                            onRetry = { viewModel.scanPorts() }
                        )
                    }
                    if (state.openPorts.isNotEmpty()) {
                        Text("Открытые порты (${state.openPorts.size}):", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        Text(state.openPorts.joinToString("  ·  "), style = TechnicalTypography, color = Primary, fontWeight = FontWeight.Medium)
                        Text("Наблюдения TCP, не оценка уязвимости",style=MaterialTheme.typography.labelSmall,color=TextSecondary)
                    } else if (state.hasScannedPorts && state.portScanError == null && !state.isScanningPorts) {
                        Text("Открытые TCP-порты не обнаружены в проверенном наборе.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else if (!state.isScanningPorts && state.portScanError == null) {
                        Text("Проверка ещё не выполнялась. Пустой список не означает, что открытых портов нет.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = LanGhostShapes.card) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Персонализация", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    if (!canCustomize) Text("Для постоянных заметок и избранного требуется MAC и идентифицированная точка доступа. Старые записи не удалены.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    OutlinedTextField(
                        enabled = canCustomize && !state.isSaving, value = state.nickname, onValueChange = { viewModel.updateNickname(it) },
                        label = { Text("Имя устройства") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Primary, unfocusedBorderColor = Border, focusedLabelColor = Primary, cursorColor = Primary)
                    )
                    OutlinedTextField(
                        enabled = canCustomize && !state.isSaving, value = state.notes, onValueChange = { viewModel.updateNotes(it) },
                        label = { Text("Заметки") }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Primary, unfocusedBorderColor = Border, focusedLabelColor = Primary, cursorColor = Primary)
                    )
                    Button(onClick = { viewModel.saveCustomization() }, enabled = canCustomize && !state.isSaving, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Primary)) {
                        Text(if (state.isSaving) "Сохранение..." else "Сохранить")
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ProtocolEvidenceInfo(evidence: ProtocolEvidence, mask: Boolean) {
    val source = when (evidence.source) {
        ProtocolEvidenceSource.DNS_SD -> "DNS-SD / mDNS"
        ProtocolEvidenceSource.SSDP -> "SSDP / UPnP"
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(source, style = MaterialTheme.typography.labelMedium, color = Primary)
        val primary = evidence.friendlyName.ifBlank { evidence.serviceName }
            .ifBlank { evidence.deviceType }
        if (!mask && primary.isNotBlank()) {
            Text(primary, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, fontWeight = FontWeight.Medium)
        }
        val details = listOf(
            evidence.serviceType.takeIf { it.isNotBlank() }?.let { "Сервис: $it" },
            evidence.deviceType.takeIf { it.isNotBlank() && it != primary }?.let { "Тип: $it" },
            evidence.manufacturer.takeIf { it.isNotBlank() }?.let { "Производитель: $it" },
            evidence.model.takeIf { it.isNotBlank() }?.let { "Модель: $it" },
            evidence.server.takeIf { it.isNotBlank() }?.let { "Сервер: $it" }
        ).filterNotNull()
        if (!mask) details.forEach { detail ->
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

private fun typeLabel(type: DeviceType) = when (type) {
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
    DeviceType.UNKNOWN -> "Неизвестно"
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier=Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Text(value, modifier=Modifier.weight(1.2f), textAlign=TextAlign.End, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CopyableInfoRow(label: String, value: String, onCopy: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, fontWeight = FontWeight.Medium)
            if (value != "—") {
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ContentCopy, "Копировать", tint = TextTertiary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

private fun deviceTypeIcon(type: DeviceType) = when (type) {
    DeviceType.PHONE, DeviceType.TABLET -> Icons.Default.PhoneAndroid
    DeviceType.TV -> Icons.Default.Tv
    DeviceType.PC, DeviceType.LAPTOP -> Icons.Default.Computer
    DeviceType.ROUTER -> Icons.Default.Router
    DeviceType.PRINTER -> Icons.Default.Print
    DeviceType.NAS, DeviceType.SERVER -> Icons.Default.Storage
    DeviceType.CAMERA -> Icons.Default.Videocam
    DeviceType.IOT -> Icons.Default.Memory
    DeviceType.UNKNOWN -> Icons.Default.DevicesOther
}


private fun typeEvidenceLabel(signal: String): String = when {
    signal == "gateway" -> "Шлюз сети"
    signal.startsWith("hostname:") -> "Имя устройства"
    signal.startsWith("vendor:") -> "MAC-префикс"
    signal.startsWith("port:") -> "Сетевые сервисы"
    signal.startsWith("http:") -> "HTTP-отпечаток"
    signal.startsWith("dns-sd:") -> "DNS-SD: " + when (signal.substringAfter(':')) {
        "print" -> "печать"; "cast" -> "Cast"; "airplay" -> "AirPlay"; "files" -> "файловый сервис"
        "rtsp" -> "RTSP"; "ssh" -> "SSH"; "home" -> "умный дом"
        "workstation" -> "рабочая станция"; "device-name" -> "объявленное имя"; else -> "сервис"
    }
    signal.startsWith("ssdp:") -> "UPnP: " + when (signal.substringAfter(':')) {
        "gateway" -> "шлюз"; "renderer" -> "медиаплеер"; "media-server" -> "медиасервер"
        "printer" -> "печать"; "camera", "camera-model" -> "камера"; "nas-model" -> "модель NAS"
        "device-name" -> "объявленное имя"; "product-model" -> "модель устройства"; else -> "устройство"
    }
    else -> "Сетевой признак"
}
