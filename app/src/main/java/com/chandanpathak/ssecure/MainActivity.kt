package com.chandanpathak.ssecure

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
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
import android.widget.MediaController
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Welcome, setup, app list, settings and intruder gallery. */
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
        Intruder.stop()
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

    private fun title(value: String) = text(value, 26f).apply { typeface = Typeface.DEFAULT_BOLD }

    private fun row(head: String, detail: String) = tile().apply {
        addView(TextView(this@MainActivity).apply { text = head; textSize = 17f })
        addView(TextView(this@MainActivity).apply { text = detail; textSize = 13f; alpha = 0.65f })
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
        addView(text("Your apps. Only yours.").apply { alpha = 0.7f })
        addView(row("🔐  App Lock", "PIN, pattern or password"))
        addView(row("👆  Biometrics", "Quick unlock with fingerprint or face"))
        addView(row("🚨  Intruder Alert", "Siren and video after wrong attempts"))
        addView(row("🛡  Your data is safe", "Wrong attempts never erase anything"))
        addView(button("Get started") { chooseType() })
        addView(text("Developer: Chandan Pathak", 13f).apply { alpha = 0.6f })
    })

    private fun chooseType() {
        inSetup = true
        show(column().apply {
            addView(title("Choose your lock"))
            if (!Biometric.available(this@MainActivity)) {
                addView(text("Add a fingerprint in your phone settings first, then come back."))
                addView(button("Open settings") {
                    inSetup = false
                    startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                })
                return@apply
            }
            addView(text("Fingerprint or face is set up too. You can unlock with either one."))
            addView(button("PIN") { create(SecretType.PIN, null) })
            addView(button("Pattern") { create(SecretType.PATTERN, null) })
            addView(button("Password") { create(SecretType.PASSWORD, null) })
            if (store.isSetUp) addView(button("Back", filled = false) { inSetup = false; settings() })
        })
    }

    private fun create(type: SecretType, first: String?, error: String = "") {
        val name = type.name.lowercase().replace("pin", "PIN")
        show(column().apply {
            addView(title(if (first == null) "Create a $name" else "Confirm your $name"))
            addView(text(error))
            addView(secretInput(type) { value ->
                val minimum = if (type == SecretType.PASSWORD) 6 else 4
                when {
                    value.length < minimum -> create(type, null, "Use at least $minimum")
                    first == null -> create(type, value)
                    value != first -> create(type, null, "They did not match, start again")
                    else -> prompt = Biometric.ask(this@MainActivity, {
                        store.saveSecret(type, value)
                        store.markSecretUsed()
                        inSetup = false
                        signedIn = true
                        recoveryCode()
                    }) { chooseType() }
                }
            })
            addView(button("Back", filled = false) { chooseType() })
        })
    }

    /** S-Secure itself is locked, so nobody can switch protection off from inside it. */
    private fun signIn() {
        panel?.cancel()
        val content = column()
        val unlockPanel = UnlockPanel(this, store, {
            signedIn = true
            apps()
        }) { open -> content.visibility = if (open) View.INVISIBLE else View.VISIBLE }
        panel = unlockPanel
        show(content.apply {
            addView(title("🔒 S-Secure"))
            addView(unlockPanel.view)
            addView(button("Forgot your lock?", filled = false) { forgot() })
        })
        window.decorView.post { unlockPanel.start() }
    }

    private fun serviceOn(): Boolean {
        val mine = ComponentName(this, LockService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')
            ?.any { ComponentName.unflattenFromString(it) == mine } == true
    }

    private fun askNotifications() {
        if (store.pauseForUpi && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATIONS)
        }
    }

    private fun upiApps(): Unit = show(column().apply {
        addView(title("UPI apps"))
        addView(text("App Lock turns off when one of these opens."))
        val current = Upi.apps(this@MainActivity, store)
        val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(launchable, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedWith(compareBy<Pair<String, String>> { it.first !in current }.thenBy { it.second.lowercase() })
            .forEach { (pkg, label) ->
                addView(toggle(label, pkg in current) { on ->
                    store.upiAdded = if (on) store.upiAdded + pkg else store.upiAdded - pkg
                    store.upiRemoved = if (on) store.upiRemoved - pkg else store.upiRemoved + pkg
                })
            }
        addView(button("Back", filled = false) { settings() })
    })

    private fun apps(): Unit = show(column().apply {
        askNotifications()
        addView(title("Lock your apps"))
        addView(button("⚙  Settings", filled = false) { settings() })
        addView(button("📷  Intruders", filled = false) { intruders() })
        if (!serviceOn()) {
            addView(text("⚠ App Lock is off. Turn on 'S-Secure App Lock' in Accessibility."))
            addView(button("Turn on App Lock") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        }
        val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(launchable, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
            .forEach { (pkg, label) ->
                addView(toggle(label, pkg in store.lockedApps) { on ->
                    store.lockedApps = if (on) store.lockedApps + pkg else store.lockedApps - pkg
                })
            }
    })

    private fun recoveryCode(): Unit = show(column().apply {
        addView(title("Recovery Code"))
        addView(text("Write this on paper. It will not be shown again. You need it if you forget your lock."))
        addView(tile().apply { addView(text(store.newRecoveryCode(), 24f)) })
        addView(button("I have written it down") { apps() })
    })

    private fun forgot() {
        panel?.cancel()
        show(column().apply {
            addView(title("Enter Recovery Code"))
            val status = text("")
            addView(status)
            val field = EditText(this@MainActivity).apply {
                hint = "XXXX-XXXX-XXXX"
                gravity = Gravity.CENTER
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            }
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(button("Create a new lock") {
                val wait = store.waitMillis()
                when {
                    wait > 0 -> status.text = "Try again in ${wait / 1000 + 1} seconds"
                    !store.matchesRecovery(field.text.toString()) -> {
                        store.recordFailure()
                        status.text = "Wrong code"
                    }
                    else -> {
                        store.recordSuccess()
                        signedIn = true
                        chooseType()
                    }
                }
            })
            addView(button("Back", filled = false) { signIn() })
        })
    }

    private fun settings(): Unit = show(column().apply {
        addView(title("Settings"))
        addView(tile().apply {
            addView(toggle("Require both (more secure)", store.needBoth) { store.needBoth = it })
            addView(toggle("Fully hide the app behind", store.hideFully) { store.hideFully = it })
            addView(toggle("Siren after 5 wrong tries", store.siren) { store.siren = it })
            addView(toggle("Intruder photo and video", store.capture) { on ->
                store.capture = on
                if (on) requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), PERMISSIONS)
            })
        })
        addView(tile().apply {
            addView(toggle("Turn off for UPI apps (beta)", store.pauseForUpi) { on ->
                store.pauseForUpi = on
                if (on) askNotifications()
            })
            addView(TextView(this@MainActivity).apply {
                text = "While it is off, none of your apps are locked. Anyone who opens a UPI app turns it off."
                textSize = 13f
                alpha = 0.65f
            })
        })
        addView(button("Choose UPI apps", filled = false) { upiApps() })
        addView(button("Test siren", filled = false) { Siren.start(this@MainActivity) })
        addView(button("Stop siren", filled = false) { Siren.stop() })
        addView(choices("When the lock opens", if (store.startWith == "secret") "secret" else "bio",
            listOf("bio" to "Fingerprint / face first", "secret" to "PIN / pattern / password first")
        ) { store.startWith = it })
        addView(choices("Lock reminder (so you don't forget it)", store.remindDays.toString(),
            listOf("0" to "Off", "1" to "Daily", "7" to "Weekly", "30" to "Monthly", "365" to "Yearly")
        ) { store.remindDays = it.toInt() })
        addView(button("Back up settings") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "s-secure-backup.json")
            startActivityForResult(intent, EXPORT)
        })
        addView(button("Restore settings", filled = false) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            startActivityForResult(intent, IMPORT)
        })
        addView(button("Change PIN / Pattern / Password") { chooseType() })
        addView(button("New Recovery Code", filled = false) { recoveryCode() })
        addView(button("Accessibility settings", filled = false) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        addView(button("Back", filled = false) { apps() })
        addView(text("S-Secure 0.8 beta  •  Developer: Chandan Pathak", 13f).apply { alpha = 0.6f })
    })

    private fun choices(head: String, current: String, options: List<Pair<String, String>>, pick: (String) -> Unit) =
        tile().apply {
            addView(TextView(this@MainActivity).apply { text = head; textSize = 17f })
            val group = RadioGroup(this@MainActivity)
            options.forEach { (value, label) ->
                val option = RadioButton(this@MainActivity).apply {
                    text = label
                    id = View.generateViewId()
                    setOnClickListener { pick(value) }
                }
                group.addView(option)
                if (current == value) group.check(option.id)
            }
            addView(group)
        }

    private fun toggle(label: String, on: Boolean, change: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 16f
        isChecked = on
        setPadding(0, dp(10), 0, dp(10))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        setOnCheckedChangeListener { _, value -> change(value) }
    }

    private fun intruders(): Unit = show(column().apply {
        addView(title("Intruders"))
        val videos = Intruder.folder(this@MainActivity).listFiles { f -> f.extension == "mp4" }
            ?.sortedByDescending { it.name }.orEmpty()
        if (!store.capture) addView(text("Capture is off. Turn it on in Settings."))
        if (videos.isEmpty()) addView(text("No captures yet."))
        videos.forEach { video ->
            val photo = File(video.path.removeSuffix(".mp4") + ".jpg")
            addView(tile().apply {
                val time = video.nameWithoutExtension.toLongOrNull() ?: 0
                addView(text(DateFormat.getDateTimeInstance().format(Date(time))))
                BitmapFactory.decodeFile(photo.path)?.let { picture ->
                    addView(ImageView(this@MainActivity).apply {
                        setImageBitmap(picture)
                        adjustViewBounds = true
                        maxHeight = dp(220)
                    })
                }
                addView(button("Play video") { play(video) })
                addView(button("Delete", filled = false) {
                    video.delete()
                    photo.delete()
                    intruders()
                })
            })
        }
        addView(button("Back", filled = false) { apps() })
    })

    private fun play(video: File) = show(column().apply {
        val player = VideoView(this@MainActivity)
        player.setMediaController(MediaController(this@MainActivity))
        player.setVideoPath(video.path)
        addView(player, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(420)))
        addView(button("Back", filled = false) { intruders() })
        player.start()
    })

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        if (requestCode == PERMISSIONS && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            store.capture = false
            toast("Camera permission is needed for intruder capture")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        // The backup holds settings only. The PIN and Recovery Code are never written out.
        val done = runCatching {
            if (requestCode == EXPORT) {
                val json = JSONObject()
                    .put("apps", JSONArray(store.lockedApps.toList()))
                    .put("needBoth", store.needBoth)
                    .put("hideFully", store.hideFully)
                    .put("siren", store.siren)
                    .put("startWith", store.startWith)
                    .put("remindDays", store.remindDays)
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString().toByteArray()) }
            } else {
                val json = JSONObject(contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
                val apps = json.getJSONArray("apps")
                store.lockedApps = (0 until apps.length()).map { apps.getString(it) }.toSet()
                store.needBoth = json.optBoolean("needBoth")
                store.hideFully = json.optBoolean("hideFully")
                store.siren = json.optBoolean("siren", true)
                store.startWith = json.optString("startWith", "ask")
                store.remindDays = json.optInt("remindDays")
            }
        }.isSuccess
        toast(if (done) "Done" else "That did not work")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val PERMISSIONS = 1
        const val EXPORT = 2
        const val IMPORT = 3
        const val NOTIFICATIONS = 4
    }
}
