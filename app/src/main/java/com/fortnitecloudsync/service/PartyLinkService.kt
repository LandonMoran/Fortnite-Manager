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
import android.os.PowerManager
import com.fortnitecloudsync.MainActivity
import com.fortnitecloudsync.R
import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.PresenceController
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.SettingsDataStore
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.LegacyPartyRead
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
 * Epic about his party on a heartbeat. The heartbeat is [PartyLinkSession]: one
 * loop, 15 seconds with the screen open and 60 seconds without it, and a growing
 * wait after a failure. Each answer:
 *
 * * updates the connection line, which is only "connected" after a real answer;
 * * writes the party to [PartyLink] for the Party tab;
 * * writes one log line with the step, the status and Epic's own error code;
 * * pushes the new sentence to the notification shade.
 *
 * The notification is updated after every read and every failure. It used to be
 * built once, so away from the app it kept saying "Connected" after the link
 * failed.
 *
 * It stops when he signs out, when he turns the switch off in Settings, and when
 * there is no saved sign-in.
 */
class PartyLinkService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var session: PartyLinkSession

    /** True once the one notification has been raised. */
    @Volatile
    private var inForeground = false

    /** True once the service is stopping, so a late read cannot post a notice again. */
    @Volatile
    private var stopped = false

    /** The sentence the one notification carries now. */
    @Volatile
    private var noticeWord: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        stopped = false
        // Android can restart this START_STICKY service in a new process without
        // the Activity, so configure the saved sign-in here too.
        Session.configure(applicationContext)
        createChannel(this)
        session = PartyLinkSession(
            read = { readLink() },
            notice = { text -> showNotice(text) },
            screenOn = { isScreenOn() },
            log = { plain, detail -> SessionLog.add(plain, detail) }
        )
        SessionLog.add("Connection service started.")
        if (!LinkService.notificationsAllowed(this)) {
            SessionLog.add(LinkService.NOTIFICATIONS_OFF)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scope.launch {
            // Reading the saved switch runs off the main thread. The saved value is
            // loaded before the service starts its loop.
            if (!linkEnabled()) {
                // The switch is off, so nothing may keep reading.
                SessionLog.add("Party link is off in Settings, so the service stopped.")
                stopAndClear()
                return@launch
            }
            withContext(Dispatchers.Main.immediate) {
                // One notification, raised once and re-posted in place when its words
                // change. A second start never raises a second notice.
                if (!inForeground) {
                    startInForeground()
                    if (!inForeground) return@withContext
                }
                if (intent?.action == ACTION_RESUME && session.running()) {
                    // The app came back: read at once, so a dead session is rebuilt.
                    scope.launch { session.resume() }
                } else {
                    // A second start reuses the one loop and starts nothing.
                    session.start(scope)
                }
            }
        }
        // A killed service comes back, because the link is the point of the app.
        return START_STICKY
    }

     /**
     * Android 15 caps a dataSync foreground service at 6 hours in 24. The link
     * stops the same way as any other end, and says one plain line.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout()
        super.onTimeout(startId, fgsType)
    }

    override fun onTimeout(startId: Int) {
        handleTimeout()
        super.onTimeout(startId)
    }

    private fun handleTimeout() {
        val line = LinkNotice.TIMEOUT
        SessionLog.add(line)
        PartyLink.fail(line)
        ConnectionLine.notConnected()
        showTimeoutNotice(line)
        stopAndClear()
    }

    override fun onDestroy() {
        stopped = true
        session.stop()
        scope.cancel()
        // The notice never outlives the service that raised it.
        val cancelled = runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                ?.cancel(NOTIFICATION_ID)
        }
        cancelled.onFailure { error ->
            SessionLog.add(
                "The connection notice could not be removed.",
                error.message ?: error::class.java.simpleName
            )
        }
        inForeground = false
        noticeWord = null
        PartyLink.clear()
        ConnectionLine.notConnected()
        SessionLog.add("Connection service stopped.")
        super.onDestroy()
    }

    /** True when the switch in Settings is on. */
    private suspend fun linkEnabled(): Boolean = withContext(Dispatchers.IO) {
        SettingsDataStore.preload(applicationContext)
        DataStoreAppSettingsStore(applicationContext).read().partyLinkOn
    }

    /** The screen is on, so the fast interval applies. */
    private fun isScreenOn(): Boolean {
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return power.isInteractive
    }

    /**
     * Ask Epic about the party once. The token call renews by itself when it must,
     * so a heartbeat also keeps the session warm.
     *
     * With the screen off, a partial wake lock is held for the read, so a renewal
     * is not cut off when the phone sleeps. It is released at once.
     */
    private suspend fun readLink(): LinkRead = withContext(Dispatchers.IO) {
        val lock = if (isScreenOn()) null else acquireWakeLock()
        try {
            if (!Session.hasSignIn()) {
                // Signed out: there is nothing to keep, so the service ends itself.
                stopAndClear()
                return@withContext LinkRead.Failed(
                    "You are signed out, so the party link stopped.",
                    "no saved sign-in"
                )
            }
            val account = Session.accountId()
            if (account.isNullOrBlank()) {
                return@withContext LinkRead.Failed(
                    "The saved sign-in has no account id, so no call was made.",
                    "no account id"
                )
            }
            val token = Session.launchToken()
            if (token.isNullOrBlank()) {
                val sentence = Session.launchFailureSentence()
                    ?: "The Epic sign-in token did not arrive, so the party was not read."
                return@withContext LinkRead.Failed(sentence, "the Epic token did not arrive")
            }
            val reader = LegacyPartyRead(
                transport = UrlConnectionTransport(),
                accessToken = { token },
                selfAccountId = account,
                log = { line -> SessionLog.add(line) },
                renewToken = { Session.freshEpicToken() }
            )
            try {
                val state = reader.state()
                // One presence read per heartbeat, on its own thread, so the count
                // is fresh away from the app. It is guarded, so it never stacks.
                PresenceController.refresh()
                LinkRead.Party(state)
            } catch (e: PartyException) {
                LinkRead.Failed(e.speakable, e.logLine)
            } catch (e: Exception) {
                LinkRead.Failed(
                    PartyException.PARTY_UNAVAILABLE,
                    e.message ?: e::class.java.simpleName
                )
            }
        } finally {
            releaseWakeLock(lock)
        }
    }

    private fun acquireWakeLock(): PowerManager.WakeLock? {
        val held = runCatching {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_MS)
            }
        }
        held.onFailure { error ->
            SessionLog.add(
                "The wake lock for the party link could not be taken.",
                error.message ?: error::class.java.simpleName
            )
        }
        return held.getOrNull()
    }

    private fun releaseWakeLock(lock: PowerManager.WakeLock?) {
        if (lock == null) return
        val released = runCatching { if (lock.isHeld) lock.release() }
        released.onFailure { error ->
            SessionLog.add(
                "The wake lock for the party link could not be released.",
                error.message ?: error::class.java.simpleName
            )
        }
    }

    /**
     * Raise the one visible, ongoing notification.
     *
     * The type is `dataSync` and the manifest declares the same type and the same
     * two permissions, so the system accepts the call.
     */
    private fun startInForeground() {
        // Before the first read the shade says the party is being read, never
        // that there is no party.
        val word = LinkNotice.current(PartyLink.party.value, PartyLink.failure.value)
        val notification = buildNotification(word)
        val raised = runCatching {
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
        if (raised.isFailure) {
            val reason = raised.exceptionOrNull()?.message ?: "the system refused it"
            SessionLog.add("The connection service did not start in the foreground.", reason)
            // No notice was raised, so there is none to remove before the stop.
            stopSelf()
        } else {
            stopped = false
            inForeground = true
            noticeWord = word
            // A new link clears the old timeout notice, which is no longer true.
            runCatching {
                (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                    ?.cancel(TIMEOUT_NOTIFICATION_ID)
            }
        }
    }

    /**
     * Take the notice out of the shade, then stop.
     *
     * A service that stops while its notice stands leaves an old sentence in the
     * shade, so the notice goes first and `stopSelf` comes last.
     */
    private fun stopAndClear() {
        stopped = true
        session.stop()
        val cancelled = runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                ?.cancel(NOTIFICATION_ID)
        }
        cancelled.onFailure { error ->
            SessionLog.add(
                "The connection notice could not be removed.",
                error.message ?: error::class.java.simpleName
            )
        }
        inForeground = false
        noticeWord = null
        PartyLink.clear()
        ConnectionLine.notConnected()
        stopSelf()
    }

    /**
     * Push the new sentence to the shade.
     *
     * This is called after every read and every failure, so the notice never
     * stands as an old answer. A refused notification permission is not an error:
     * the line about it is already in the log.
     */
    private fun showNotice(text: String) {
        // A stopped service must never post a notice again, even when a read that
        // was already in flight returns after stopAndClear().
        if (stopped || !inForeground) return
        // The same notice is re-posted only when its words change, so the shade is
        // never given a second notice for one link state.
        if (text == noticeWord) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(text)) }
            .onSuccess { noticeWord = text }
            .onFailure { error ->
                SessionLog.add(
                    "The connection notice could not be updated.",
                    error.message ?: error::class.java.simpleName
                )
            }
    }

    /**
     * Show the Android 15 timeout sentence in its own notice. The service is about
     * to stop and cancel its ongoing notice, so this one is not ongoing and uses a
     * separate id to stay in the shade after the stop.
     */
    private fun showTimeoutNotice(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        runCatching { manager.notify(TIMEOUT_NOTIFICATION_ID, buildNotification(text, ongoing = false)) }
            .onFailure { error ->
                SessionLog.add(
                    "The timeout notice could not be shown.",
                    error.message ?: error::class.java.simpleName
                )
            }
    }

    private fun buildNotification(line: String, ongoing: Boolean = true): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
        return builder
            .setContentTitle("Fortnite Manager")
            .setContentText(line)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "party-link"

        /** The app came back to the front: rebuild a dead session. */
        const val ACTION_RESUME = "com.fortnitecloudsync.action.PARTY_LINK_RESUME"

        private const val NOTIFICATION_ID = 4_102

        /** The Android 15 timeout notice, kept apart so stopping the service keeps it. */
        private const val TIMEOUT_NOTIFICATION_ID = 4_103

        /** The wake lock is held for one read, never longer. */
        private const val WAKE_LOCK_MS = 30_000L

        private const val WAKE_LOCK_TAG = "FortniteManager:party-link"

        /** The channel is made once; a second call is harmless. */
        fun createChannel(context: Context) {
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
