package com.chandanpathak.ssecure

import android.app.Activity
import android.os.CancellationSignal
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout

/** The unlock controls: the user picks fingerprint/face or PIN, unless both are required. */
class UnlockPanel(
    private val activity: Activity,
    private val store: Store,
    private val onSuccess: () -> Unit,
    /** true while the system fingerprint box is open, so the card behind can be hidden. */
    private val onPrompt: (Boolean) -> Unit = {}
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
            store.reminderDue -> {
                showSecret()
                status.text = "Memory check: enter your $secretName"
            }
            store.startWith == "secret" -> showSecret()
            else -> { showChoice(); askBiometric() }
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
        status.text = "How do you want to unlock?"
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
            wait > 0 -> status.text = "Try again in ${wait / 1000 + 1} seconds"
            !store.matches(secret) -> {
                status.text = "Wrong $secretName, try again"
                failed()
            }
            store.needBoth && Biometric.available(activity) -> {
                store.markSecretUsed()
                view.addView(activity.button("Scan fingerprint / face") { askBiometric() })
                askBiometric()
            }
            else -> {
                store.markSecretUsed()
                succeed()
            }
        }
    }

    private fun askBiometric() {
        cancel()
        onPrompt(true)
        prompt = Biometric.ask(
            activity,
            ::succeed,
            ::failed,
            negative = if (store.needBoth) "Cancel" else "Use $secretName",
            onNegative = if (store.needBoth) null else ({ onPrompt(false); showSecret() })
        ) {
            onPrompt(false)
            status.text = it
        }
    }

    /** Video after 3 wrong tries, siren after 5. Nothing is ever erased. */
    private fun failed() {
        val count = store.recordFailure()
        if (store.capture && count >= 3) Intruder.start(activity)
        if (store.siren && count % 5 == 0) Siren.start(activity)
    }

    private fun succeed() {
        Siren.stop()
        Intruder.stop()
        store.recordSuccess()
        onSuccess()
    }
}
