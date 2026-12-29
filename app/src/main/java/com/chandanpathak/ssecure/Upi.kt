package com.chandanpathak.ssecure

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

object Upi {
    private const val NOTIFICATION = 1

    // These also accept UPI links, but are mainly used for other things.
    private val mixed = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.amazon.mShop.android.shopping",
        "in.amazon.mShop.android.shopping", "com.flipkart.android", "com.truecaller"
    )

    /** Installed apps that can make a UPI payment. */
    fun detected(context: Context): Set<String> =
        context.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")), 0)
            .map { it.activityInfo.packageName }
            .toSet() - mixed

    fun apps(context: Context, store: Store): Set<String> =
        detected(context) + store.upiAdded - store.upiRemoved

    fun notifyPaused(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("upi", "App Lock paused", NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            NOTIFICATION,
            Notification.Builder(context, "upi")
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle("App Lock is OFF")
                .setContentText("After your payment, tap here to turn it on again.")
                .setContentIntent(open)
                .setOngoing(true)
                .build()
        )
    }

    fun clear(context: Context) =
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
}
