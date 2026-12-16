package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.data.ShopView
import com.fortnitecloudsync.data.ShopWording
import com.fortnitecloudsync.data.afterCatalogFailure
import com.fortnitecloudsync.shop.ShopOffer
import com.fortnitecloudsync.shop.ShopPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every tap of the Item shop tab, checked without a purchase.
 *
 * The shop is read-only here: the tests build the replies Epic sends and prove
 * what each tap draws or says. Nothing buys, nothing refunds, nothing equips.
 */
class ShopTapTest {

    private fun offer(
        id: String,
        name: String,
        price: Int?,
        items: List<String>
    ) = ShopOffer(
        offerId = id,
        devName = "[VIRTUAL]1 x $name for ${price ?: 0} MtxCurrency",
        offerType = "SingleItem",
        prices = if (price == null) {
            emptyList()
        } else {
            listOf(ShopPrice("MtxCurrency", price, price))
        },
        itemIds = items,
        categories = emptyList()
    )

    private val skin = "AthenaCharacter:CID_028_Athena_Commando_F"
    private val pickaxe = "AthenaPickaxe:Pickaxe_ID_001"
    private val backBling = "AthenaBackpack:BID_001"

    private val peely = offer("v2:/a", "Peely", 1200, listOf(skin))
    private val bundle = offer("v2:/b", "Frost Bundle", 2000, listOf(skin, pickaxe, backBling))
    private val noPrice = offer("v2:/c", "Mystery", null, listOf(skin))

    private val catalog = listOf(peely, bundle, noPrice)

    private fun line(id: String) = ShopLine(id, "Peely", "1,200 V-Bucks", 1200, false)

    @Test
    fun each_section_tab_draws_its_own_rows() {
        val daily = listOf(line("daily-1"), line("daily-2"))
        val featured = listOf(line("featured-1"))

        assertEquals(daily, ShopView.rows(daily, featured, ShopPart.DAILY, ""))
        assertEquals(featured, ShopView.rows(daily, featured, ShopPart.FEATURED, ""))
        // Purchases is the history, not an offer part, so it holds no offer row.
        assertTrue(ShopView.rows(daily, featured, ShopPart.PURCHASES, "").isEmpty())
    }

    @Test
    fun the_open_part_says_which_one_it_is() {
        assertEquals("Daily part of the item shop, selected", shopPartSentence(ShopPart.DAILY, true))
        assertEquals("Featured part of the item shop", shopPartSentence(ShopPart.FEATURED, false))
        assertEquals("Purchases part of the item shop", shopPartSentence(ShopPart.PURCHASES, false))
    }

    @Test
    fun an_offer_row_opens_a_full_entry() {
        val entry = ShopView.entry(catalog, "v2:/a", emptySet())
        assertNotNull("a known offer must open", entry)
        entry!!
        assertEquals("Peely", entry.name)
        assertEquals("1,200 V-Bucks", entry.priceText)
        assertEquals(1200, entry.price)
        assertEquals(listOf("a skin"), entry.itemKinds)
        assertEquals("The picture shows one item: a skin.", ShopView.pictureSentence(entry))
        assertEquals(
            "The shop sends no style choice for this offer, so one Buy takes it as it is.",
            ShopView.choiceSentence(entry)
        )
    }

    @Test
    fun a_bundle_entry_says_what_it_holds_and_that_one_buy_takes_it_all() {
        val entry = ShopView.entry(catalog, "v2:/b")!!
        assertEquals(3, entry.itemKinds.size)
        assertEquals(
            "The picture shows 3 items: a skin, a pickaxe and a back bling.",
            ShopView.pictureSentence(entry)
        )
        assertTrue(ShopView.choiceSentence(entry).startsWith("This is a bundle."))
        assertTrue(ShopView.choiceSentence(entry).contains("takes all 3 items"))
    }

    @Test
    fun an_offer_with_no_item_ids_says_the_picture_is_not_described() {
        val entry = ShopView.entry(listOf(offer("v2:/d", "Empty", 100, emptyList())), "v2:/d")!!
        assertEquals(
            "The shop did not say what this offer holds, so the picture is not described.",
            ShopView.pictureSentence(entry)
        )
    }

