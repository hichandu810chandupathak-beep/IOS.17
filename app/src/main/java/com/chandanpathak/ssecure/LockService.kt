package com.chandanpathak.ssecure

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Watches which app is in front and shows the lock for protected ones. */
class LockService : AccessibilityService() {
    private lateinit var store: Store
    private var front = ""

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) unlocked = "" else lockIfNeeded(front)
        }
    }

    override fun onServiceConnected() {
        store = Store(this)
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

    override fun onInterrupt() {}

    override fun onDestroy() {
        runCatching { unregisterReceiver(screen) }
        super.onDestroy()
    }

    companion object {
        /** The one app that is currently unlocked. Cleared when the user leaves it. */
        @Volatile
        var unlocked = ""
    }
}
