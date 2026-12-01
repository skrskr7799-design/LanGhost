package com.langhost.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.langhost.ui.theme.LanGhostMotion
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.GridView
import com.langhost.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.langhost.ui.components.NetworkOrbit
import com.langhost.ui.screens.channels.ChannelAnalyzerScreen
import com.langhost.ui.screens.dashboard.DashboardScreen
import com.langhost.ui.screens.device.DeviceDetailScreen
import com.langhost.ui.screens.devices.DevicesScreen
import com.langhost.ui.screens.internet.PublicIpScreen
import com.langhost.ui.screens.profiles.NetworkProfilesScreen
import com.langhost.ui.screens.security.SecurityScreen
import com.langhost.ui.screens.settings.SettingsScreen
import com.langhost.ui.screens.tools.ToolsScreen
import com.langhost.ui.screens.tools.UtilitiesScreen
import com.langhost.ui.screens.topology.TopologyScreen
import com.langhost.ui.screens.wifi.NearbyNetworksScreen
import com.langhost.ui.screens.wol.WolProfilesScreen
import com.langhost.ui.theme.AccentCyan
import com.langhost.ui.theme.Background
import com.langhost.ui.theme.Border
import com.langhost.ui.theme.Divider
import com.langhost.ui.theme.Primary
import com.langhost.ui.theme.Surface
import com.langhost.ui.theme.SurfaceHighlight
import com.langhost.ui.theme.TextPrimary
import com.langhost.ui.theme.TextSecondary

object Routes {
    const val DASHBOARD = "dashboard"
    const val DEVICES = "devices"
    const val DEVICE_DETAIL = "device/{deviceIp}"
    const val SETTINGS = "settings"
    const val NEARBY_WIFI = "nearby_wifi"
    const val SECURITY = "security"
    const val UTILITIES = "utilities"
    const val TOPOLOGY = "topology"
    const val WOL = "wol"
    const val CHANNELS = "channels"
    const val PUBLIC_IP = "public_ip"
    const val PROFILES = "profiles"
    const val TOOLS = "tools"

    fun deviceDetail(ip: String) = "device/${ip.replace('.', '_')}"
    fun decodeIp(encoded: String) = encoded.replace('_', '.')
}

private data class PrimaryDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val primaryDestinations = listOf(
    PrimaryDestination(Routes.DASHBOARD, "Обзор", Icons.Default.Dashboard),
    PrimaryDestination(Routes.DEVICES, "Устройства", Icons.Default.Devices),
    PrimaryDestination(Routes.CHANNELS, "Анализ", Icons.Default.Analytics),
    PrimaryDestination(Routes.SECURITY, "Защита", Icons.Default.Security)
)
private val tabletDestinations = listOf(
    primaryDestinations[0], primaryDestinations[1],
    PrimaryDestination(Routes.TOPOLOGY, "Топология", Icons.Default.AccountTree),
    PrimaryDestination(Routes.CHANNELS, "Анализ сети", Icons.Default.Analytics),
    PrimaryDestination(Routes.UTILITIES, "Диагностика", Icons.Default.Build),
    PrimaryDestination(Routes.TOOLS, "Инструменты", Icons.Default.GridView),
    primaryDestinations[3]
)
private fun sectionFor(route: String?, expanded: Boolean): String? = when(route) {
    Routes.NEARBY_WIFI, Routes.PUBLIC_IP -> Routes.CHANNELS
    Routes.TOPOLOGY -> if(expanded) Routes.TOPOLOGY else Routes.DASHBOARD
    Routes.UTILITIES, Routes.TOOLS, Routes.WOL, Routes.PROFILES -> if(expanded) {
        if(route == Routes.UTILITIES) Routes.UTILITIES else Routes.TOOLS
    } else Routes.CHANNELS
    else -> route
}

@Composable
fun LanGhostNavHost(windowSizeClass: WindowSizeClass? = null) {
    val navController = rememberNavController()
    val expanded = windowSizeClass?.widthSizeClass == WindowWidthSizeClass.Expanded
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val previousRoute = navController.previousBackStackEntry?.destination?.route
    val selectedRoute = sectionFor(if(currentRoute == Routes.DEVICE_DETAIL) previousRoute else currentRoute,expanded)

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                // A global destination must open its root, not restore a nested screen.
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    if (expanded) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Background)) {
        val sidebarWidth = if (maxWidth >= 1040.dp) 224.dp else 192.dp
        Row(Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier.width(sidebarWidth).fillMaxHeight().statusBarsPadding().navigationBarsPadding().padding(12.dp),
                shape = CutCornerShape(14.dp), color = Surface,
                border = BorderStroke(1.dp,Border)
            ) {
                Column(Modifier.fillMaxHeight().padding(10.dp),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.ic_ghost_brand),contentDescription=null,modifier=Modifier.size(40.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text("Lan",color=TextPrimary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
                                Text("Ghost",color=Primary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
                            }
                            Text("NETWORK INTELLIGENCE",color=TextSecondary,style=MaterialTheme.typography.labelSmall,maxLines=2)
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        tabletDestinations.forEach { destination ->
                            NavigationEntry(destination,selectedRoute==destination.route,{navigateTo(destination.route)},false,Modifier.fillMaxWidth())
                        }
                    }
                    androidx.compose.material3.HorizontalDivider(color=Divider)
                    NavigationEntry(PrimaryDestination(Routes.SETTINGS,"Настройки",Icons.Default.Settings),selectedRoute==Routes.SETTINGS,{navigateTo(Routes.SETTINGS)},false,Modifier.fillMaxWidth())
                }
            }
            AppNavGraph(navController,Modifier.weight(1f))
        }
        }
    } else {
        Scaffold(containerColor=Background,bottomBar={
            Surface(
                modifier=Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=12.dp,vertical=6.dp),
                shape=CutCornerShape(14.dp),color=Surface,border=BorderStroke(1.dp,Border)
            ) {
                Row(Modifier.fillMaxWidth().padding(4.dp),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                    primaryDestinations.forEach { destination ->
                        NavigationEntry(destination,selectedRoute==destination.route,{navigateTo(destination.route)},true,Modifier.weight(1f))
                    }
                }
            }
        }) { innerPadding ->
            AppNavGraph(navController,Modifier.fillMaxSize().padding(innerPadding))
        }
    }
}

