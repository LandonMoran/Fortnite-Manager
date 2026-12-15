package com.fortnitecloudsync.data

import com.fortnitecloud.cloudsync.EpicCloudFailure
import com.fortnitecloudsync.data.model.CloudFile

data class AuthResult(
    val success: Boolean,
    val message: String,
    val accessToken: String?,
    val accountId: String?,
    val refreshToken: String?,
    val expiresInSeconds: Long = 0L,
    val refreshExpiresInSeconds: Long = 0L
)

data class ListFilesResult(
    val success: Boolean,
    val message: String,
    val files: List<CloudFile>,
    val filteredCount: Int,
    /** The HTTP failure details, when the list call failed, for the save log. */
    val failure: EpicCloudFailure? = null
)

/** Where Epic's sign-in starts, and the page that answers with the authorization code. */
data class EpicSignInUrls(
    val loginUrl: String,
    val redirectUrl: String
)

/** One finished sign-in page, and what the browser should do next. */
data class EpicSignInStep(
    val action: String,
    val code: String?,
    val url: String?,
    val message: String?
)
