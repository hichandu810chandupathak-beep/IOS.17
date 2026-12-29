package com.chandanpathak.ssecure

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Watches which app is in front and shows the lock for protected ones. */
class LockService : AccessibilityService() {
    private lateinit var store: Store
    private var front = ""
    private val handler = Handler(Looper.getMainLooper())

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) unlocked = "" else lockIfNeeded(front)
        }
    }

    override fun onServiceConnected() {
        store = Store(this)
        onUnlocked = ::remember
        Upi.clear(this)
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        })
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        // Keyboards, toasts and dialogs are not activities and do not count as leaving an app.
        val isActivity = runCatching {
            packageManager.getActivityInfo(ComponentName(pkg, event.className.toString()), 0)
        }.isSuccess
        if (isActivity) {
            front = pkg
            if (pkg != unlocked) unlocked = ""
        }
        // A locked UPI app must be unlocked first, then the service pauses.
        val mustUnlock = store.isSetUp && pkg in store.lockedApps && pkg != unlocked
        if (isActivity && !mustUnlock && store.pauseForUpi && pkg in Upi.apps(this, store)) {
            // UPI apps refuse to work while an accessibility service is on.
            Upi.notifyPaused(this)
            Toast.makeText(this, "App Lock is OFF for UPI payment", Toast.LENGTH_LONG).show()
            disableSelf()
            return
        }
        if (isActivity || pkg in store.lockedApps) lockIfNeeded(pkg)
    }

    private fun lockIfNeeded(pkg: String) {
        if (!store.isSetUp || pkg == unlocked || pkg !in store.lockedApps) return
        startActivity(
            Intent(this, LockActivity::class.java)
                .putExtra(LockActivity.EXTRA_PACKAGE, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /**
     * Taken a moment after unlock, when the app has fully drawn. The next lock uses it at once,
     * so there is no delay and no half-loaded or black picture.
     */
    private fun remember(pkg: String) {
        handler.removeCallbacksAndMessages(null)
        longArrayOf(1_200, 4_000).forEach { delay ->
            handler.postDelayed({
                if (unlocked == pkg && front == pkg && !store.hideFully) capture(pkg)
            }, delay)
        }
    }

    private fun capture(pkg: String) {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                runCatching { blur(screenshot) }.getOrNull()
                    ?.takeIf { unlocked == pkg && front == pkg && !isBlack(it) }
                    ?.let { backdrops[pkg] = it }
                screenshot.hardwareBuffer.close()
            }

            override fun onFailure(errorCode: Int) {}
        })
    }

    private fun isBlack(picture: Bitmap): Boolean {
        for (x in 0 until picture.width step 8) {
            for (y in 0 until picture.height step 8) {
                val color = picture.getPixel(x, y)
                if (maxOf(Color.red(color), Color.green(color), Color.blue(color)) > 24) return false
            }
        }
        return true
    }

    /** Shrinks the picture until nothing can be read. It stays in memory and is never saved. */
    private fun blur(screenshot: ScreenshotResult): Bitmap {
        var small = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)!!
            .copy(Bitmap.Config.ARGB_8888, false)
        while (small.width > 48) {
            small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
        }
        small = Bitmap.createScaledBitmap(small, 24, 24 * small.height / small.width, true)
        return Bitmap.createScaledBitmap(small, small.width * 8, small.height * 8, true)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        onUnlocked = null
        handler.removeCallbacksAndMessages(null)
        backdrops.clear()
        runCatching { unregisterReceiver(screen) }
        super.onDestroy()
    }

    companion object {
        /** Blurred pictures of locked apps, kept in memory only. */
        val backdrops = mutableMapOf<String, Bitmap>()

        var onUnlocked: ((String) -> Unit)? = null

        /** The one app that is currently unlocked. Cleared when the user leaves it. */
        @Volatile
        var unlocked = ""
    }
}