@Composable
private fun NavigationEntry(destination:PrimaryDestination,selected:Boolean,onClick:()->Unit,compact:Boolean,modifier:Modifier=Modifier) {
    val tint by animateColorAsState(if(selected) Primary else TextSecondary, animationSpec=tween(LanGhostMotion.quickMs), label="navigation tint")
    val entryColor by animateColorAsState(if(selected) SurfaceHighlight else Color.Transparent, animationSpec=tween(LanGhostMotion.quickMs), label="navigation surface")
    Surface(onClick=onClick,modifier=modifier.semantics { this.selected=selected; this.role=Role.Tab },
        shape=CutCornerShape(9.dp),color=entryColor,
        border=if(selected && !compact) BorderStroke(1.dp,Primary.copy(alpha=.45f)) else null) {
        if(compact) {
            Column(Modifier.heightIn(min=64.dp).padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Icon(destination.icon,null,tint=tint,modifier=Modifier.size(23.dp))
                Text(destination.label,color=tint,style=MaterialTheme.typography.labelMedium,maxLines=1)
                Box(Modifier.width(36.dp).height(2.dp).background(if(selected) Primary else Color.Transparent))
            }
        } else {
            Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(32.dp).background(if(selected) Primary else Color.Transparent))
                Spacer(Modifier.width(10.dp))
                Icon(destination.icon,null,tint=tint,modifier=Modifier.size(21.dp))
                Spacer(Modifier.width(10.dp))
                Text(destination.label,color=if(selected) TextPrimary else TextSecondary,style=MaterialTheme.typography.bodyMedium,maxLines=1)
            }
        }
    }
}

@Composable
private fun AppNavGraph(
    navController: androidx.navigation.NavHostController,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = Routes.DASHBOARD,
        modifier = modifier,
        enterTransition = { fadeIn(tween(LanGhostMotion.standardMs)) },
        exitTransition = { fadeOut(tween(LanGhostMotion.quickMs)) },
        popEnterTransition = { fadeIn(tween(LanGhostMotion.standardMs)) },
        popExitTransition = { fadeOut(tween(LanGhostMotion.quickMs)) }
    ) {
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                onNavigateToDevices = { navController.navigate(Routes.DEVICES) },
                onDeviceClick = { navController.navigate(Routes.deviceDetail(it)) },
                onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                onNavigateToNearbyWifi = { navController.navigate(Routes.NEARBY_WIFI) },
                onNavigateToSecurity = { navController.navigate(Routes.SECURITY) },
                onNavigateToUtilities = { navController.navigate(Routes.UTILITIES) },
                onNavigateToTopology = { navController.navigate(Routes.TOPOLOGY) },
                onNavigateToWol = { navController.navigate(Routes.WOL) },
                onNavigateToChannels = { navController.navigate(Routes.CHANNELS) },
                onNavigateToPublicIp = { navController.navigate(Routes.PUBLIC_IP) },
                onNavigateToProfiles = { navController.navigate(Routes.PROFILES) },
                onNavigateToTools = { navController.navigate(Routes.TOOLS) }
            )
        }
        composable(Routes.DEVICES) {
            DevicesScreen(
                onBack = { navController.popBackStack(Routes.DASHBOARD, false) },
                onDeviceClick = { navController.navigate(Routes.deviceDetail(it)) }
            )
        }
        composable(Routes.DEVICE_DETAIL, arguments = listOf(navArgument("deviceIp") { type = NavType.StringType })) { entry ->
            DeviceDetailScreen(
                Routes.decodeIp(entry.arguments?.getString("deviceIp") ?: ""),
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.NEARBY_WIFI) {
            NearbyNetworksScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SECURITY) { SecurityScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.UTILITIES) { UtilitiesScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.TOPOLOGY) {
            TopologyScreen(
                onBack = { navController.popBackStack() },
                onDeviceClick = { navController.navigate(Routes.deviceDetail(it)) }
            )
        }
        composable(Routes.WOL) { WolProfilesScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.CHANNELS) { ChannelAnalyzerScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.PUBLIC_IP) { PublicIpScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.PROFILES) { NetworkProfilesScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.TOOLS) {
            ToolsScreen(
                onBack = { navController.popBackStack() },
                onSecurity = { navController.navigate(Routes.SECURITY) },
                onUtilities = { navController.navigate(Routes.UTILITIES) },
                onChannels = { navController.navigate(Routes.CHANNELS) },
                onPublicIp = { navController.navigate(Routes.PUBLIC_IP) },
                onProfiles = { navController.navigate(Routes.PROFILES) },
                onWakeOnLan = { navController.navigate(Routes.WOL) },
                onWifi = { navController.navigate(Routes.NEARBY_WIFI) },
                onSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }
    }
}
