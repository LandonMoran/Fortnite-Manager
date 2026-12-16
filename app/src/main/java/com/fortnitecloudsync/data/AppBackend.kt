package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.bridge.AuthBridge
import com.fortnitecloudsync.data.bridge.CloudBridge
import com.fortnitecloudsync.data.bridge.SettingsBridge
import com.fortnitecloudsync.data.model.FortniteSettingsDelta
import com.fortnitecloudsync.data.model.FortniteSettingsState
import com.fortnitecloudsync.locker.LockerBackup
import org.json.JSONObject
import java.io.File

/**
 * Everything the app needs from the game, from Epic and from cloud storage.
 *
 * This used to be a bridge into an embedded Python runtime. It now calls the Kotlin modules
 * `settings-core`, `epic-auth` and `cloudsync` directly. The answers keep the same shape the
 * screens already read, so no screen changed with the port.
 */
object AppBackend {

    /**
     * The settings catalogue reads two JSON files from a folder. They ship in the APK's assets,
     * which are not files, so copy them out once and point the catalogue at the copy.
     */
    fun prepare(context: android.content.Context) {
        // The sign-in store is built first, on its own. The settings copy below
        // can fail on a phone with no space or an old install; when it does, the
        // token store must still exist, or every signed-in screen would say
        // "Not signed in" while the sign-in itself looked finished.
        Session.configure(context)
        val folder = File(context.filesDir, "settings-data")
        if (!folder.isDirectory) folder.mkdirs()
        // Point the catalogue at the folder before the copy, so a failed copy
        // never leaves the desktop default path in place.
        SettingsBridge.configure(folder)
        try {
            for (name in listOf("client_settings_schema_4230.json", "client_settings_defaults.json")) {
                val target = File(folder, name)
                val fresh = context.assets.open("settings-data/$name").use { it.readBytes() }
                if (target.isFile && target.length() == fresh.size.toLong() &&
                    target.readBytes().contentEquals(fresh)
                ) continue
                // Validate the asset before it replaces the old copy, then write a
                // temp file and move it into place, so a full disk never leaves a
                // truncated schema or defaults file at the target name.
                JSONObject(String(fresh, Charsets.UTF_8))
                val temp = File(folder, "$name.tmp")
                temp.writeBytes(fresh)
                try {
                    java.nio.file.Files.move(
                        temp.toPath(),
                        target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                    java.nio.file.Files.move(
                        temp.toPath(),
                        target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                } finally {
                    if (temp.exists()) temp.delete()
                }
                // Read the copy back as JSON, so a bad copy is caught now.
                JSONObject(String(target.readBytes(), Charsets.UTF_8))
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The settings data could not be copied.",
                e.message ?: e::class.java.simpleName
            )
        }
        // The locker keeps a copy of the group before each write, so a failed
        // write never loses the slots he did not touch.
        LockerBackup.writer = { json ->
            runCatching { File(context.filesDir, "locker-backup.json").writeText(json) }
        }
    }

    fun clearSession() {
        AuthBridge.clearSession()
    }

    fun getAuthorizationUrl(): String = AuthBridge.authorizationUrl()

    // Returns the parsed authorization code, or null when the input simply did not contain one.
    fun extractCodeFromInput(input: String): String? = AuthBridge.extractCodeFromInput(input)

    fun exchangeCodeLogin(code: String): AuthResult {
        val json = JSONObject(AuthBridge.exchangeCodeLoginJson(code))
        return AuthResult(
            success = json.optBoolean("success"),
            message = json.optString("message"),
            accessToken = json.optString("access_token").takeIf { it.isNotBlank() },
            accountId = json.optString("account_id").takeIf { it.isNotBlank() },
            refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() },
            expiresInSeconds = json.optLong("expires_in", 0L),
            refreshExpiresInSeconds = json.optLong("refresh_expires_in", 0L)
        )
    }

    fun verifyToken(): Boolean = AuthBridge.verifyToken()

    /**
     * Put the saved session into the one sign-in object the token calls use, as Python's
     * single `AUTH` object does. Without this the verifier looks at a different, empty
     * session and can never confirm a token the app kept between launches.
     */
    fun restoreSession(accessToken: String?, accountId: String?, refreshToken: String?) {
        AuthBridge.restoreSession(accessToken, accountId, refreshToken)
    }

    /**
     * Where the token request writes its steps. The app reads that file while it waits,
     * because a call into a request that is still running could block too.
     */
    fun setSignInTracePath(path: String) {
        AuthBridge.setTokenTracePath(path)
    }

    fun listFiles(
        accessToken: String,
        accountId: String,
        filterRestricted: Boolean = true
    ): ListFilesResult {
        val json = JSONObject(CloudBridge.listFilesJson(accessToken, accountId, filterRestricted))
        val filesArray = json.optJSONArray("files")
        val files = if (filesArray != null) parseCloudFiles(filesArray) else emptyList()

        return ListFilesResult(
            success = json.optBoolean("success"),
            message = json.optString("message"),
            files = files,
            filteredCount = json.optInt("filtered_count", 0),
            failure = parseCloudFailure(json.optJSONObject("failure"))
        )
    }

    fun downloadFile(accessToken: String, accountId: String, uniqueFilename: String): ByteArray =
        CloudBridge.downloadFileBytes(accessToken, accountId, uniqueFilename)

    fun uploadFile(
        accessToken: String,
        accountId: String,
        uniqueFilename: String,
        fileData: ByteArray
    ): String = CloudBridge.uploadFileBytes(accessToken, accountId, uniqueFilename, fileData)

    fun deleteFile(accessToken: String, accountId: String, uniqueFilename: String): String =
        CloudBridge.deleteFile(accessToken, accountId, uniqueFilename)

    // Fortnite's own settings (ClientSettings.Sav), the FA11y settings editor.

    /** Start editing a settings file downloaded from cloud storage. */
    fun openFortniteSettings(data: ByteArray): FortniteSettingsState =
        parseSettingsState(JSONObject(SettingsBridge.openSettings(data)))

    /**
     * Set one setting: [settingId] is "<section>/<key>", [value] is the control's value.
     * The answer holds only the settings whose value changed.
     */
    fun applyFortniteSetting(settingId: String, value: String): FortniteSettingsDelta =
        parseSettingsDelta(JSONObject(SettingsBridge.applySetting(settingId, value)))

    /** Throw the draft away and start again from the file as it was downloaded. */
    fun discardFortniteSettings(): FortniteSettingsState =
        parseSettingsState(JSONObject(SettingsBridge.discardChanges()))

    fun fortniteSettingsState(): FortniteSettingsState =
        parseSettingsState(JSONObject(SettingsBridge.stateJson()))

    /** The edited file, ready to upload to Epic's cloud storage. */
    fun buildFortniteSettingsFile(): ByteArray = SettingsBridge.buildFile()

    fun hasFortniteSettings(): Boolean = SettingsBridge.hasSettings()

    fun closeFortniteSettings() {
        SettingsBridge.closeSettings()
    }

    // Epic sign-in, the same flow FA11y uses ------------------------------------------------

    /** Epic's sign-in page, and the page that answers with the authorization code. */
    fun signInStart(): EpicSignInUrls {
        val json = JSONObject(AuthBridge.startUrls())
        return EpicSignInUrls(
            loginUrl = json.text("login"),
            redirectUrl = json.text("redirect")
        )
    }

    /** One finished page: returns what the browser should do next. */
    fun readSignInPage(url: String, text: String, source: String): EpicSignInStep {
        val json = JSONObject(AuthBridge.readPage(url, text, source))
        return EpicSignInStep(
            action = json.text("action"),
            code = json.text("code").takeIf { it.isNotBlank() },
            url = json.text("url").takeIf { it.isNotBlank() },
            message = json.text("message").takeIf { it.isNotBlank() }
        )
    }

    fun resetSignIn() {
        AuthBridge.resetSignIn()
    }
}
