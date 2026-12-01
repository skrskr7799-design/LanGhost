package com.langhost.ui.screens.channels

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.langhost.ui.components.rememberVisibleClock

import android.Manifest
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import com.langhost.data.model.WifiNetwork
import com.langhost.data.spectrumSegments
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.langhost.data.ChannelAnalyzer
import com.langhost.data.ChannelLoad
import com.langhost.data.NetworkRepository
import com.langhost.data.model.NetworkInfo
import com.langhost.ui.components.ErrorState
import com.langhost.ui.components.LoadingState
import com.langhost.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SpectrumBand(val title: String) {
    GHZ_24("2.4 ГГц"), GHZ_5("5 ГГц"), GHZ_6("6 ГГц")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun ChannelAnalyzerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { NetworkRepository.getInstance(context) }
    val network by repo.networkInfo.collectAsStateWithLifecycle()
    val networks by repo.nearbyNetworks.collectAsStateWithLifecycle()
    val completed by repo.nearbyScanCompleted.collectAsStateWithLifecycle()
    val scanTime by repo.nearbyScanTime.collectAsStateWithLifecycle()
    var scanning by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var selectedBand by rememberSaveable { mutableStateOf(SpectrumBand.GHZ_24) }

    val permissions = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    }
    val permissionState = rememberMultiplePermissionsState(permissions)
    val elapsed by rememberVisibleClock(monotonic = true)
    val wallNow by rememberVisibleClock()
    val fresh = completed && scanTime > 0L && wallNow - scanTime in 0L..300000L
    val reliable = fresh && !scanning && scanError == null && permissionState.allPermissionsGranted
    val freshNetworks = remember(networks,elapsed) { networks.filter { com.langhost.data.wifiObservationAge(it.observedElapsedMs,elapsed)?.let { age -> age <= 300000 } == true } }
    val advice = remember(freshNetworks, network.channel) { ChannelAnalyzer.analyze(freshNetworks, network.channel) }
    val samples by repo.wifiSignalSamples.collectAsStateWithLifecycle()
    val trustedScope = com.langhost.data.trustedHistoryScope(network)
    val recommendations = com.langhost.data.wifiRecommendations(freshNetworks,network.bssid, samples.filter { it.scope == trustedScope && it.bssid.equals(network.bssid,true) && elapsed-it.elapsedMs in 0..1800000 },reliable)

    fun scan() {
        if (scanning) return
        scanError = null
        if (!permissionState.allPermissionsGranted) {
            permissionState.launchMultiplePermissionRequest()
            return
        }
        scanning = true
        scope.launch {
            try {
                repo.scanNearbyNetworks()
                if (!repo.nearbyScanCompleted.value || repo.nearbyScanTime.value == 0L) scanError = "Android не обновил данные. Текущая оценка может быть устаревшей."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                scanError = "Нет разрешения на сканирование Wi-Fi."
            } catch (_: Exception) {
                scanError = "Не удалось обновить радиоэфир. Попробуйте ещё раз."
            } finally {
                scanning = false
            }
        }
    }

    val loads = when (selectedBand) {
        SpectrumBand.GHZ_24 -> advice.band24
        SpectrumBand.GHZ_5 -> advice.band5
        SpectrumBand.GHZ_6 -> advice.band6
    }
    val bandNetworks = freshNetworks.filter { it.frequencyMhz in when(selectedBand) { SpectrumBand.GHZ_24 -> 2400..2500; SpectrumBand.GHZ_5 -> 4900..5899; SpectrumBand.GHZ_6 -> 5900..7200 } }
    val current = bandNetworks.singleOrNull { it.bssid.equals(network.bssid,true) }?.channel ?: -1
    val usable = reliable && bandNetworks.isNotEmpty()
    val candidate = when (selectedBand) {
        SpectrumBand.GHZ_24 -> advice.best24
        SpectrumBand.GHZ_5 -> advice.best5
        SpectrumBand.GHZ_6 -> advice.best6
    }
    val best = candidate.takeIf { usable }
    val visibleLoads = loads.filter { it.networkCount > 0 || it.channel == best }.sortedBy { it.channel }
    val lastScan = if (scanTime > 0L) SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(scanTime)) else "нет данных"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Анализ каналов", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = TextPrimary) } },
                actions = {
                    IconButton(onClick = { scan() }, enabled = !scanning) {
                        if (scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Primary)
                        else Icon(Icons.Default.Radar, "Сканировать", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background, titleContentColor = TextPrimary)
            )
        },
        containerColor = Background
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 680.dp
            if (wide) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Column(Modifier.weight(1.15f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        SpectrumIntro(network, networks.size, fresh, completed, scanning, lastScan, scanError, ::scan, !permissionState.allPermissionsGranted, { permissionState.launchMultiplePermissionRequest() })
                        BandSelector(selectedBand, { selectedBand = it })
                        SpectrumPanel(loads, best, current, selectedBand, bandNetworks, network.bssid)
                        RecommendationPanel("Кандидат имеет минимальную оценку перекрытия в выбранном диапазоне.", best, selectedBand, bandNetworks.size, usable)
                        SmartWifiPanel(recommendations)
                    }
                    Column(Modifier.weight(0.85f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        ChannelInventory(visibleLoads, best, current, selectedBand, Modifier.fillMaxSize())
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SpectrumIntro(network, networks.size, fresh, completed, scanning, lastScan, scanError, ::scan, !permissionState.allPermissionsGranted, { permissionState.launchMultiplePermissionRequest() })
                    BandSelector(selectedBand, { selectedBand = it })
                    SpectrumPanel(loads, best, current, selectedBand, bandNetworks, network.bssid)
                    RecommendationPanel("Кандидат имеет минимальную оценку перекрытия в выбранном диапазоне.", best, selectedBand, bandNetworks.size, usable)
                        SmartWifiPanel(recommendations)
                    ChannelInventory(visibleLoads, best, current, selectedBand)
                }
            }
        }
    }
}

