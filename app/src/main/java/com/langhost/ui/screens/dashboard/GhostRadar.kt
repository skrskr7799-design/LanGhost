package com.langhost.ui.screens.dashboard
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
    val candidates=devices.filterNot { it.isGateway }.distinctBy { it.ip }.sortedWith(compareByDescending<Device> { it.isLocalDevice }.thenByDescending { it.isOnline }.thenBy { it.ip })
    val gateway=devices.firstOrNull { it.isGateway }
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(260.dp),contentAlignment=Alignment.Center) {
            val radius=minOf(maxWidth.value/2-30,100f).coerceAtLeast(0f)
            val nodes=candidates.take(radarCapacity(radius))
            val angle = if(scanning) {
                val transition=rememberInfiniteTransition(label="radar")
                val rotation by transition.animateFloat(0f,360f,infiniteRepeatable(tween(2800,easing=LinearEasing)),label="sweep")
                rotation
            } else -90f
            Canvas(Modifier.fillMaxSize()) {
                val r=radius.dp.toPx()
                if(r>0f) {
                    drawCircle(Brush.radialGradient(listOf(Primary.copy(alpha=.09f),Color.Transparent),center,r),r)
                    val step=14.dp.toPx()
                    var y=step
                    while(y<size.height) {
                        var x=step
                        while(x<size.width) { drawCircle(TextSecondary.copy(alpha=.13f),.7.dp.toPx(),Offset(x,y)); x+=step }
                        y+=step
                    }
                    val inset=5.dp.toPx()
                    val arm=14.dp.toPx()
                    for(sx in listOf(-1,1)) for(sy in listOf(-1,1)) {
                        val corner=Offset(if(sx<0) inset else size.width-inset,if(sy<0) inset else size.height-inset)
                        drawLine(TextSecondary.copy(alpha=.45f),corner,corner+Offset(-sx*arm,0f),1.dp.toPx())
                        drawLine(TextSecondary.copy(alpha=.45f),corner,corner+Offset(0f,-sy*arm),1.dp.toPx())
                    }
                }
                for(f in listOf(.4f,.7f,1f)) drawCircle(Border,r*f,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                nodes.forEachIndexed { i,_ ->
                    val a=2*PI*i/nodes.size-PI/2
                    drawLine(TextSecondary.copy(alpha=.5f),center,center+Offset((cos(a)*r).toFloat(),(sin(a)*r).toFloat()),strokeWidth=1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),5.dp.toPx())))
                }
                if(scanning && r>0f) {
                    drawArc(Primary.copy(alpha=.15f),angle-55f,55f,true,topLeft=center-Offset(r,r),size=Size(r*2,r*2))
                    drawArc(Primary.copy(alpha=.8f),angle-55f,55f,false,topLeft=center-Offset(r,r),size=Size(r*2,r*2),style=Stroke(1.5.dp.toPx()))
                }
            }
            Box(Modifier.size(64.dp).background(Brush.radialGradient(listOf(SurfaceHighlight,Surface)),CircleShape).border(2.dp,if(gateway!=null) Primary else TextSecondary,CircleShape).clickable(onClick={if(gateway!=null) onDevice(gateway.ip) else onExpand()}),contentAlignment=Alignment.Center) {
                Icon(Icons.Default.Router,if(gateway!=null) "Шлюз" else "Шлюз не подтверждён",tint=if(gateway!=null) Primary else TextSecondary,modifier=Modifier.size(32.dp))
            }
            nodes.forEachIndexed { i,device ->
                val a=2*PI*i/nodes.size-PI/2
                Box(Modifier.absoluteOffset((cos(a)*radius).toFloat().dp,(sin(a)*radius).toFloat().dp).size(48.dp).background(Brush.verticalGradient(listOf(SurfaceElevated,Surface)),CircleShape).border(1.dp,TextSecondary.copy(alpha=.65f),CircleShape).semantics { stateDescription=if(device.isOnline) "Недавно подтверждено" else "Доступность не подтверждена" }.clickable { onDevice(device.ip) },contentAlignment=Alignment.Center) {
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
        TextButton(onClick=onExpand) { Text(if(devices.isNotEmpty()) "Все устройства · ${devices.size}" else "Открыть топологию",color=Primary) }
    }
}

// Keep 48dp touch targets separated from the 64dp center and each other.
internal fun radarCapacity(radius:Float):Int = if(radius<60f) 0 else (2..8).lastOrNull { 2*radius*sin(PI/it)>=52 } ?: 1
