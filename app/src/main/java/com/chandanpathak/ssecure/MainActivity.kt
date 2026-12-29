package com.chandanpathak.ssecure

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.graphics.Typeface
import android.os.CancellationSignal
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Welcome, setup, and the list of apps to lock. */
class MainActivity : Activity() {
    private lateinit var store: Store
    private var signedIn = false
    private var inSetup = false
    private var prompt: CancellationSignal? = null
    private var panel: UnlockPanel? = null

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
        panel?.cancel()
        signedIn = false
        // After first setup, leaving the app always ends a half-finished change.
        if (store.isSetUp) inSetup = false
    }

    private fun show(content: LinearLayout) {
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isFillViewport = true
            background = screenBackground()
            addView(content)
        })
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(250).start()
    }

    private fun welcome(): Unit = show(column().apply {
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_shield)
            layoutParams = LinearLayout.LayoutParams(dp(120), dp(120)).apply { topMargin = dp(24) }
            scaleX = 0.6f
            scaleY = 0.6f
            animate().scaleX(1f).scaleY(1f).setDuration(600).setInterpolator(OvershootInterpolator()).start()
        })
        addView(text("S-Secure", 38f).apply { typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
        addView(text("Aapki apps, sirf aapki.").apply { alpha = 0.7f })
        listOf(
            "🔐  App Lock" to "PIN, pattern ya password",
            "👆  Biometric" to "Fingerprint / face se turant unlock",
            "🛡  Aapka data safe" to "Galat try par kabhi wipe nahi hota"
        ).forEach { (title, detail) ->
            addView(tile().apply {
                addView(TextView(this@MainActivity).apply { text = title; textSize = 17f })
                addView(TextView(this@MainActivity).apply { text = detail; textSize = 13f; alpha = 0.65f })
            })
        }
        addView(button("Shuru karein") { chooseType() })
        addView(text("Developer: Chandan Pathak", 13f).apply { alpha = 0.6f })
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
            addView(text("Fingerprint / face bhi set hoga. Unlock kisi ek se ho sakta hai."))
            addView(button("PIN") { create(SecretType.PIN, null) })
            addView(button("Pattern") { create(SecretType.PATTERN, null) })
            addView(button("Password") { create(SecretType.PASSWORD, null) })
            if (store.isSetUp) addView(button("Peeche", filled = false) { inSetup = false; settings() })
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
                        recoveryCode()
                    }) { chooseType() }
                }
            })
            addView(button("Peeche") { chooseType() })
        })
    }

    /** S-Secure itself is locked, so nobody can switch protection off from inside it. */
    private fun signIn() {
        panel?.cancel()
        val unlockPanel = UnlockPanel(this, store) {
            signedIn = true
            apps()
        }
        panel = unlockPanel
        show(column().apply {
            addView(text("🔒 S-Secure", 26f))
            addView(unlockPanel.view)
            addView(button("PIN / Pattern / Password bhool gaye?", filled = false) { forgot() })
        })
        window.decorView.post { unlockPanel.start() }
    }

    private fun recoveryCode(): Unit = show(column().apply {
        addView(text("Recovery Code", 26f))
        addView(text("Ise kagaz par likh lein. Ye dobara nahi dikhega. PIN bhoolne par yahi kaam aayega."))
        addView(tile().apply { addView(text(store.newRecoveryCode(), 24f)) })
        addView(button("Maine likh liya") { apps() })
    })

    private fun forgot() {
        panel?.cancel()
        show(column().apply {
            addView(text("Recovery Code daalein", 24f))
            val status = text("")
            addView(status)
            val field = EditText(this@MainActivity).apply {
                hint = "XXXX-XXXX-XXXX"
                gravity = Gravity.CENTER
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            }
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(button("Naya PIN / Pattern / Password banayein") {
                val wait = store.waitMillis()
                when {
                    wait > 0 -> status.text = "${wait / 1000 + 1} second ruk kar try karein"
                    !store.matchesRecovery(field.text.toString()) -> {
                        store.recordFailure()
                        status.text = "Galat code"
                    }
                    else -> {
                        store.recordSuccess()
                        signedIn = true
                        chooseType()
                    }
                }
            })
            addView(button("Peeche", filled = false) { signIn() })
        })
    }

    private fun settings(): Unit = show(column().apply {
        addView(text("Settings", 26f))
        addView(tile().apply {
            addView(toggle("Dono zaruri (zyada secure)", store.needBoth) { store.needBoth = it })
            addView(toggle("Peeche ki app poori chhupayein", store.hideFully) { store.hideFully = it })
        })
        addView(tile().apply {
            addView(TextView(this@MainActivity).apply { text = "Lock khulte hi"; textSize = 17f })
            val group = RadioGroup(this@MainActivity)
            listOf("ask" to "Har baar puchho", "bio" to "Seedha fingerprint / face", "secret" to "Seedha PIN / pattern / password")
                .forEach { (value, label) ->
                    val option = RadioButton(this@MainActivity).apply {
                        text = label
                        id = View.generateViewId()
                        setOnClickListener { store.startWith = value }
                    }
                    group.addView(option)
                    if (store.startWith == value) group.check(option.id)
                }
            addView(group)
        })
        addView(button("PIN / Pattern / Password badlein") { chooseType() })
        addView(button("Naya Recovery Code", filled = false) { recoveryCode() })
        addView(button("Accessibility settings", filled = false) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        addView(button("Peeche", filled = false) { apps() })
        addView(text("S-Secure 0.3  •  Developer: Chandan Pathak", 13f).apply { alpha = 0.6f })
    })

    private fun toggle(label: String, on: Boolean, change: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 16f
        isChecked = on
        setPadding(0, dp(10), 0, dp(10))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        setOnCheckedChangeListener { _, value -> change(value) }
    }

    private fun serviceOn(): Boolean {
        val mine = ComponentName(this, LockService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')
            ?.any { ComponentName.unflattenFromString(it) == mine } == true
    }

    private fun apps(): Unit = show(column().apply {
        addView(text("Apps lock karein", 26f))
        addView(button("⚙  Settings", filled = false) { settings() })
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
