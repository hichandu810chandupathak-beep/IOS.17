package com.chandanpathak.ssecure

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch

/** Welcome, setup, and the list of apps to lock. */
class MainActivity : Activity() {
    private lateinit var store: Store
    private var signedIn = false
    private var inSetup = false
    private var prompt: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        store = Store(this)
    }

    override fun onStart() {
        super.onStart()
        when {
            inSetup -> Unit
            !store.isSetUp -> welcome()
            !signedIn -> signIn()
            else -> apps()
        }
    }

    override fun onStop() {
        super.onStop()
        prompt?.cancel()
        signedIn = false
    }

    private fun show(content: LinearLayout) {
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isFillViewport = true
            addView(content)
        })
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(250).start()
    }

    private fun welcome() = show(column().apply {
        addView(text("🛡", 72f))
        addView(text("S-Secure", 34f))
        addView(text("Aapki apps par PIN, pattern ya password ke saath fingerprint / face ka lock."))
        addView(text("Developer: Chandan Pathak", 14f))
        addView(button("Shuru karein") { chooseType() })
    })

    private fun chooseType() {
        inSetup = true
        show(column().apply {
            addView(text("Lock chunein", 24f))
            if (!Biometric.available(this@MainActivity)) {
                addView(text("Pehle phone Settings me fingerprint add karein, phir wapas aayein."))
                addView(button("Settings kholein") {
                    inSetup = false
                    startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                })
                return@apply
            }
            addView(text("Iske saath fingerprint / face bhi lagega."))
            addView(button("PIN") { create(SecretType.PIN, null) })
            addView(button("Pattern") { create(SecretType.PATTERN, null) })
            addView(button("Password") { create(SecretType.PASSWORD, null) })
        })
    }

    private fun create(type: SecretType, first: String?, error: String = "") {
        show(column().apply {
            addView(text(if (first == null) "Naya ${type.name} banayein" else "Dobara daalein", 24f))
            addView(text(error))
            addView(secretInput(type) { value ->
                val minimum = if (type == SecretType.PASSWORD) 6 else 4
                when {
                    value.length < minimum -> create(type, null, "Kam se kam $minimum rakhein")
                    first == null -> create(type, value)
                    value != first -> create(type, null, "Match nahi hua, phir se banayein")
                    else -> prompt = Biometric.ask(this@MainActivity, {
                        store.saveSecret(type, value)
                        inSetup = false
                        signedIn = true
                        apps()
                    }) { chooseType() }
                }
            })
            addView(button("Peeche") { chooseType() })
        })
    }

    /** S-Secure itself is locked, so nobody can switch protection off from inside it. */
    private fun signIn(message: String = "") {
        show(column().apply {
            addView(text("🔒 S-Secure", 26f))
            val status = text(message)
            addView(status)
            addView(secretInput(store.type) { value ->
                val wait = store.waitMillis()
                when {
                    wait > 0 -> status.text = "${wait / 1000 + 1} second ruk kar try karein"
                    !store.matches(value) -> {
                        store.recordFailure()
                        status.text = "Galat, dobara try karein"
                    }
                    else -> {
                        val done = {
                            store.recordSuccess()
                            signedIn = true
                            apps()
                        }
                        if (Biometric.available(this@MainActivity)) {
                            prompt = Biometric.ask(this@MainActivity, done) { status.text = it }
                        } else {
                            done()
                        }
                    }
                }
            })
        })
    }

    private fun serviceOn(): Boolean {
        val mine = ComponentName(this, LockService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')
            ?.any { ComponentName.unflattenFromString(it) == mine } == true
    }

    private fun apps() = show(column().apply {
        addView(text("Apps lock karein", 24f))
        if (!serviceOn()) {
            addView(text("⚠ Lock abhi band hai. Accessibility me 'S-Secure App Lock' on karein."))
            addView(button("Lock on karein") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        }
        val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(launchable, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
            .forEach { (pkg, label) ->
                addView(Switch(this@MainActivity).apply {
                    text = label
                    textSize = 17f
                    isChecked = pkg in store.lockedApps
                    setPadding(0, dp(12), 0, dp(12))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    setOnCheckedChangeListener { _, on ->
                        store.lockedApps = if (on) store.lockedApps + pkg else store.lockedApps - pkg
                    }
                })
            }
    })
}
