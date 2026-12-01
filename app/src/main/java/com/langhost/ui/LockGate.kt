package com.langhost.ui

import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.langhost.data.AppLockSettings
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.CancellationException
import com.langhost.ui.theme.*

@Composable
fun LockGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppLockSettings(context) }
    // Null means the persisted setting has not loaded yet. Never render protected
    // content using a permissive default while DataStore is still being read.
    var settingsReadFailed by remember { mutableStateOf(false) }
    val lockFlow = remember(settings) {
        settings.biometricEnabled.catch { error ->
            if (error is CancellationException) throw error
            settingsReadFailed = true
        }
    }
    val enabled by lockFlow.collectAsState(initial = null as Boolean?)
    var unlocked by remember(enabled) { mutableStateOf(false) }
    var authEpoch by remember { mutableStateOf(0L) }
    var authenticating by remember(enabled) { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    LaunchedEffect(enabled) {
        when (enabled) {
            true -> unlocked = false
            false -> {
                unlocked = true
                authError = null
            }
            null -> Unit
        }
    }

    val activity = context as? FragmentActivity
    SideEffect {
        if (enabled == false) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    DisposableEffect(activity, enabled) {
        if (activity == null || enabled != true) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    unlocked = false
                    authEpoch++
                    authenticating = false
                    authError = null
                }
            }
            activity.lifecycle.addObserver(observer)
            onDispose { activity.lifecycle.removeObserver(observer) }
        }
    }

    when {
        enabled == null -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (settingsReadFailed) Text("Не удалось прочитать настройки блокировки. Перезапустите приложение.", color = Danger, modifier = Modifier.padding(24.dp))
                else CircularProgressIndicator(color = Primary)
            }
            return
        }
        enabled == false || unlocked -> {
            content()
            return
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Text("LanGhost", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text("Разблокируйте приложение", color = TextSecondary)
            authError?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = {
                    val activity = context as? FragmentActivity
                    if (activity == null) {
                        authError = "Не удалось открыть системную проверку. Приложение остаётся заблокированным."
                        return@Button
                    }
                    val availability = BiometricManager.from(context).canAuthenticate(authenticators)
                    if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
                        authError = "Биометрия или PIN устройства сейчас недоступны. Проверьте настройки блокировки устройства."
                        return@Button
                    }
                    val attempt = ++authEpoch
                    authenticating = true
                    try {
                        val prompt = BiometricPrompt(
                            activity,
                            ContextCompat.getMainExecutor(context),
                            object : BiometricPrompt.AuthenticationCallback() {
                                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                    if (attempt != authEpoch || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
                                    authenticating = false
                                    authError = null
                                    unlocked = true
                                }

                                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                    if (attempt != authEpoch) return
                                    authenticating = false
                                    authError = "Проверка не выполнена. Попробуйте ещё раз."
                                }
                            }
                        )
                        val info = BiometricPrompt.PromptInfo.Builder()
                            .setTitle("LanGhost")
                            .setSubtitle("Биометрия или PIN устройства")
                            .setAllowedAuthenticators(authenticators)
                            .build()
                        prompt.authenticate(info)
                    } catch (_: Exception) {
                        authenticating = false
                        authError = "Не удалось запустить системную проверку. Приложение остаётся заблокированным."
                    }
                },
                enabled = !authenticating,
                colors = ButtonDefaults.buttonColors(containerColor = Primary)
            ) {
                Text("Разблокировать")
            }
        }
    }
}
