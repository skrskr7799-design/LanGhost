package com.langhost

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import com.langhost.ui.LockGate
import com.langhost.ui.navigation.LanGhostNavHost
import com.langhost.ui.theme.LanGhostTheme

class MainActivity : FragmentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Fail closed until the persisted lock preference has loaded.
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            LanGhostTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LockGate {
                        LaunchedEffect(Unit) {
                            (application as LanGhostApp).updateCoordinator.checkAutomatically()
                        }
                        LanGhostNavHost(windowSizeClass = windowSizeClass)
                    }
                }
            }
        }
    }
}
