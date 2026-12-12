package com.fortnitecloudsync.data.token

import android.content.Context
import org.json.JSONObject

/**
 * The real store: app-private shared preferences. Never in the repository, never
 * in a log, and never in a backup of the source tree.
 */
class SharedPreferencesTokenStore(context: Context) : TokenStore {

    private val prefs = context.applicationContext
        .getSharedPreferences("epic-session", Context.MODE_PRIVATE)

    override fun read(): SavedTokens? {
        val text = prefs.getString(KEY, null) ?: return null
        return try {
            val json = JSONObject(text)
            SavedTokens(
                accountId = json.optString("accountId").takeIf { it.isNotBlank() },
                epicAccessToken = json.optString("epicAccessToken").takeIf { it.isNotBlank() },
                epicRefreshToken = json.optString("epicRefreshToken").takeIf { it.isNotBlank() },
                epicExpiresAtMs = json.optLong("epicExpiresAtMs", 0L),
                epicRefreshExpiresAtMs = json.optLong("epicRefreshExpiresAtMs", 0L),
                easAccessToken = json.optString("easAccessToken").takeIf { it.isNotBlank() },
                easRefreshToken = json.optString("easRefreshToken").takeIf { it.isNotBlank() },
                easExpiresAtMs = json.optLong("easExpiresAtMs", 0L),
                androidAccessToken = json.optString("androidAccessToken").takeIf { it.isNotBlank() },
                androidRefreshToken = json.optString("androidRefreshToken").takeIf { it.isNotBlank() },
                androidExpiresAtMs = json.optLong("androidExpiresAtMs", 0L),
                androidRefreshExpiresAtMs = json.optLong("androidRefreshExpiresAtMs", 0L)
            )
        } catch (e: Exception) {
            null
        }
    }

    override fun write(tokens: SavedTokens) {
        val json = JSONObject()
            .put("accountId", tokens.accountId ?: "")
            .put("epicAccessToken", tokens.epicAccessToken ?: "")
            .put("epicRefreshToken", tokens.epicRefreshToken ?: "")
            .put("epicExpiresAtMs", tokens.epicExpiresAtMs)
            .put("epicRefreshExpiresAtMs", tokens.epicRefreshExpiresAtMs)
            .put("easAccessToken", tokens.easAccessToken ?: "")
            .put("easRefreshToken", tokens.easRefreshToken ?: "")
            .put("easExpiresAtMs", tokens.easExpiresAtMs)
            .put("androidAccessToken", tokens.androidAccessToken ?: "")
            .put("androidRefreshToken", tokens.androidRefreshToken ?: "")
            .put("androidExpiresAtMs", tokens.androidExpiresAtMs)
            .put("androidRefreshExpiresAtMs", tokens.androidRefreshExpiresAtMs)
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    private companion object {
        const val KEY = "tokens"
    }
}
