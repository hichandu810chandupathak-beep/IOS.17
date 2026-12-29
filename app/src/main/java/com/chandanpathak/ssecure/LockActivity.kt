package com.chandanpathak.ssecure

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedDispatcher

/** Bottom sheet over the locked app. */
class LockActivity : Activity() {
    private lateinit var store: Store
    private lateinit var root: FrameLayout
    private var target = ""
    private var panel: UnlockPanel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        target = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goHome() }
        build()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val next = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        if (next != target) {
            target = next
            build()
        }
    }

    private fun build() {
        panel?.cancel()
        val name = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(target, 0)).toString()
        }.getOrDefault("App")

        val card = card()
        card.addView(text("🔒 $name", 20f))
        val unlockPanel = UnlockPanel(this, store, ::unlock) { open ->
            card.visibility = if (open) View.INVISIBLE else View.VISIBLE
        }
        panel = unlockPanel
        card.addView(unlockPanel.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(text("🛡 Secured by Android Keystore", 12f).apply { alpha = 0.6f })

        // Our own blur, so it works even when the phone has window blur turned off.
        val picture = if (store.hideFully) null else LockService.backdrops[target] ?: iconBackdrop()
        root = FrameLayout(this).apply {
            background = if (picture == null) {
                ColorDrawable(0xFF101216.toInt())
            } else {
                LayerDrawable(arrayOf(BitmapDrawable(resources, picture), ColorDrawable(0x33000000)))
            }
            // Keep the sheet above the navigation bar and the keyboard.
            setOnApplyWindowInsetsListener { view, insets ->
                val space = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(space.left + dp(10), space.top, space.right + dp(10), space.bottom + dp(10))
                insets
            }
        }
        val scroll = ScrollView(this)
        scroll.addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
        // The fingerprint prompt needs a focused window.
        root.post { unlockPanel.start() }
    }

    /** Soft colours from the app icon, used until a picture of the app exists. */
    private fun iconBackdrop(): Bitmap? = runCatching {
        val icon = packageManager.getApplicationIcon(target)
        var picture = Bitmap.createBitmap(96, 192, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply {
            drawColor(0xFF3A4675.toInt())
            icon.setBounds(-24, 24, 120, 168)
            icon.draw(this)
        }
        listOf(48, 24, 12, 6).forEach { picture = Bitmap.createScaledBitmap(picture, it, it * 2, true) }
        listOf(24, 96).forEach { picture = Bitmap.createScaledBitmap(picture, it, it * 2, true) }
        picture
    }.getOrNull()

    private fun unlock() {
        LockService.unlocked = target
        LockService.onUnlocked?.invoke(target)
        root.animate()
            .alpha(0f)
            .setDuration(280)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { finishAndRemoveTask() }
            .start()
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finishAndRemoveTask()
    }

    override fun onStart() {
        super.onStart()
        showing = target
    }

    override fun onStop() {
        showing = ""
        super.onStop()
        // Home button, recents or screen off: close. The app stays locked.
        panel?.cancel()
        Intruder.stop()
        if (!isChangingConfigurations) finishAndRemoveTask()
    }

    companion object {
        const val EXTRA_PACKAGE = "package"

        /** The app whose lock is on screen now. */
        var showing = ""
    }
}
