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
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.SettingsDataStore

/**
 * The small front door to [PartyLinkService]: start it, stop it, and ask for the
 * two things Android needs before a service can keep running away from the app.
 *
 * Both asks are plain system prompts. Nothing here reads the device key or a token.
 */
object LinkService {

    /** The one line written when he refuses the notification permission. */
    const val NOTIFICATIONS_OFF = "Notifications are off, so the connection notice is hidden."

    /** The plain sentence before the system prompt. */
    const val NOTIFICATIONS_ASK =
        "Allow notifications, so the party link can show its notice in the shade."

    private const val FILE = "party-link"
    private const val ASKED = "notifications-asked"
    private const val BATTERY_ASKED = "battery-asked"

    /**
     * Start the link. It is only started with a saved sign-in: with none there is
     * nothing to keep, and a service with nothing to do would lie about it.
     *
     * A start that the system refuses is never silent: it is written to the log
     * and the connection line says it is not connected.
     */
    fun start(context: Context): Boolean {
        if (!Session.hasSignIn()) return false
        if (!partyLinkEnabled(context)) return false
        return send(context, Intent(context, PartyLinkService::class.java), "start")
    }

    /**
     * Start the link off the UI thread: the saved sign-in is in encrypted storage,
     * so reading it on the UI thread would block the screen.
     */
    fun startOffMain(context: Context) {
        val app = context.applicationContext
        Thread({
            if (Session.hasSignIn() && partyLinkEnabled(app)) {
                send(app, Intent(app, PartyLinkService::class.java), "start")
            }
        }, "party-link-start").apply { isDaemon = true }.start()
    }

    /** Resume the link off the UI thread, for the same reason. */
    fun resumeOffMain(context: Context) {
        val app = context.applicationContext
        Thread({
            if (Session.hasSignIn() && partyLinkEnabled(app)) {
                val intent = Intent(app, PartyLinkService::class.java)
                    .setAction(PartyLinkService.ACTION_RESUME)
                send(app, intent, "resume")
            }
        }, "party-link-resume").apply { isDaemon = true }.start()
    }

    /**
     * The app came back to the front. The service reads at once, so a session that
     * died while the app was away is rebuilt instead of shown as it was.
     */
    fun resume(context: Context): Boolean {
        if (!Session.hasSignIn()) return false
        if (!partyLinkEnabled(context)) return false
        val intent = Intent(context, PartyLinkService::class.java)
            .setAction(PartyLinkService.ACTION_RESUME)
        return send(context, intent, "resume")
    }

    /** True when the party link switch in Settings is on. */
    private fun partyLinkEnabled(context: Context): Boolean {
        val app = context.applicationContext
        return DataStoreAppSettingsStore(app).read().partyLinkOn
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
        ConnectionLine.notConnected()
        PartyLink.clear()
    }

    /** True when Android already lets the app ignore battery optimisation. */
    fun isExemptFromBatteryOptimisation(context: Context): Boolean {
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

    /** Ask once only, so a rotation or a later launch does not reopen the system prompt. */
    fun askBatteryOptimisationOnce(context: Context) {
        if (isExemptFromBatteryOptimisation(context)) return
        if (SettingsDataStore.readBoolean(context, FILE, BATTERY_ASKED, false)) return
        SettingsDataStore.writeBoolean(context, FILE, BATTERY_ASKED, true)
        askBatteryOptimisation(context)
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
     *
     * [ask] launches the system prompt through the caller's activity result
     * launcher, so no deprecated permission callback is needed.
     */
    fun requestNotifications(activity: Activity, ask: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (notificationsAllowed(activity)) return
        // One ask only. A refusal is his answer, and the app does not ask again.
        if (SettingsDataStore.readBoolean(activity, FILE, ASKED, false)) return
        SettingsDataStore.writeBoolean(activity, FILE, ASKED, true)
        SessionLog.add(NOTIFICATIONS_ASK)
        runCatching { ask(Manifest.permission.POST_NOTIFICATIONS) }
    }

    /**
     * His answer to the notification prompt. A refusal writes one status-log line,
     * so the hidden notice is never a silent fault.
     */
    fun onNotificationAnswer(granted: Boolean) {
        if (!granted) SessionLog.add(NOTIFICATIONS_OFF)
    }
}
