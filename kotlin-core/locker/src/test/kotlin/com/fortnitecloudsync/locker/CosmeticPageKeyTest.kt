package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The locker service answers an owned page with `cosmeticItems`. The app read
 * `items`, so every page parsed to nothing and the item list was empty.
 */
class CosmeticPageKeyTest {

    @Test
    fun anOwnedPageIsReadFromCosmeticItems() {
        val page = LockerCatalog.parsePage(
            """{"cosmeticItems":[{"templateId":"AthenaDance:eid_breakboy"}],"nextToken":"page-2"}"""
        )

        assertEquals(1, page.items.size)
        assertEquals("AthenaDance:eid_breakboy", page.items[0].templateId)
        assertEquals("page-2", page.nextToken)
    }

    @Test
    fun theOlderItemsKeyStillParses() {
        val page = LockerCatalog.parsePage(
            """{"items":[{"templateId":"AthenaCharacter:cid_001"}]}"""
        )

        assertEquals(1, page.items.size)
    }

    @Test
    fun aPageOfNothingIsEmptyAndHasNoNextToken() {
        val page = LockerCatalog.parsePage("""{"cosmeticItems":[]}""")

        assertEquals(0, page.items.size)
        assertEquals(null, page.nextToken)
    }
}
