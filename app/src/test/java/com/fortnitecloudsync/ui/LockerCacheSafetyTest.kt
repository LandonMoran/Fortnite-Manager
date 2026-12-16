package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SessionLog
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A damaged or unwritable locker cache must not crash the Locker screen. */
class LockerCacheSafetyTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val fakeAccount = "00000000000000000000000000000000"

    @Before
    fun setUp() {
        SessionLog.clear()
    }

    @After
    fun tearDown() {
        SessionLog.clear()
    }

    @Test
    fun malformed_cache_lines_are_ignored_without_throwing() {
        val root = folder.newFolder("files")
        val cache = LockerCache(root)
        val dir = File(root, "locker-cache")
        assertTrue(dir.mkdirs())
        File(dir, "$fakeAccount.txt").writeText(
            "slot\tskin\tSkin\n" +
                "preset\tnot-a-number\tMain\tpreset-0-0\tCharacter\n" +
                "item\t\n" +
                "garbage line\n",
            Charsets.UTF_8
        )

        val value = cache.read(fakeAccount)
        assertTrue("a valid preset row was dropped", value != null && value.presets.size == 1)
        assertTrue("a blank item id was kept", value!!.itemIds.isEmpty())
        assertTrue("no slot row was kept with safe defaults", value.slots.size == 1)
        assertTrue("the slot row has no label", value.slots.first().label.isNotBlank())
    }

    @Test
    fun a_cache_write_that_cannot_happen_is_logged_not_thrown() {
        val root = folder.newFolder("bad-root")
        // A plain file where the cache folder belongs makes the write fail.
        File(root, "locker-cache").writeText("not a folder")
        val cache = LockerCache(root)

        cache.write(fakeAccount, CachedLocker(emptyList(), emptyList(), listOf("AthenaCharacter:X")))

        val lines = SessionLog.all().map { it.substringAfter("] ") }
        assertTrue(
            "the failed cache write was silent: $lines",
            lines.any { it.startsWith("The locker cache could not be saved.") }
        )
        assertNull(cache.read(fakeAccount))
        assertFalse(
            "the bad path became a file",
            File(File(root, "locker-cache"), "$fakeAccount.txt").isFile
        )
    }
}
