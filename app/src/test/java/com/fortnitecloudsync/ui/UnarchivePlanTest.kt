package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An unarchive press with no item id used to send an empty id and then say the
 * item was unarchived. It now refuses, with one true sentence.
 */
class UnarchivePlanTest {

    @Test
    fun an_item_with_no_id_is_refused() {
        val plan = unarchivePlan("", "Peely")
        assertTrue("a blank id is sent", plan is UnarchivePlan.Refuse)
        val sentence = (plan as UnarchivePlan.Refuse).sentence
        assertTrue("the sentence does not say why", sentence.contains("no item id"))
        assertTrue("the sentence names the item", sentence.contains("Peely"))
        assertTrue("the sentence claims success", !sentence.contains("is unarchived"))
    }

    @Test
    fun a_blank_id_that_is_only_spaces_is_refused_too() {
        assertTrue(unarchivePlan("   ", "Peely") is UnarchivePlan.Refuse)
    }

    @Test
    fun an_item_with_an_id_is_sent() {
        val plan = unarchivePlan("item-1", "Peely")
        assertTrue(plan is UnarchivePlan.Send)
        assertEquals(listOf("item-1"), (plan as UnarchivePlan.Send).ids)
    }

    @Test
    fun no_sentence_holds_a_code_or_a_file_name() {
        val sentence = (unarchivePlan("", "Peely") as UnarchivePlan.Refuse).sentence
        assertTrue("an underscore is read out", !sentence.contains("_"))
        assertTrue("a file name is read out", !sentence.contains(".kt"))
    }
}
