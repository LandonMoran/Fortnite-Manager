package com.fortnitecloudsync.service

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.fortnitecloudsync.data.Session

/**
 * The small front door to [PartyLinkService]: start it, stop it, and ask for the
 * two things Android needs before a service can keep running away from the app.
 *
 * Both asks are plain system prompts. Nothing here reads the device key or a token.
 */
object LinkService {

    /** Ask for the notification permission Android 13 and later needs. */
    const val NOTIFICATION_REQUEST = 4_102

    /**
     * Start the link. It is only started with a saved sign-in: with none there is
     * nothing to keep, and a service with nothing to do would lie about it.
     */
    fun start(context: Context) {
        if (!Session.hasSignIn()) return
        val intent = Intent(context, PartyLinkService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    /** Stop it cleanly. Signing out calls this, so nothing is left running. */
    fun stop(context: Context) {
        runCatching { context.stopService(Intent(context, PartyLinkService::class.java)) }
    }

    /** True when Android already lets the app ignore battery optimisation. */
    fun isExemptFromBatteryOptimisation(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Ask Android to leave the app's connection alone.
     *
     * Android 14 and 15 slow a background app down and can freeze it, which is
     * what ended his link when he moved away. This is the one system prompt that
     * lifts that. A "no" answer is not an error: the service still runs, and the
     * connection line still tells the truth.
     */
    fun askBatteryOptimisation(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (isExemptFromBatteryOptimisation(context)) return
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:" + context.packageName)
        )
        runCatching {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** Ask for notifications, so the service's notification is not hidden. */
    fun requestNotifications(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runCatching {
                activity.requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    NOTIFICATION_REQUEST
                )
            }
        }
    }
}
