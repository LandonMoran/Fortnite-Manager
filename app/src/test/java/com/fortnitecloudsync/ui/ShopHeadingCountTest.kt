package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The shop heading used to count the daily offers and the featured offers
 * together, while the list under it held one part only. The heading now counts
 * the rows he can reach.
 */
class ShopHeadingCountTest {

    private fun line(id: String) = ShopLine(id, "Peely", "1,200 V-Bucks", 1200, false)

    private fun state(daily: Int, featured: Int, lines: Int, part: ShopPart = ShopPart.DAILY) =
        ShopUiState(
            loaded = true,
            part = part,
            daily = List(daily) { line("daily-$it") },
            featured = List(featured) { line("featured-$it") },
            lines = List(lines) { line("line-$it") }
        )

    @Test
    fun the_heading_counts_the_list_not_every_part() {
        assertEquals(
            "Item shop. Daily, 3 offers from your Epic account.",
            shopHeading(state(daily = 3, featured = 5, lines = 3))
        )
    }

    @Test
    fun the_heading_never_promises_more_offers_than_the_list_holds() {
        val heading = shopHeading(state(daily = 3, featured = 5, lines = 3))
        assertFalse("the heading counts both parts", heading.contains("8"))
    }

    @Test
    fun the_heading_follows_a_search() {
        assertEquals(
            "Item shop. Featured, 1 offer from your Epic account.",
            shopHeading(state(daily = 3, featured = 5, lines = 1, part = ShopPart.FEATURED))
        )
    }

    @Test
    fun the_purchases_part_does_not_count_offers() {
        val heading = shopHeading(state(daily = 3, featured = 5, lines = 0, part = ShopPart.PURCHASES))
        assertEquals("Item shop. Purchases.", heading)
    }
}
