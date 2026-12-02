package com.langhost

import android.os.Bundle
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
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
    // Register outside LockGate and navigation. Locking removes the settings composition
    // when the installer opens, but must not unregister the result callback.
    private val installerResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        (application as LanGhostApp).updateCoordinator.installerReturned()
    }
    private val permissionResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        (application as LanGhostApp).updateCoordinator.permissionSettingsReturned()
    }

    internal fun launchUpdateInstaller(intent: Intent) {
        check(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
        installerResult.launch(intent)
    }

    internal fun launchUpdatePermissionSettings(intent: Intent) {
        check(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
        permissionResult.launch(intent)
    }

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
