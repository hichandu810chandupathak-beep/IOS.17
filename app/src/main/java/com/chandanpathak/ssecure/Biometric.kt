package com.chandanpathak.ssecure

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

object Biometric {
    // WEAK also allows face unlock on phones that offer it to apps.
    private const val ALLOWED = BiometricManager.Authenticators.BIOMETRIC_WEAK

    fun available(activity: Activity): Boolean =
        activity.getSystemService(BiometricManager::class.java)
            .canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS

    fun ask(
        activity: Activity,
        onSuccess: () -> Unit,
        onFail: () -> Unit = {},
        negative: String = "Cancel",
        onNegative: (() -> Unit)? = null,
        onStop: (String) -> Unit
    ): CancellationSignal {
        val cancel = CancellationSignal()
        BiometricPrompt.Builder(activity)
            .setTitle("S-Secure")
            .setSubtitle("Use your fingerprint or face")
            .setAllowedAuthenticators(ALLOWED)
            .setNegativeButton(negative, activity.mainExecutor) { _, _ -> onNegative?.invoke() ?: onStop("Cancelled") }
            .build()
            .authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                override fun onAuthenticationFailed() = onFail()
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    // Ignore the callback for a prompt that the app closed itself.
                    if (!cancel.isCanceled) onStop(message.toString())
                }
            })
        return cancel
    }
}
