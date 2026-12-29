package com.chandanpathak.ssecure

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedDispatcher

/** Square popup over the locked app. Secret first, then fingerprint or face. */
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
        val unlockPanel = UnlockPanel(this, store, ::unlock)
        panel = unlockPanel
        card.addView(unlockPanel.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(text("🛡 Secured by Android Keystore", 12f).apply { alpha = 0.6f })

        // Blur the app behind. If the phone has blur off, hide it almost fully instead.
        val blur = windowManager.isCrossWindowBlurEnabled && !store.hideFully
        if (blur) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = 150 }
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(if (blur) 0xC0101216.toInt() else 0xFF101216.toInt())
            fitsSystemWindows = true
        }
        val scroll = ScrollView(this)
        scroll.addView(card, FrameLayout.LayoutParams(dp(300), LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        root.addView(scroll, FrameLayout.LayoutParams(dp(300), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
        // The fingerprint prompt needs a focused window.
        root.post { unlockPanel.start() }
    }

    private fun unlock() {
        LockService.unlocked = target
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

    override fun onStop() {
        super.onStop()
        // Home button, recents or screen off: close. The app stays locked.
        panel?.cancel()
        if (!isChangingConfigurations) finishAndRemoveTask()
    }

    companion object {
        const val EXTRA_PACKAGE = "package"
    }
}