@Composable
private fun SpectrumIntro(
    network: NetworkInfo, total: Int, fresh: Boolean, completed: Boolean, scanning: Boolean,
    lastScan: String, error: String?, onScan: () -> Unit, needsPermission: Boolean, onPermission: () -> Unit
) {
    Surface(color = Surface, shape = CutCornerShape(16.dp), border = BorderStroke(1.dp, Border.copy(alpha = 0.8f))) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(SurfaceElevated,Surface,Background))).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("RADIO INTELLIGENCE / CHANNEL MAP", style = MaterialTheme.typography.labelSmall, color = Primary, fontWeight = FontWeight.SemiBold)
                    Text("Оценка перекрытия каналов", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                }
                Icon(Icons.Default.Wifi, null, tint = Primary, modifier = Modifier.size(30.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Column {
                    Text(total.toString(), style = MaterialTheme.typography.headlineMedium, color = TextPrimary, fontWeight = FontWeight.Bold)
                    Text("точек доступа", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
                Column {
                    Text(if (network.channel > 0) network.channel.toString() else "—", style = MaterialTheme.typography.headlineMedium, color = Primary, fontWeight = FontWeight.Bold)
                    Text("текущий канал", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
                Column {
                    Text(if (fresh) "LIVE" else if (completed) "STALE" else "—", style = MaterialTheme.typography.titleLarge, color = if (fresh) Success else Warning, fontWeight = FontWeight.Bold)
                    Text(lastScan, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
            }
            Text(
                when { scanning -> "Сканирование выполняется…"; fresh -> "Данные актуальны. Оценка основана на обнаруженных точках доступа."; completed -> "Показаны последние доступные результаты. Обнови сканирование перед изменением настроек роутера."; else -> "До первого сканирования пустые каналы не считаются свободными." },
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            if (scanning) {
                LoadingState(
                    title = "Обновляем радиоэфир",
                    description = "Собираем доступные точки доступа и пересчитываем оценочное перекрытие каналов."
                )
            }
            if (needsPermission) {
                Button(onClick = onPermission, modifier = Modifier.fillMaxWidth()) { Text("Предоставить разрешения") }
            } else if (!completed || !fresh) {
                OutlinedButton(onClick = onScan, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Radar, null); Spacer(Modifier.width(8.dp)); Text(if (completed) "Обновить анализ" else "Сканировать радиоэфир")
                }
            }
            if (error != null) {
                ErrorState(
                    title = "Не удалось обновить радиоэфир",
                    description = error,
                    onRetry = onScan
                )
            }
        }
    }
}

@Composable
private fun BandSelector(selected: SpectrumBand, onSelect: (SpectrumBand) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SpectrumBand.entries.forEach { band ->
            FilterChip(
                shape = CutCornerShape(8.dp), selected = selected == band, onClick = { onSelect(band) }, label = { Text(band.title) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Primary.copy(alpha = 0.18f), selectedLabelColor = Primary, labelColor = TextSecondary)
            )
        }
    }
}

@Composable
private fun SpectrumPanel(loads: List<ChannelLoad>, best: Int?, current: Int, band: SpectrumBand, networks:List<WifiNetwork>, bssid:String) {
    Surface(color = Surface, shape = CutCornerShape(16.dp), border = BorderStroke(1.dp, Border.copy(alpha = 0.8f))) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("SPECTRUM VIEW", style = MaterialTheme.typography.labelSmall, color = Primary, fontWeight = FontWeight.SemiBold)
                    Text("Карта каналов · ${band.title}", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                }
                if (best != null) StatusPill("РЕКОМЕНДУЕМЫЙ $best", Success)
            }
            if (networks.isEmpty()) {
                Text("Нет данных для выбранного диапазона.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                FrequencyMap(networks,bssid,band)
                Text("Частотные области · RSSI, dBm",style=MaterialTheme.typography.labelSmall,color=TextSecondary)
                HorizontalDivider(color=Border)
                Text("Оценка перекрытия кандидатов",style=MaterialTheme.typography.titleSmall,color=TextPrimary)
                ChannelSpectrumChart(loads.sortedBy { it.channel }, best, current, Modifier.fillMaxWidth().height(142.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(Success, "Кандидат")
                    LegendDot(Primary, "Текущий")
                    LegendDot(TextSecondary, "Другие")
                }
                Text("Высота столбца показывает относительную оценку пересечения с обнаруженными сетями, а не измерение реальных помех.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
            }
        }
    }
}

@Composable
private fun ChannelSpectrumChart(loads: List<ChannelLoad>, best: Int?, current: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val maxScore = (loads.maxOfOrNull { it.score } ?: 1).coerceAtLeast(1).toFloat()
        val slot = size.width / loads.size.coerceAtLeast(1)
        val barWidth = (slot * 0.58f).coerceAtLeast(2.dp.toPx())
        for (line in 0..3) {
            val y = size.height * line / 3f
            drawLine(GridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        loads.forEachIndexed { index, load ->
            val height = (load.score / maxScore * (size.height - 12.dp.toPx())).coerceAtLeast(4.dp.toPx())
            val x = slot * index + (slot - barWidth) / 2f
            val color = when {
                load.channel == best -> Success
                load.channel == current -> Primary
                load.networkCount > 0 -> TextSecondary
                else -> SurfaceHighlight
            }
            drawRoundRect(
                color = color.copy(alpha = if (load.networkCount == 0) 0.55f else 0.92f),
                topLeft = Offset(x, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f)
            )
        }
    }
}

@Composable
private fun RecommendationPanel(recommendation: String, best: Int?, band: SpectrumBand, total: Int, completed: Boolean) {
    Surface(color = SurfaceHighlight.copy(alpha = 0.38f), shape = LanGhostShapes.card, border = BorderStroke(1.dp, Border.copy(alpha = 0.75f))) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ОЦЕНКА / NEXT ACTION", style = MaterialTheme.typography.labelSmall, color = Primary, fontWeight = FontWeight.SemiBold)
            Text(if (best != null && completed) "Кандидат для настройки" else "Нужно больше данных", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
            if (best != null && completed) {
                Text("Канал $best · ${band.title}", style = MaterialTheme.typography.headlineSmall, color = Success, fontWeight = FontWeight.Bold)
            }
            Text(
                if (!completed || total == 0) "Сначала выполните сканирование. Отсутствие результатов не означает, что эфир свободен."
                else recommendation,
                style = MaterialTheme.typography.bodyMedium, color = TextSecondary
            )
            Text("Это оценка по видимым точкам доступа. Она рассчитана для кандидатов 20 МГц и не проверяет поддержку роутером, региональные ограничения или скрытые источники помех.", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
        }
    }
}

@Composable
private fun ChannelInventory(loads: List<ChannelLoad>, best: Int?, current: Int, band: SpectrumBand, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Каналы диапазона", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text("${band.title} · наблюдаемые и кандидат", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Text("${loads.size}", style = TechnicalTypography, color = TextTertiary)
        }
        if (loads.isEmpty()) {
            Surface(color = Surface, shape = LanGhostShapes.card) {
                Text("Пока нет данных по каналам. Выполните сканирование.", modifier = Modifier.padding(18.dp), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                loads.forEach { load ->
                    ChannelLoadRow(load, load.channel == best, load.channel == current)
                }
            }
        }
    }
}

@Composable
private fun ChannelLoadRow(load: ChannelLoad, best: Boolean, current: Boolean) {
    Surface(
        color = when { best -> Success.copy(alpha = 0.10f); current -> Primary.copy(alpha = 0.10f); else -> Surface },
        shape = LanGhostShapes.card,
        border = BorderStroke(1.dp, when { best -> Success.copy(alpha = 0.45f); current -> Primary.copy(alpha = 0.45f); else -> Border.copy(alpha = 0.7f) })
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Канал ${load.channel}", style = MaterialTheme.typography.titleSmall, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(
                        when { best -> "Минимальное оценочное перекрытие"; current -> "Используется сейчас"; else -> "${load.networkCount} пересекающихся сетей" },
                        style = MaterialTheme.typography.labelSmall, color = TextSecondary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${load.networkCount}", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("сетей", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
            }
            LinearProgressIndicator(
                progress = { (load.score / 600f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                color = when { best -> Success; load.networkCount > 0 -> TextSecondary; else -> SurfaceHighlight },
                trackColor = SurfaceVariant
            )
            if (load.networkCount > 0) Text("Сильнейшая точка: ${load.strongestDbm} dBm · оценка ${load.score}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.13f), shape = RoundedCornerShape(8.dp)) {
        Text(text, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun SmartWifiPanel(recommendations: List<com.langhost.data.WifiRecommendation>) {
    Surface(color = Surface,shape = LanGhostShapes.card,border = BorderStroke(1.dp,Border)) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Рекомендации по Wi-Fi",style = MaterialTheme.typography.titleMedium,color = TextPrimary)
            recommendations.forEach { recommendation ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(recommendation.title,color = if(recommendation.review) Warning else TextPrimary,fontWeight = FontWeight.SemiBold)
                    Text(recommendation.evidence,style = MaterialTheme.typography.bodySmall,color = TextSecondary)
                    Text(recommendation.action,style = MaterialTheme.typography.bodySmall,color = TextPrimary)
                }
            }
            Text("Настройки роутера не изменяются автоматически. Оценка не измеряет эфирное время, шум или скорость.",style = MaterialTheme.typography.bodySmall,color = TextTertiary)
        }
    }
}

@Composable
private fun FrequencyMap(networks:List<WifiNetwork>, bssid:String, band:SpectrumBand) {
    val bounds=when(band) {
        SpectrumBand.GHZ_24 -> 2400 to 2500
        SpectrumBand.GHZ_5 -> 4900 to 5900
        SpectrumBand.GHZ_6 -> 5900 to 7200
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Column(Modifier.height(180.dp),verticalArrangement=Arrangement.SpaceBetween) {
            listOf("-20","-40","-60","-80","-100").forEach { Text(it,style=MaterialTheme.typography.labelSmall,color=TextSecondary) }
        }
        Canvas(Modifier.weight(1f).height(180.dp)) {
            fun x(mhz:Float)=(mhz-bounds.first)/(bounds.second-bounds.first)*size.width
            for(i in 0..4) {
                val y=size.height*i/4
                drawLine(GridLine,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
                val vx=size.width*i/4
                drawLine(GridLine,Offset(vx,0f),Offset(vx,size.height),1.dp.toPx())
            }
            clipRect {
                networks.sortedBy { it.bssid.equals(bssid,true) }.forEach { ap ->
                    val own=bssid.isNotBlank() && ap.bssid.equals(bssid,true)
                    val color=if(own) Primary else AccentCyan
                    val top=(-ap.signalDbm-20).coerceIn(0,80)/80f*size.height
                    spectrumSegments(ap).forEach { (center,width) ->
                        val left=x(center-width/2f)
                        val right=x(center+width/2f)
                        val rect=Size(right-left,(size.height-top).coerceAtLeast(1f))
                        drawRect(color.copy(alpha=if(own) .22f else .08f),Offset(left,top),rect)
                        drawRect(color.copy(alpha=if(own) 1f else .45f),Offset(left,top),rect,style=Stroke(if(own) 2.dp.toPx() else 1.dp.toPx()))
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start=28.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        listOf(bounds.first,(bounds.first+bounds.second)/2,bounds.second).forEach { Text("$it",style=TechnicalTypography,color=TextSecondary) }
    }
    Text("МГц · розовый — текущая точка, голубой — соседние. Прямоугольники показывают оценочную ширину, не измеренный спектр.",style=MaterialTheme.typography.bodySmall,color=TextSecondary)
}
