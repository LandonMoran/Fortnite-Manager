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
import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog

/**
 * The small front door to [PartyLinkService]: start it, stop it, and ask for the
 * two things Android needs before a service can keep running away from the app.
 *
 * Both asks are plain system prompts. Nothing here reads the device key or a token.
 */
object LinkService {

    /** Ask for the notification permission Android 13 and later needs. */
    const val NOTIFICATION_REQUEST = 4_102

    /** The one line written when he refuses the notification permission. */
    const val NOTIFICATIONS_OFF = "Notifications are off, so the connection notice is hidden."

    /** The plain sentence before the system prompt. */
    const val NOTIFICATIONS_ASK =
        "Allow notifications, so the party link can show its notice in the shade."

    private const val PREFS = "party-link"
    private const val ASKED = "notifications-asked"

    /**
     * Start the link. It is only started with a saved sign-in: with none there is
     * nothing to keep, and a service with nothing to do would lie about it.
     *
     * A start that the system refuses is never silent: it is written to the log
     * and the connection line says it is not connected.
     */
    fun start(context: Context): Boolean {
        if (!Session.hasSignIn()) return false
        return send(context, Intent(context, PartyLinkService::class.java), "start")
    }

    /**
     * The app came back to the front. The service reads at once, so a session that
     * died while the app was away is rebuilt instead of shown as it was.
     */
    fun resume(context: Context): Boolean {
        if (!Session.hasSignIn()) return false
        val intent = Intent(context, PartyLinkService::class.java)
            .setAction(PartyLinkService.ACTION_RESUME)
        return send(context, intent, "resume")
    }

    private fun send(context: Context, intent: Intent, what: String): Boolean {
        val sent = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        if (sent.isFailure) {
            val reason = sent.exceptionOrNull()?.message ?: "the system refused it"
            SessionLog.add("The connection service did not $what.", reason)
            ConnectionLine.notConnected()
            return false
        }
        return true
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

    /** True when the app may show the connection notice. */
    fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * Ask for notifications once, in a plain sentence, so the service's notice is
     * not hidden. The answer is handled in [onNotificationAnswer].
     */
    fun requestNotifications(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (notificationsAllowed(activity)) return
        // One ask only. A refusal is his answer, and the app does not ask again.
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(ASKED, false)) return
        prefs.edit().putBoolean(ASKED, true).apply()
        SessionLog.add(NOTIFICATIONS_ASK)
        runCatching {
            activity.requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_REQUEST
            )
        }
    }

    /**
     * His answer to the notification prompt. A refusal writes one status-log line,
     * so the hidden notice is never a silent fault.
     */
    fun onNotificationAnswer(granted: Boolean) {
        if (!granted) SessionLog.add(NOTIFICATIONS_OFF)
    }
}
