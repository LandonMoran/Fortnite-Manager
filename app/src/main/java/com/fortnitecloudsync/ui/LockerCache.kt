package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.LockerPresetLine
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.locker.LockerGroup
import java.io.File
import java.util.Locale

/**
 * What the last whole read of his locker left, so the tab opens at once.
 *
 * The three parts are the slot rows, the preset rows and the template ids of the
 * items he owns. Names are not stored: they come from the name map, so the file
 * stays small and a new name map fixes every row.
 */
internal data class CachedLocker(
    val slots: List<LockerSlotLine>,
    val presets: List<LockerPresetLine>,
    val itemIds: List<String>,
    /** The loadout group as last read, so an opened slot matches the cached rows. */
    val group: LockerGroup? = null
) {
    val isEmpty: Boolean
        get() = slots.isEmpty() && presets.isEmpty() && itemIds.isEmpty()
}

/**
 * The locker cache on disk, one file per Epic account.
 *
 * The key is his account id, so a second account never sees the first one's
 * items. Every write goes to a temporary file and is then renamed, so a read
 * never sees half a file. Nothing here is a reply: only template ids and the
 * words the screen already reads out.
 */
internal class LockerCache(private val dir: File?) {

    /** The cache for [account], or null when nothing is stored or it cannot be read. */
    fun read(account: String): CachedLocker? {
        val file = fileFor(account) ?: return null
        if (!file.isFile) return null
        val slots = mutableListOf<LockerSlotLine>()
        val presets = mutableListOf<LockerPresetLine>()
        val items = mutableListOf<String>()
        var group: LockerGroup? = null
        val ok = try {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val parts = line.split('\t')
                    when (parts.firstOrNull()) {
                        SLOT -> if (parts.size >= 4) {
                            slots += LockerSlotLine(parts[1], parts[2], parts[3])
                        } else if (parts.size >= 3) {
                            slots += LockerSlotLine(parts[1], parts[2], "nothing equipped")
                        }
                        PRESET -> if (parts.size >= 5) {
                            presets += LockerPresetLine(
                                index = parts[1].toIntOrNull() ?: presets.size,
                                name = parts[2],
                                key = parts[3],
                                group = parts[4]
                            )
                        }
                        ITEM -> parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { items += it }
                        GROUP -> if (parts.size >= 2) {
                            group = LockerGroup.parseAnswer(parts.drop(1).joinToString("\t"))
                        }
                    }
                }
            }
            true
        } catch (e: Exception) {
            SessionLog.add(
                "The locker cache could not be read.",
                e.message ?: e::class.java.simpleName
            )
            false
        }
        if (!ok) return null
        val cached = CachedLocker(slots, presets, items, group)
        return if (cached.isEmpty) null else cached
    }

    /** Keep a whole read. A file that cannot be written is logged, not spoken. */
    fun write(account: String, value: CachedLocker) {
        val file = fileFor(account) ?: return
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.bufferedWriter(Charsets.UTF_8).use { out ->
                for (slot in value.slots) {
                    out.write(listOf(SLOT, slot.key, slot.label, slot.equipped).joinToString("\t"))
                    out.write("\n")
                }
                value.group?.let { group ->
                    out.write(GROUP + "\t" + group.cacheSnapshot())
                    out.write("\n")
                }
                for (preset in value.presets) {
                    out.write(
                        listOf(PRESET, preset.index.toString(), preset.name, preset.key, preset.group)
                            .joinToString("\t")
                    )
                    out.write("\n")
                }
                for (id in value.itemIds) {
                    if (id.isBlank()) continue
                    out.write(ITEM + "\t" + id + "\n")
                }
            }
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) {
                    temp.delete()
                    SessionLog.add("The locker cache could not be replaced.")
                }
            }
        } catch (e: Exception) {
            SessionLog.add(
                "The locker cache could not be saved.",
                e.message ?: e::class.java.simpleName
            )
        }
    }

    /** Forget the cache for [account]. Nothing calls it yet; tests use it. */
    fun clear(account: String) {
        fileFor(account)?.delete()
    }

    private fun fileFor(account: String): File? {
        val root = dir ?: return null
        val key = account.trim().lowercase(Locale.US).filter { it.isLetterOrDigit() }
        if (key.isBlank()) return null
        return File(File(root, FOLDER), "$key.txt")
    }

    private companion object {
        const val FOLDER = "locker-cache"
        const val SLOT = "slot"
        const val PRESET = "preset"
        const val ITEM = "item"
        const val GROUP = "group"
    }
}
