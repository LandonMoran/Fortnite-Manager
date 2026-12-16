package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerSlots
import com.fortnitecloudsync.locker.ProfileItem
import com.fortnitecloudsync.locker.ProfileVariant
import com.fortnitecloudsync.locker.itemFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for audit 8 locker findings 3, 4, 6 and 20. */
class Audit8LockerTest {

    private val skin = LockerSlots.byKey("skin")!!

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun duplicateTemplateIdsAreOneRowWithArchivedAnyAndStylesFromEveryRecord() {
        val first = ProfileItem(
            templateId = "AthenaCharacter:Character_LethalPoison",
            itemId = "guid-one",
            archived = false,
            variants = listOf(ProfileVariant("Material", "A", listOf("A", "B")))
        )
        val second = first.copy(
            itemId = "guid-two",
            archived = true,
            variants = listOf(ProfileVariant("Clothing", "X", listOf("X", "Y")))
        )
        val profile = mapOf("guid-one" to first, "guid-two" to second)

        val rows = lockerItemLines(
            skin,
            emptyList(),
            profile,
            ""
        )

        val row = rows.single()
        assertTrue("the row is archived when any guid is archived", row.archived)
        assertTrue("styles from every record are shown", row.hasStyles)
        assertTrue("the tap is archived", itemTap(row.templateId, profile.itemFor(row.templateId)).sentence.contains("It is archived."))
    }

    @Test
    fun singleUnarchiveSendsEveryArchivedGuidForTheTemplate() {
        val template = "AthenaCharacter:Character_LethalPoison"
        val profile = mapOf(
            "guid-one" to ProfileItem(template, "guid-one", true, emptyList()),
            "guid-two" to ProfileItem(template, "guid-two", false, emptyList()),
            "guid-three" to ProfileItem(template, "guid-three", true, emptyList())
        )

        val ids = archivedIdsFor(profile, template)

        assertEquals(listOf("guid-one", "guid-three"), ids)
        val plan = unarchivePlan(ids, "Charlotte-Sensei")
        assertTrue(plan is UnarchivePlan.Send)
        assertEquals(ids, (plan as UnarchivePlan.Send).ids)
        assertTrue(unarchivePlan(emptyList<String>(), "Charlotte-Sensei") is UnarchivePlan.Refuse)
    }

    @Test
    fun aStaleStyleOpenAndARefreshDuringAWriteAreGuarded() {
        val vm = source("ui/LockerViewModel.kt")
        assertTrue("style opens have no stale-screen token", vm.contains("styleOpenSeq"))
        assertTrue(
            "a stale style reply is still applied",
            vm.contains("if (openToken != styleOpenSeq || current.openKey != slotKey || current.row != row)")
        )
        assertTrue(
            "Refresh can start during a write",
            vm.contains("if (_state.value.busy || loading || _state.value.writeBusy) return")
        )
        assertTrue("a read that overlapped a write is not dropped", vm.contains("writeAtStart != writeEpoch"))
        assertTrue("a failed preset is dropped by its list index", !vm.contains("dropPreset(index)"))
        assertTrue("a failed preset is dropped by identity", vm.contains("dropPreset(preset)"))
        val screen = source("ui/LockerScreen.kt")
        assertTrue(
            "the Refresh button stays enabled during a write",
            screen.contains("enabled = !state.busy && !state.writeBusy")
        )
    }
}
