package com.fortnitecloudsync.data

import java.io.File

/**
 * The mode names from the last live links read, kept on the phone.
 *
 * The live names live in memory only, so after a restart the party line could
 * not name its playlist code until the Mode tab was opened once. The party mode
 * was then said as not known, and the app refused to move the party or change
 * its mode. The names are written here when a read succeeds, and read back at
 * start, so the party mode is known straight away.
 *
 * This file never holds a token or an account id: one line per code and its
 * name, nothing else.
 */
internal object ModeNameCache {

    private var file: File? = null

    fun attach(path: File) {
        file = path
    }

    fun save(names: Map<String, String>) {
        val target = file ?: return
        try {
            target.writeText(names.entries.joinToString("\n") { "${it.key}\t${it.value}" }, Charsets.UTF_8)
        } catch (e: Exception) {
            StatusLog.detail("mode names not saved: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    fun load(): Map<String, String> {
        val source = file ?: return emptyMap()
        return try {
            if (!source.isFile) return emptyMap()
            source.readLines(Charsets.UTF_8).mapNotNull { line ->
                val cut = line.indexOf('\t')
                if (cut <= 0) return@mapNotNull null
                val code = line.substring(0, cut).trim()
                val name = line.substring(cut + 1).trim()
                if (code.isEmpty() || name.isEmpty()) null else code to name
            }.toMap()
        } catch (e: Exception) {
            StatusLog.detail("mode names not read: " + (e.message ?: e.javaClass.simpleName))
            emptyMap()
        }
    }

    /** Forget the file. Tests call this; the app never needs to. */
    fun reset() {
        file = null
    }
}
