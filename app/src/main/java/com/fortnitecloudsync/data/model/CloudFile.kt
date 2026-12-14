package com.fortnitecloudsync.data.model

data class CloudFile(
    val uniqueFilename: String,
    val length: Long,
    val lastModified: String?,
    /** The SHA-1 Epic lists for the file, or null when the listing did not carry one. */
    val hash: String? = null
)
