package com.chandanpathak.ssecure

import android.app.Activity
import android.os.CancellationSignal
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout

/** The unlock controls: the user picks fingerprint/face or PIN, unless both are required. */
class UnlockPanel(
    private val activity: Activity,
    private val store: Store,
    private val onSuccess: () -> Unit
) {
    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = android.view.Gravity.CENTER_HORIZONTAL
    }
    private val status = activity.text("")
    private var prompt: CancellationSignal? = null

    private val secretName: String
        get() = when (store.type) {
            SecretType.PIN -> "PIN"
            SecretType.PATTERN -> "Pattern"
            SecretType.PASSWORD -> "Password"
        }

    fun start() {
        when {
            store.needBoth || !Biometric.available(activity) -> showSecret()
            store.startWith == "bio" -> { showChoice(); askBiometric() }
            store.startWith == "secret" -> showSecret()
            else -> showChoice()
        }
    }

    fun cancel() {
        prompt?.cancel()
    }

    private fun reset() {
        cancel()
        activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        view.removeAllViews()
        status.text = ""
        view.addView(status)
    }

    private fun showChoice() {
        reset()
        status.text = "Kis se unlock karna hai?"
        view.addView(activity.button("Fingerprint / Face") { askBiometric() })
        view.addView(activity.button(secretName, filled = false) { showSecret() })
    }

    private fun showSecret() {
        reset()
        view.addView(activity.secretInput(store.type, ::check))
        if (!store.needBoth && Biometric.available(activity)) {
            view.addView(activity.button("Fingerprint / Face", filled = false) { showChoice(); askBiometric() })
        }
    }

    private fun check(secret: String) {
        val wait = store.waitMillis()
        when {
            wait > 0 -> status.text = "${wait / 1000 + 1} second ruk kar try karein"
            !store.matches(secret) -> {
                store.recordFailure()
                status.text = "Galat, dobara try karein"
            }
            store.needBoth && Biometric.available(activity) -> {
                view.addView(activity.button("Fingerprint / Face lagayein") { askBiometric() })
                askBiometric()
            }
            else -> succeed()
        }
    }

    private fun askBiometric() {
        cancel()
        prompt = Biometric.ask(activity, ::succeed) { status.text = it }
    }

    private fun succeed() {
        store.recordSuccess()
        onSuccess()
    }
}
