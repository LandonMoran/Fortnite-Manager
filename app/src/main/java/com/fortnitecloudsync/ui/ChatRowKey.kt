package com.fortnitecloudsync.ui

/**
 * The key one chat row is drawn with.
 *
 * Epic does not promise a message id. Two identical messages with no id used to
 * make the same key twice, and the list then threw or drew one of them twice.
 * The row's own place in the list keeps the key unique, and a real id is used as
 * it stands so a row keeps its key across reads.
 */
internal fun chatRowKey(id: String, senderId: String, index: Int): String =
    id.takeIf { it.isNotBlank() } ?: "$senderId-$index"
