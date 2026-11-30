package com.langhost.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.unit.dp

object LanGhostSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
    val section = 40.dp
}

object LanGhostShapes {
    val control = RoundedCornerShape(12.dp)
    val card = CutCornerShape(10.dp)
    val panel = CutCornerShape(12.dp)
    val hero = CutCornerShape(16.dp)
}

object LanGhostMotion {
    const val quickMs = 140
    const val standardMs = 220
    const val emphasisMs = 320
}
