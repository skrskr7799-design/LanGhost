package com.langhost.ui.screens.internet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.langhost.data.AppSettings
import com.langhost.data.AppSettingsData
import com.langhost.data.PrivacyFormatter
import com.langhost.data.PublicIpLookup
import com.langhost.data.NetworkRepository
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Job
import com.langhost.data.PublicNetworkInfo
import com.langhost.ui.components.ContentPanel
import com.langhost.ui.components.DataNoticeTone
import com.langhost.ui.components.DataQualityNotice
import com.langhost.ui.components.ErrorState
import com.langhost.ui.components.PageHeading
import com.langhost.ui.components.StatusBadge
import com.langhost.ui.components.StatusTone
import com.langhost.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PublicIpScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appSettings by remember(context) { AppSettings(context.applicationContext).settingsFlow }.collectAsStateWithLifecycle(initialValue = AppSettingsData(maskNetworkIdentifiers = true))
    var info by remember { mutableStateOf(PublicNetworkInfo()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val repository = remember(context) { NetworkRepository.getInstance(context) }
    val route by repository.diagnosticRouteRevision.collectAsStateWithLifecycle()
    var requestRoute by remember { mutableStateOf<Long?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var generation by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(route) {
        if (requestRoute != null && requestRoute != route) {
            generation++
            job?.cancel()
            job = null
            info = PublicNetworkInfo()
            loading = false
            error = "Подключение изменилось. Выполните новый запрос."
        }
    }
    val routeChanged = requestRoute != null && requestRoute != route
    val displayedInfo = if (routeChanged) PublicNetworkInfo() else info
    val displayedError = if (routeChanged) "Подключение изменилось. Выполните новый запрос." else error

    fun refresh() {
        if (loading) return
        val capturedRoute = repository.diagnosticRouteRevision.value
        requestRoute = capturedRoute
        val attempt = ++generation
        loading = true
        requested = true
        error = null
        info = PublicNetworkInfo()
        job = scope.launch {
            try {
                val result = PublicIpLookup.fetch()
                if (generation != attempt || repository.diagnosticRouteRevision.value != capturedRoute) return@launch
                if (result.ip.isBlank()) error = "Сервис не вернул публичный IP. Проверьте подключение и повторите запрос."
                info = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == attempt && repository.diagnosticRouteRevision.value == capturedRoute) {
                    error = "Не удалось получить данные внешней сети. Попробуйте ещё раз."
                }
            } finally {
                if (generation == attempt) loading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Внешняя сеть", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = TextPrimary)
                    }
                },
                actions = {
                    if (requested) {
                        TextButton(onClick = { refresh() }, enabled = !loading) {
                            Text("Обновить", color = TextPrimary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background, titleContentColor = TextPrimary)
            )
        },
        containerColor = Background
    ) { padding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 680.dp
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 28.dp else 18.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                PageHeading(
                    title = "Публичный адрес",
                    subtitle = "Информация о том, как ваша сеть видна из интернета",
                    eyebrow = "EXTERNAL NETWORK"
                )
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.fillMaxWidth()) {
                        RequestPanel(loading, requested, ::refresh, Modifier.weight(0.9f))
                        NetworkResultPanel(displayedInfo, requested, loading && !routeChanged, displayedError, appSettings.maskNetworkIdentifiers, Modifier.weight(1.1f))
                    }
                } else {
                    RequestPanel(loading, requested, ::refresh)
                    NetworkResultPanel(displayedInfo, requested, loading && !routeChanged, displayedError, appSettings.maskNetworkIdentifiers)
                }
                Text(
                    "Геолокация определяется по данным IP и может быть неточной. Это не GPS-позиция устройства.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun RequestPanel(
    loading: Boolean,
    requested: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    ContentPanel(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
            StatusBadge("ВНЕШНИЙ ЗАПРОС", StatusTone.Info)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Public, contentDescription = null, tint = AccentCyan)
                Text("Определение внешней сети", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Запрос не выполняется автоматически. После подтверждения LanGhost обратится к внешнему HTTPS-сервису за публичным IP и, если доступно, сведениями о провайдере и примерном регионе.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Button(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                shape = LanGhostShapes.control,
                colors = ButtonDefaults.buttonColors(containerColor = Primary)
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.padding(end = 10.dp).height(18.dp), color = OnPrimary, strokeWidth = 2.dp)
                }
                Text(if (loading) "Определяем…" else if (requested) "Повторить запрос" else "Определить внешний IP")
            }
            Text(
                "Основной источник: ipapi.co. Резервный api.ipify.org используется только для получения IP-адреса. Данные локальной сети не отправляются.",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
    }
}

@Composable
private fun NetworkResultPanel(
    info: PublicNetworkInfo,
    requested: Boolean,
    loading: Boolean,
    error: String?,
    maskIdentifiers: Boolean,
    modifier: Modifier = Modifier
) {
    ContentPanel(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Сведения о подключении", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
            when {
                loading && info.ip.isBlank() -> {
                    StatusBadge("ОЖИДАНИЕ ОТВЕТА", StatusTone.Info)
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Primary)
                    }
                    Text("Получаем ответ внешнего сервиса…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                !requested -> {
                    StatusBadge("НЕТ ЗАПРОСОВ", StatusTone.Neutral)
                    Text("После запроса здесь появится публичный IP и доступные сведения о внешней сети.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                info.ip.isNotBlank() -> {
                    StatusBadge(if (loading) "ОБНОВЛЕНИЕ" else "ДАННЫЕ ПОЛУЧЕНЫ", if (loading) StatusTone.Info else StatusTone.Success)
                    Text("Публичный IP", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Text(
                        PrivacyFormatter.ip(info.ip, maskIdentifiers),
                        style = TechnicalTypography.copy(fontSize = MaterialTheme.typography.headlineMedium.fontSize, lineHeight = MaterialTheme.typography.headlineMedium.lineHeight, fontWeight = FontWeight.Bold),
                        color = Primary
                    )
                    HorizontalDivider(color = Divider)
                    NetworkInfoRow("Провайдер", if(maskIdentifiers) "Скрыто" else info.isp.ifBlank { info.org.ifBlank { "—" } })
                    NetworkInfoRow("Страна", if(maskIdentifiers) "Скрыто" else info.country.ifBlank { "—" })
                    NetworkInfoRow("Регион", if(maskIdentifiers) "Скрыто" else info.region.ifBlank { "—" })
                    NetworkInfoRow("Город", if(maskIdentifiers) "Скрыто" else info.city.ifBlank { "—" })
                    if (error != null) {
                        ErrorState(
                            title = "Обновление не завершено",
                            description = error
                        )
                    } else if (info.isp.isBlank() && info.org.isBlank() && info.country.isBlank() && info.region.isBlank() && info.city.isBlank()) {
                        DataQualityNotice(
                            title = "Получены только основные данные",
                            description = "Публичный IP определён, но внешняя служба не предоставила сведения о провайдере и регионе.",
                            tone = DataNoticeTone.Info
                        )
                    }
                }
                else -> {
                    StatusBadge("ОШИБКА ЗАПРОСА", StatusTone.Warning)
                    ErrorState(
                        title = "Не удалось получить сведения",
                        description = error ?: "Внешняя служба не вернула данные."
                    )
                }
            }
        }
    }
}

@Composable
private fun NetworkInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Text(
            value,
            modifier = Modifier.weight(1f).padding(start = 18.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}
