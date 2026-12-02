package com.langhost.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.langhost.LanGhostApp
import com.langhost.data.update.ReleaseCheck
import com.langhost.data.update.ApkDownloadState
import com.langhost.data.update.ApkRejection
import com.langhost.data.update.InstallNotice
import com.langhost.data.update.installInProgress
import com.langhost.data.update.UpdateNotice
import com.langhost.data.update.UpdatePreferences
import com.langhost.data.AppLockSettings
import com.langhost.data.AppSettings
import com.langhost.data.AppSettingsData
import com.langhost.data.NetworkRepository
import com.langhost.data.ReportShare
import com.langhost.data.SecurityAudit
import com.langhost.data.WatchWorker
import com.langhost.ui.components.PageHeading
import com.langhost.ui.theme.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val appSettings: AppSettings,
    private val lockSettings: AppLockSettings
) : ViewModel() {
    val settings: StateFlow<AppSettingsData> = appSettings.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettingsData())

    val biometricEnabled = lockSettings.biometricEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setWatchMode(enabled: Boolean) = viewModelScope.launch { appSettings.setWatchMode(enabled) }
    fun setNotifyNew(enabled: Boolean) = viewModelScope.launch { appSettings.setNotifyNewDevices(enabled) }
    fun setAutoScan(enabled: Boolean) = viewModelScope.launch { appSettings.setAutoScanOnOpen(enabled) }
    fun setMaskNetworkIdentifiers(enabled: Boolean) = viewModelScope.launch { appSettings.setMaskNetworkIdentifiers(enabled) }
    fun setBiometric(v: Boolean) = viewModelScope.launch { lockSettings.setBiometricEnabled(v) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val viewModel: SettingsViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = context.applicationContext
                return SettingsViewModel(AppSettings(app), AppLockSettings(app)) as T
            }
        }
    )
    val settings by viewModel.settings.collectAsState()
    val biometric by viewModel.biometricEnabled.collectAsState()
    val updateCoordinator = remember(context) { (context.applicationContext as LanGhostApp).updateCoordinator }
    val updateState by updateCoordinator.state.collectAsState()
    val downloadState by updateCoordinator.downloadState.collectAsState()
    val installNotice by updateCoordinator.installNotice.collectAsState()
    val updatePreferences by updateCoordinator.preferences.collectAsState(initial = UpdatePreferences(automatic = false, available = false))
    val scope = rememberCoroutineScope()
    var biometricError by remember { mutableStateOf<String?>(null) }

    var installSettingsError by remember { mutableStateOf(false) }
    val installerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updateCoordinator.installerReturned()
    }
    val installPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updateCoordinator.permissionSettingsReturned()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.setNotifyNew(true)
    }

    val monitoringBlock: @Composable () -> Unit = {
        SettingsSection("Мониторинг") {
            SettingsSwitch(
                "Режим наблюдения",
                "Периодическая проверка: Android может отложить запуск",
                settings.watchModeEnabled
            ) { enabled ->
                viewModel.setWatchMode(enabled)
                if (enabled) WatchWorker.start(context) else WatchWorker.stop(context)
            }
            SettingsSwitch(
                "Уведомления о новых устройствах",
                "Требуется разрешение на Android 13+",
                settings.notifyNewDevices
            ) { enabled ->
                if (!enabled) {
                    viewModel.setNotifyNew(false)
                } else if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.setNotifyNew(true)
                }
            }
        }
    }

    val scanBlock: @Composable () -> Unit = {
        SettingsSection("Сканирование") {
            SettingsSwitch(
                "Автосканирование при запуске",
                "Начинать поиск устройств при открытии приложения",
                settings.autoScanOnOpen,
                viewModel::setAutoScan
            )
        }
    }

    val privacyBlock: @Composable () -> Unit = {
        SettingsSection("Приватность и доступ") {
            SettingsSwitch(
                "Скрывать сетевые идентификаторы",
                "Маскировать IP, MAC и BSSID в интерфейсе и отчётах",
                settings.maskNetworkIdentifiers,
                viewModel::setMaskNetworkIdentifiers
            )
            SettingsSwitch("Блокировка приложения", "Биометрия или PIN при входе", biometric) { enabled ->
                if (!enabled) {
                    biometricError = null
                    viewModel.setBiometric(false)
                } else {
                    val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    if (BiometricManager.from(context).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
                        biometricError = null
                        viewModel.setBiometric(true)
                    } else {
                        biometricError = "Сначала настройте биометрию или PIN/пароль блокировки устройства."
                    }
                }
            }
            biometricError?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
        }
    }

    val reportBlock: @Composable () -> Unit = {
        SettingsSection("Отчёт") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Surface),
                shape = CutCornerShape(10.dp),
                border = BorderStroke(1.dp, Border.copy(alpha = 0.72f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Сводка локальной сети", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        "Подготовить карточку с текущими наблюдениями об устройствах. Приватность учитывает настройку маскирования.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                val repo = NetworkRepository.getInstance(context)
                                val devices = repo.devices.value
                                val net = repo.networkInfo.value
                                val score: Int? = null
                                val text = ReportShare.buildTextReport(net, devices, score, settings.maskNetworkIdentifiers)
                                val img = ReportShare.shareImageCard(context, net, devices, score, settings.maskNetworkIdentifiers)
                                if (img != null) {
                                    context.startActivity(Intent.createChooser(img, "Поделиться отчётом"))
                                } else {
                                    context.startActivity(Intent.createChooser(ReportShare.shareText(context, text), "Поделиться"))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape=CutCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Primary)
                    ) { Text("Поделиться карточкой отчёта") }
                }
            }
        }
    }

    val updatesBlock: @Composable () -> Unit = {
        SettingsSection("Обновления") {
            Card(modifier = Modifier.fillMaxWidth(), shape = CutCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = Surface),
                border = BorderStroke(1.dp, Border.copy(alpha = 0.72f))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("LanGhost Update Center", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Официальный GitHub Releases · без автоматической загрузки APK",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Автоматическая проверка", color = TextPrimary)
                            Text("При открытии, не чаще раза в сутки", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(checked = updatePreferences.automatic,
                            enabled = updatePreferences.available,
                            onCheckedChange = updateCoordinator::setAutomatic)
                    }
                    val result = updateState.result
                    val status = when {
                        updateState.checking -> "Проверяем обновления…"
                        result is ReleaseCheck.Available -> "Доступна версия " + result.metadata.versionName + " · метаданные проверены"
                        result == ReleaseCheck.Current -> "Установлена актуальная версия"
                        result == ReleaseCheck.InvalidRelease -> "Некорректный релиз. Обновление заблокировано."
                        result == ReleaseCheck.RateLimited -> "Лимит запросов GitHub. Повторите позже."
                        result == ReleaseCheck.Unavailable -> "Не удалось связаться с GitHub."
                        else -> "В этом сеансе результат проверки ещё не получен."
                    }
                    Text(status, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    if (updatePreferences.lastAttemptMs > 0) {
                        val date = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(updatePreferences.lastAttemptMs))
                        Text("Последняя попытка: " + date, color = TextTertiary, style = MaterialTheme.typography.bodySmall)
                    }
                    val notice = when (updateState.notice) {
                        UpdateNotice.TOO_SOON -> "Повторная проверка доступна через минуту после последней попытки."
                        UpdateNotice.STORAGE_UNAVAILABLE -> "Не удалось получить или сохранить настройки проверки."
                        null -> null
                    }
                    if (notice != null) Text(notice, color = Danger, style = MaterialTheme.typography.bodySmall)
                    if (result is ReleaseCheck.Available) {
                        when (val download = downloadState) {
                            is ApkDownloadState.Running -> {
                                val progress = download.progress
                                val fraction = (progress.received.toDouble() / progress.total).toFloat().coerceIn(0f, 1f)
                                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = Primary)
                                Text("${(fraction * 100).toInt()}% · ${progress.received / 1024} / ${progress.total / 1024} КиБ · ${progress.bytesPerSecond / 1024} КиБ/с",
                                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                OutlinedButton(onClick = updateCoordinator::cancelDownload, modifier = Modifier.fillMaxWidth()) {
                                    Text("Отменить загрузку")
                                }
                            }
                            ApkDownloadState.Verifying -> {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
                                Text("Проверяем сохранённый APK, пакет, версию и сертификаты…",
                                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                OutlinedButton(onClick = updateCoordinator::cancelDownload, modifier = Modifier.fillMaxWidth()) {
                                    Text("Отменить")
                                }
                            }
                            ApkDownloadState.Verified -> {
                                Text("APK прошёл предварительную проверку. Android проверит подпись при установке.",
                                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                Button(onClick = {
                                    scope.launch { updateCoordinator.install { intent -> installerLauncher.launch(intent) } }
                                }, modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Primary)) {
                                    Text("Установить обновление")
                                }
                                if (installNotice == InstallNotice.PERMISSION_REQUIRED) {
                                    Text("Разрешите LanGhost установку приложений из этого источника в настройках Android. После возврата снова нажмите «Установить обновление».",
                                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    OutlinedButton(onClick = {
                                        try {
                                            installSettingsError = false
                                            installPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                Uri.parse("package:" + context.packageName)))
                                        } catch (_: Exception) { installSettingsError = true }
                                    }, modifier = Modifier.fillMaxWidth()) { Text("Открыть настройки Android") }
                                }
                            }
                            ApkDownloadState.PreparingInstall -> {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
                                Text("Повторная проверка APK перед установкой…", color = TextSecondary)
                            }
                            ApkDownloadState.InstallerOpen -> Text("Подтвердите обновление в системном установщике Android.",
                                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            else -> {
                                val error = when (download) {
                                    ApkDownloadState.Cancelled -> "Загрузка отменена"
                                    ApkDownloadState.InstallNotCompleted -> "Установка не подтверждена. Скачайте APK повторно."
                                    ApkDownloadState.Failed -> "Загрузка не завершена. Повторите попытку."
                                    ApkDownloadState.IntegrityFailure -> "Размер или контрольная сумма не совпадают. Файл отклонён."
                                    is ApkDownloadState.VerificationFailed -> when (download.reason) {
                                        ApkRejection.UNREADABLE -> "Не удалось прочитать APK. Файл отклонён."
                                        ApkRejection.PACKAGE -> "Неверный пакет приложения. Файл отклонён."
                                        ApkRejection.VERSION -> "Версия APK не соответствует обновлению. Файл отклонён."
                                        ApkRejection.SIGNER -> "Сертификаты не совпадают или недоступны. Файл отклонён."
                                    }
                                    else -> null
                                }
                                if (error != null) Text(error, color = Danger, style = MaterialTheme.typography.bodySmall)
                                Button(onClick = updateCoordinator::startDownload, enabled = !updateState.checking,
                                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Primary)) {
                                    Text(if (error == null) "Скачать APK" else "Повторить загрузку")
                                }
                            }
                        }
                    }
                    val installationMessage = when (installNotice) {
                        InstallNotice.UNSUPPORTED -> "В этой сборке установка APK не предусмотрена."
                        InstallNotice.UNAVAILABLE -> "Не удалось открыть системный установщик. Проверьте настройки Android."
                        InstallNotice.COMPLETED -> "Обновление установлено."
                        else -> null
                    }
                    if (installationMessage != null) Text(installationMessage, color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                    if (installSettingsError) Text("Не удалось открыть настройки установки.", color = Danger,
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = updateCoordinator::checkManually,
                        enabled = !updateState.checking && downloadState !is ApkDownloadState.Running && downloadState != ApkDownloadState.Verifying && !installInProgress(downloadState) && updatePreferences.available,
                        modifier = Modifier.fillMaxWidth(), shape = CutCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Primary)) {
                        Text("Проверить обновления")
                    }
                }
            }
        }
    }

    val aboutBlock: @Composable () -> Unit = {
        SettingsSection("О приложении") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Surface),
                shape = CutCornerShape(10.dp),
                border = BorderStroke(1.dp, Border.copy(alpha = 0.72f))
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("LanGhost", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("Версия ${context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "—"}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    Text("Локальная сетевая диагностика и наблюдение.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background, titleContentColor = TextPrimary)
            )
        },
        containerColor = Background
    ) { padding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 680.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        PageHeading(
                            title = "Контроль приложения",
                            subtitle = "Поведение мониторинга, частота обнаружения и уведомления",
                            eyebrow = "PREFERENCES"
                        )
                        monitoringBlock()
                        scanBlock()
                    }
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        privacyBlock()
                        reportBlock()
                        updatesBlock()
                        aboutBlock()
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    PageHeading(
                        title = "Контроль приложения",
                        subtitle = "Мониторинг, приватность и поведение LanGhost",
                        eyebrow = "PREFERENCES"
                    )
                    monitoringBlock()
                    scanBlock()
                    privacyBlock()
                    reportBlock()
                    updatesBlock()
                    aboutBlock()
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = Primary)
        content()
    }
}

@Composable
private fun SettingsSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Surface),
        shape = CutCornerShape(10.dp),
        border = BorderStroke(1.dp, Border.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = OnPrimary,
                    checkedTrackColor = Primary,
                    uncheckedThumbColor = TextTertiary,
                    uncheckedTrackColor = SurfaceVariant
                )
            )
        }
    }
}
