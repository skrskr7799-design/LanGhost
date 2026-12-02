package com.langhost.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import com.langhost.data.update.*
import com.langhost.ui.theme.*

@Composable
internal fun UpdateCenterPanel(
    check: UpdateCheckState,
    download: ApkDownloadState,
    preferences: UpdatePreferences,
    installNotice: InstallNotice?,
    settingsError: Boolean,
    onAutomatic: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onPermissionSettings: () -> Unit
) {
    val context = LocalContext.current
    val installed = remember(context, installNotice) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            (info.versionName ?: "—") to PackageInfoCompat.getLongVersionCode(info)
        }.getOrDefault("—" to 0L)
    }
    val available = check.result as? ReleaseCheck.Available
    val notes = remember(available) { plainReleaseNotes(available?.notes.orEmpty()) }
    var notesOpen by remember(available?.metadata) { mutableStateOf(false) }
    val action = updateAction(check, download)
    val status = updateStatus(check, download)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CutCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Surface),
        border = BorderStroke(1.dp, Border)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(46.dp).background(SurfaceHighlight, CutCornerShape(9.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = Primary)
                }
                Column(Modifier.weight(1f)) {
                    Text("LanGhost", style = MaterialTheme.typography.titleLarge, color = TextPrimary,
                        fontWeight = FontWeight.SemiBold)
                    Text("UPDATE CENTER", style = MaterialTheme.typography.labelSmall, color = Primary)
                }
            }
            Text("GitHub Releases · стабильный канал", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val version: @Composable () -> Unit = {
                    VersionTile("УСТАНОВЛЕНО", installed.first,
                        if (installed.second > 0) "Сборка " + installed.second else "Сборка неизвестна", false)
                }
                val remote: @Composable () -> Unit = {
                    VersionTile("ДОСТУПНО", available?.metadata?.versionName ?: "—",
                        available?.metadata?.let { "Сборка " + it.versionCode } ?: "Нет данных", available != null)
                }
                if (maxWidth >= 260.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { version() }
                        Box(Modifier.weight(1f)) { remote() }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { version(); remote() }
                }
            }

            val tint = when {
                check.checking || download is ApkDownloadState.Running ||
                    download == ApkDownloadState.Verifying || installInProgress(download) -> Primary
                download == ApkDownloadState.Verified || check.result == ReleaseCheck.Current -> Success
                download is ApkDownloadState.VerificationFailed || download == ApkDownloadState.IntegrityFailure ||
                    check.result == ReleaseCheck.InvalidRelease -> Danger
                else -> TextSecondary
            }
            Text(status, color = tint, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (check.checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)

            if (available != null) {
                Text("РАЗМЕР APK · " + formatBytes(available.metadata.sizeBytes),
                    style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                if (notes.isNotBlank()) {
                    OutlinedButton(onClick = { notesOpen = true }, modifier = Modifier.fillMaxWidth(),
                        shape = CutCornerShape(8.dp)) { Text("Что нового") }
                } else {
                    Text("Описание релиза отсутствует.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                }
                when (download) {
                    is ApkDownloadState.Running -> {
                        val progress = download.progress
                        val fraction = updateFraction(progress.received, progress.total)
                        Text((fraction * 100).toInt().toString() + "%", color = Primary,
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = Primary)
                        Text(formatBytes(progress.received) + " / " + formatBytes(progress.total) +
                            " · " + formatBytes(progress.bytesPerSecond) + "/с (средняя)",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    ApkDownloadState.Verifying, ApkDownloadState.PreparingInstall ->
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
                    else -> Unit
                }

                val verified = download == ApkDownloadState.Verified || download == ApkDownloadState.PreparingInstall ||
                    download == ApkDownloadState.InstallerOpen
                Column(Modifier.fillMaxWidth().background(SurfaceElevated, CutCornerShape(8.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("КОНТРОЛЬ ЦЕЛОСТНОСТИ", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                    SecurityLine("Метаданные релиза", true)
                    SecurityLine("Размер файла и SHA-256", verified)
                    SecurityLine("Пакет, версия и сертификаты", verified)
                    Text("Окончательная проверка подписи — в установщике Android.",
                        color = TextTertiary, style = MaterialTheme.typography.bodySmall)
                }
            }

            when (action) {
                UpdateAction.DOWNLOAD, UpdateAction.RETRY, UpdateAction.INSTALL -> {
                    Button(onClick = if (action == UpdateAction.INSTALL) onInstall else onDownload,
                        modifier = Modifier.fillMaxWidth(), shape = CutCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary)) {
                        Text(when (action) {
                            UpdateAction.INSTALL -> "Установить обновление"
                            UpdateAction.RETRY -> "Повторить загрузку"
                            else -> "Скачать обновление"
                        })
                    }
                }
                UpdateAction.CANCEL -> OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth(),
                    shape = CutCornerShape(8.dp)) { Text("Отменить") }
                UpdateAction.NONE -> Unit
            }
            if (installNotice == InstallNotice.PERMISSION_REQUIRED && action == UpdateAction.INSTALL) {
                Text("Android требует разрешить установку из LanGhost. После возврата снова нажмите «Установить обновление».",
                    color = Warning, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onPermissionSettings, modifier = Modifier.fillMaxWidth(),
                    shape = CutCornerShape(8.dp)) { Text("Открыть настройки Android") }
            }
            val installationMessage = when (installNotice) {
                InstallNotice.UNSUPPORTED -> "В этой сборке установка APK не предусмотрена."
                InstallNotice.UNAVAILABLE -> "Не удалось открыть системный установщик."
                InstallNotice.COMPLETED -> "Обновление установлено."
                else -> null
            }
            if (installationMessage != null) Text(installationMessage, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            if (settingsError) Text("Не удалось открыть настройки установки.", color = Danger, style = MaterialTheme.typography.bodySmall)
            val notice = when (check.notice) {
                UpdateNotice.TOO_SOON -> "Повторите проверку через минуту после последней попытки."
                UpdateNotice.STORAGE_UNAVAILABLE -> "Настройки проверки недоступны."
                null -> null
            }
            if (notice != null) Text(notice, color = Warning, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Border)
            OutlinedButton(onClick = onCheck, enabled = updateCheckEnabled(check, download, preferences.available),
                modifier = Modifier.fillMaxWidth(), shape = CutCornerShape(8.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Проверить обновления")
            }
            if (preferences.lastAttemptMs > 0L) {
                Text("Последняя попытка: " + java.text.DateFormat.getDateTimeInstance()
                    .format(java.util.Date(preferences.lastAttemptMs)), color = TextTertiary, style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Автоматическая проверка", color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    Text("При открытии · раз в сутки", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = preferences.automatic, enabled = preferences.available, onCheckedChange = onAutomatic,
                    colors = SwitchDefaults.colors(checkedTrackColor = Primary, checkedThumbColor = OnPrimary))
            }
            Text("Загрузка и установка — только по вашему действию.", color = TextTertiary,
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (notesOpen && notes.isNotBlank()) {
        AlertDialog(onDismissRequest = { notesOpen = false },
            title = { Text("Что нового · " + available?.metadata?.versionName.orEmpty()) },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text(notes, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton(onClick = { notesOpen = false }) { Text("Закрыть") } })
    }
}

@Composable
private fun VersionTile(label: String, version: String, build: String, highlighted: Boolean) {
    Column(Modifier.fillMaxWidth().background(if (highlighted) SurfaceHighlight else SurfaceElevated,
        CutCornerShape(8.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(version, style = MaterialTheme.typography.titleLarge,
            color = if (highlighted) Primary else TextPrimary, fontWeight = FontWeight.Bold)
        Text(build, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
    }
}

@Composable
private fun SecurityLine(label: String, passed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (passed) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(16.dp))
        else Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { Text("—", color = TextTertiary) }
        Text(label + if (passed) " · проверено" else " · не подтверждено",
            color = if (passed) TextPrimary else TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatBytes(bytes: Long): String = if (bytes >= 1024L * 1024L)
    String.format(java.util.Locale.getDefault(), "%.1f МиБ", bytes / (1024.0 * 1024.0))
    else if (bytes >= 1024L) String.format(java.util.Locale.getDefault(), "%.1f КиБ", bytes / 1024.0)
    else bytes.coerceAtLeast(0).toString() + " Б"

private fun updateStatus(check: UpdateCheckState, download: ApkDownloadState): String {
    if (check.checking) return "Проверяем обновления…"
    if (check.result !is ReleaseCheck.Available) return when (check.result) {
        ReleaseCheck.Current -> "Более новая версия не найдена"
        ReleaseCheck.InvalidRelease -> "Некорректный релиз. Обновление заблокировано."
        ReleaseCheck.RateLimited -> "Лимит GitHub. Повторите позже."
        ReleaseCheck.Unavailable -> "Не удалось связаться с GitHub."
        else -> "В этом сеансе проверка ещё не завершена."
    }
    return when (download) {
        ApkDownloadState.Idle -> "Доступно обновление"
        is ApkDownloadState.Running -> "Загрузка APK"
        ApkDownloadState.Verifying -> "Проверяем сохранённый APK…"
        ApkDownloadState.Verified -> "Готово к системной установке"
        ApkDownloadState.PreparingInstall -> "Повторная проверка перед установкой…"
        ApkDownloadState.InstallerOpen -> "Подтвердите обновление в Android"
        ApkDownloadState.Cancelled -> "Загрузка отменена"
        ApkDownloadState.Failed -> "Загрузка не завершена"
        ApkDownloadState.IntegrityFailure -> "Размер или SHA-256 не совпадают. Файл отклонён."
        ApkDownloadState.InstallNotCompleted -> "Установка не подтверждена. Скачайте APK повторно."
        is ApkDownloadState.VerificationFailed -> when (download.reason) {
            ApkRejection.UNREADABLE -> "Не удалось прочитать APK."
            ApkRejection.PACKAGE -> "Неверный пакет приложения."
            ApkRejection.VERSION -> "Версия APK не соответствует обновлению."
            ApkRejection.SIGNER -> "Сертификаты не совпадают или недоступны."
        } + " Файл отклонён."
    }
}