    @Test
    fun a_row_whose_offer_is_gone_says_one_sentence() {
        assertNull(ShopView.entry(catalog, "v2:/gone"))
        // The tap says why it opened nothing. It never returns silently.
        assertTrue(ShopWording.OFFER_GONE.endsWith("."))
        assertTrue(ShopWording.OFFER_GONE.contains("nothing opened"))
        assertFalse("no id in the sentence", ShopWording.OFFER_GONE.contains("v2:/"))
    }

    @Test
    fun a_buy_press_with_no_open_entry_says_one_sentence() {
        assertTrue(ShopWording.NO_OPEN_OFFER.contains("nothing was bought"))
        assertTrue(ShopWording.NO_OPEN_OFFER.endsWith("."))
    }

    @Test
    fun a_refund_question_whose_purchase_left_the_history_says_one_sentence() {
        assertTrue(ShopWording.STALE_REFUND.contains("nothing was refunded"))
        assertTrue(ShopWording.STALE_REFUND.endsWith("."))
    }

    @Test
    fun a_failed_part_read_says_it_failed_and_not_that_the_part_is_empty() {
        val failed = shopHeading(
            ShopUiState(loaded = false, busy = false, loadFailed = true)
        )
        assertEquals("Item shop. ${ShopWording.READ_FAILED}", failed)
        assertFalse("a failed read is not 0 offers", failed.contains("0 offers"))
        assertFalse("a failed read is not 'not read yet'", failed.contains("Not read yet"))
    }

    @Test
    fun a_failed_shop_refresh_clears_old_offers_and_the_open_offer() {
        val stale = ShopUiState(
            loaded = true,
            daily = listOf(ShopLine("daily-1", "Peely", "1,200 V-Bucks", 1200, false)),
            featured = listOf(ShopLine("featured-1", "Fishstick", "1,500 V-Bucks", 1500, false)),
            lines = listOf(ShopLine("daily-1", "Peely", "1,200 V-Bucks", 1200, false)),
            openOfferId = "daily-1",
            openName = "Peely",
            openPrice = 1200,
            openPriceText = "1,200 V-Bucks",
            askingBuy = true
        )

        val cleared = stale.afterCatalogFailure()

        assertTrue(cleared.daily.isEmpty())
        assertTrue(cleared.featured.isEmpty())
        assertTrue(cleared.lines.isEmpty())
        assertNull(cleared.openOfferId)
        assertFalse(cleared.loaded)
        assertTrue(cleared.loadFailed)
        assertFalse(cleared.askingBuy)
    }

    @Test
    fun the_buy_confirm_names_the_item_and_the_price_in_v_bucks() {
        val sentence = buySentence("Peely", "1,200 V-Bucks")
        assertEquals("Buy Peely for 1,200 V-Bucks. Asks you to confirm first.", sentence)
        assertTrue(sentence.contains("V-Bucks"))
    }

    @Test
    fun a_price_the_shop_did_not_send_cannot_be_bought_and_says_so() {
        val entry = ShopView.entry(catalog, "v2:/c")!!
        assertNull("no price means no buy", entry.price)
        assertEquals("The price is not known", entry.priceText)
        assertEquals(
            "Buy Mystery. The price is not known, so it cannot be bought.",
            buySentence("Mystery", "The price is not known", known = false)
        )
    }

    @Test
    fun the_refund_question_names_the_item() {
        assertEquals(
            "Refund Peely for 1,200 V-Bucks?",
            com.fortnitecloudsync.data.refundQuestion("Peely", "1,200 V-Bucks")
        )
    }

    @Test
    fun the_search_shortens_the_part_that_is_open() {
        val daily = listOf(
            ShopLine("d1", "Peely", "1,200 V-Bucks", 1200, false),
            ShopLine("d2", "Fishstick", "1,500 V-Bucks", 1500, false)
        )
        val found = ShopView.rows(daily, emptyList(), ShopPart.DAILY, "fish")
        assertEquals(listOf("d2"), found.map { it.offerId })
        assertTrue(ShopView.rows(daily, emptyList(), ShopPart.DAILY, "zzz").isEmpty())
    }
}
