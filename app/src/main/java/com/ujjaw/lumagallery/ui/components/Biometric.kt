package com.ujjaw.lumagallery.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/** Once unlocked with biometrics, stays unlocked for the current app session. */
object BiometricGate {
    private val state = androidx.compose.runtime.mutableStateOf(false)

    var unlocked: Boolean
        get() = state.value
        set(value) {
            state.value = value
        }
}

/** Compose often hands out a ContextWrapper, so walk up to the real Activity. */
private fun Context.activityOrNull(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Asks for the device lock (fingerprint/face/PIN) before opening private areas
 * such as Trash and Hidden. If the phone has no lock set up, the action runs at
 * once so the user is never locked out of their own data.
 */
fun requireUnlock(
    context: Context,
    subtitle: String = "Verify to open your private items",
    force: Boolean = false,
    onPass: () -> Unit
) {
    if (BiometricGate.unlocked && !force) {
        onPass()
        return
    }
    val manager = BiometricManager.from(context)
    val supported = if (Build.VERSION.SDK_INT >= 30) {
        manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
    } else {
        @Suppress("DEPRECATION")
        manager.canAuthenticate()
    }
    if (supported != BiometricManager.BIOMETRIC_SUCCESS) {
        // No biometrics/lock set — don't lock the user out of their own data
        BiometricGate.unlocked = true
        onPass()
        return
    }
    val activity = context.activityOrNull() as? androidx.fragment.app.FragmentActivity
    if (activity == null) {
        // Cannot show a prompt without the activity; keep the private area locked.
        return
    }
    val info = if (Build.VERSION.SDK_INT >= 30) {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock private area")
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
    } else {
        @Suppress("DEPRECATION")
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock private area")
            .setSubtitle(subtitle)
            .setDeviceCredentialAllowed(true)
            .build()
    }
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(context),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                BiometricGate.unlocked = true
                onPass()
            }
        }
    )
    prompt.authenticate(info)
}
