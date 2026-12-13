package com.fortnitecloudsync.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.fortnitecloudsync.MainActivity
import com.fortnitecloudsync.R
import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.FetchPartyState
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The one thing that keeps the Epic link up while the app is not in front.
 *
 * Without a service the app only had single reads: the party, the presence and
 * the chat were one call each, so the moment he moved away from the app there was
 * nothing holding the link and everything looked dead.
 *
 * This service runs in the foreground, with a notification he can see, and asks
 * Epic about his party on a heartbeat. Each answer:
 *
 * * updates the connection line, which is only "connected" after a real answer;
 * * writes the party to [PartyLink] for the Party tab;
 * * writes one log line with the step, the status and Epic's own error code.
 *
 * A failed heartbeat waits before the next try, and the wait grows: five seconds,
 * ten, twenty, and so on up to two minutes. That is the reconnect, with backoff,
 * and it never spins.
 *
 * It stops when he signs out, and it stops itself when there is no saved sign-in.
 */
class PartyLinkService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        SessionLog.add("Connection service started.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The notification is raised before any work, as Android 14 and 15 require.
        startInForeground()
        if (loop?.isActive != true) loop = scope.launch { keepAlive() }
        // A killed service comes back, because the link is the point of the app.
        return START_STICKY
    }

    override fun onDestroy() {
        loop?.cancel()
        scope.cancel()
        SessionLog.add("Connection service stopped.")
        super.onDestroy()
    }

    /** One heartbeat, then a wait. A failure waits longer each time. */
    private suspend fun keepAlive() {
        var waitMs = FIRST_WAIT_MS
        while (scope.isActive) {
            val answered = withContext(Dispatchers.IO) { heartbeat() }
            if (answered) {
                waitMs = FIRST_WAIT_MS
                delay(HEARTBEAT_MS)
            } else {
                delay(waitMs)
                waitMs = (waitMs * 2).coerceAtMost(MAX_WAIT_MS)
            }
        }
    }

    /**
     * Ask Epic about the party once. True means a real answer arrived.
     *
     * The token call renews by itself when it must, so a heartbeat also keeps the
     * session warm: the refresh token first, the saved device key when that fails.
     */
    private fun heartbeat(): Boolean {
        if (!Session.hasSignIn()) {
            // Signed out: there is nothing to keep, so the service ends itself.
            ConnectionLine.notConnected()
            PartyLink.clear()
            stopSelf()
            return false
        }
        val account = Session.accountId()
        if (account.isNullOrBlank()) {
            ConnectionLine.notConnected()
            SessionLog.add("Connection: the saved sign-in has no account id, so no call was made.")
            return false
        }
        val token = Session.partyToken()
        if (token.isNullOrBlank()) {
            ConnectionLine.notConnected()
            val sentence = Session.partyFailureSentence()
            if (!sentence.isNullOrBlank()) PartyLink.fail(sentence)
            SessionLog.add("Connection: the party token did not arrive, so the party was not read.")
            return false
        }
        val api = EosPartyApi(
            transport = UrlConnectionTransport(),
            accessToken = { token },
            selfAccountId = account,
            renewToken = { Session.renewPartyToken() },
            log = { line -> SessionLog.add(line) }
        )
        return try {
            val state = FetchPartyState(api).state()
            PartyLink.publish(state)
            ConnectionLine.connected()
            true
        } catch (e: PartyException) {
            ConnectionLine.notConnected()
            PartyLink.fail(e.speakable)
            SessionLog.add("Connection: the party did not answer.", e.logLine)
            false
        } catch (e: Exception) {
            ConnectionLine.notConnected()
            PartyLink.fail(PartyException.PARTY_UNAVAILABLE)
            SessionLog.add(
                "Connection: the party did not answer.",
                e.message ?: e::class.java.simpleName
            )
            false
        }
    }

    /** Raise the visible, ongoing notification. */
    private fun startInForeground() {
        val notification = buildNotification(ConnectionLine.sentence())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(line: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Fortnite Manager")
            .setContentText(line)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "party-link"

        /** A heartbeat every half minute: often enough to notice, cheap on the battery. */
        const val HEARTBEAT_MS = 30_000L

        /** The first wait after a failed heartbeat. */
        const val FIRST_WAIT_MS = 5_000L

        /** The longest wait between tries. Never a tight loop. */
        const val MAX_WAIT_MS = 120_000L

        private const val NOTIFICATION_ID = 4_102

        /** The channel is made once; a second call is harmless. */
        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Epic connection",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description =
                "Keeps your party, your friends and your chat connected while the app is away."
            manager.createNotificationChannel(channel)
        }
    }
}
