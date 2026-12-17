package com.fortnitecloudsync.presence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plain strings that happen to start with a type letter are kept as they are. */
class Audit14PresenceTest {

    @Test
    fun plain_strings_with_type_letters_are_not_corrupted() {
        assertEquals("solo", PresenceUpdate.typedValue("solo"))
        assertEquals("solo", PresenceUpdate.typedText("solo"))
        assertEquals("in lobby", PresenceUpdate.typedText("in lobby"))
        assertEquals("battle", PresenceUpdate.typedText("battle"))
        assertEquals("match", PresenceUpdate.typedText("match"))
        assertEquals("{plain", PresenceUpdate.typedText("{plain"))
        assertEquals("[plain", PresenceUpdate.typedText("[plain"))
        assertNull(PresenceUpdate.typedInt("in lobby"))
        assertNull(PresenceUpdate.typedBool("battle"))
    }

    @Test
    fun known_typed_prefixes_are_still_read() {
        assertEquals("49", PresenceUpdate.typedValue("s49"))
        assertEquals("49", PresenceUpdate.typedValue("i49"))
        assertEquals("true", PresenceUpdate.typedValue("btrue"))
        assertEquals("false", PresenceUpdate.typedValue("bfalse"))
        assertEquals("AthenaGameWithPlayers", PresenceUpdate.typedText("sAthenaGameWithPlayers"))
        assertEquals(49, PresenceUpdate.typedInt("s49"))
        assertEquals(49, PresenceUpdate.typedInt("i49"))
        assertEquals(true, PresenceUpdate.typedBool("btrue"))
        assertNull(PresenceUpdate.typedValue("""m{"a":1}"""))
        assertNull(PresenceUpdate.typedText("""m{"a":1}"""))
    }
}
