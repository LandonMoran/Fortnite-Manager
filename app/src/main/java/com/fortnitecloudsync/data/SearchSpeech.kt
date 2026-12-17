package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult

/**
 * The one line said for a search result, chosen by the App setting.
 *
 * `name only` says just the title, for someone who knows the modes. The full
 * form adds the team size and how many play now.
 */
object SearchSpeech {

    fun text(result: ModeResult, detail: ResultDetail): String = when (detail) {
        ResultDetail.NAME_ONLY -> result.title.ifBlank { "Unnamed mode" }
        // The full form adds the team size and how many play now. The link type
        // is not said: it is a code such as `BR:Playlist`, not words a person reads.
        ResultDetail.FULL -> result.speakable
    }

    /** What the list shows: at most the chosen page size. */
    fun page(results: List<ModeResult>, size: Int): List<ModeResult> =
        if (size <= 0) results else results.take(size)

    /** "Showing 5 of 12 matches.", or nothing when all of them fit. */
    fun pageNote(shown: Int, total: Int): String =
        if (shown >= total) "" else "Showing $shown of $total matches."
}
