package com.langhost.ui.screens.dashboard
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.unit.dp
import com.langhost.data.model.Device
import com.langhost.data.model.DeviceType
import com.langhost.data.PrivacyFormatter
import com.langhost.ui.theme.*
import kotlin.math.*

@Composable
internal fun GhostRadar(devices:List<Device>,scanning:Boolean,mask:Boolean,onDevice:(String)->Unit,onExpand:()->Unit) {
    val nodes=devices.filterNot { it.isGateway }.sortedBy { it.ip }.take(8)
    val gateway=devices.firstOrNull { it.isGateway }
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(260.dp),contentAlignment=Alignment.Center) {
            val radius=minOf(maxWidth.value/2-30,96f).coerceAtLeast(0f)
            Canvas(Modifier.fillMaxSize()) {
                val r=radius.dp.toPx()
                for(f in listOf(.4f,.7f,1f)) drawCircle(Border,r*f,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                nodes.forEachIndexed { i,_ ->
                    val a=2*PI*i/nodes.size-PI/2
                    drawLine(TextSecondary.copy(alpha=.5f),center,center+Offset((cos(a)*r).toFloat(),(sin(a)*r).toFloat()),strokeWidth=1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5f,5f)))
                }
                if(scanning) drawArc(Primary.copy(alpha=.25f),-90f,55f,true,topLeft=center-Offset(r,r),size=androidx.compose.ui.geometry.Size(r*2,r*2))
            }
            Box(Modifier.size(64.dp).background(SurfaceHighlight,CircleShape).border(2.dp,Primary,CircleShape).clickable(onClick={if(gateway!=null) onDevice(gateway.ip) else onExpand()}),contentAlignment=Alignment.Center) {
                Icon(Icons.Default.Router,"Шлюз / топология",tint=Primary,modifier=Modifier.size(32.dp))
            }
            nodes.forEachIndexed { i,device ->
                val a=2*PI*i/nodes.size-PI/2
                Box(Modifier.offset((cos(a)*radius).toFloat().dp,(sin(a)*radius).toFloat().dp).size(48.dp).background(SurfaceElevated,CircleShape).border(1.dp,TextSecondary,CircleShape).clickable { onDevice(device.ip) },contentAlignment=Alignment.Center) {
                    val icon=when(device.deviceType) {
                        DeviceType.PHONE,DeviceType.TABLET -> Icons.Default.Smartphone
                        DeviceType.PC,DeviceType.LAPTOP -> Icons.Default.Computer
                        DeviceType.TV -> Icons.Default.Tv
                        DeviceType.CAMERA -> Icons.Default.Videocam
                        DeviceType.PRINTER -> Icons.Default.Print
                        else -> Icons.Default.Devices
                    }
                    Icon(icon,PrivacyFormatter.deviceText(device.displayName,device,mask),tint=TextPrimary,modifier=Modifier.size(24.dp))
                    if(device.isOnline) Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(8.dp).background(Success,CircleShape))
                }
            }
        }
        Text("ЛОГИЧЕСКАЯ ТОПОЛОГИЯ",style=MaterialTheme.typography.labelSmall,color=TextSecondary)
        TextButton(onClick=onExpand) { Text(if(devices.size>9) "Все устройства · ${devices.size}" else "Открыть топологию",color=Primary) }
    }
}
