package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 23 items 6 and 15: present null metadata and non-whole or out-of-range numbers. */
class Audit23SpriteInventoryTest {

    private val moduleId = "70329e8f-f377-4a73-90cf-76b7ace87a07"

    private fun module(extra: String, counts: String = """{"Nox":1}"""): String {
        val rest = if (extra.isBlank()) "" else ",$extra"
        return """{"inventory":[{"moduleId":"$moduleId","counts":$counts$rest}]}"""
    }

    @Test
    fun present_null_metadata_fails_the_read() {
        assertNull("present null entitlementMetadata", SpriteInventoryParser.parse(module(""""entitlementMetadata":null""")))
        assertNull("present null metadata", SpriteInventoryParser.parse(module(""""entitlementMetadata":{},"metadata":null""")))
    }

    @Test
    fun counts_must_be_whole_numbers_in_int_range_without_strings() {
        assertNull(SpriteInventoryParser.parse(module("", """{"Nox":1.5}""")))
        assertNull(SpriteInventoryParser.parse(module("", """{"Nox":4294967296}""")))
        assertNull(SpriteInventoryParser.parse(module("", """{"Nox":"1"}""")))
        assertNull(SpriteInventoryParser.parse(module("", """{"Currency_ExtractionPoints":12.5}""")))
        val ok = SpriteInventoryParser.parse(module("", """{"Nox":2,"Currency_ExtractionPoints":12}"""))!!
        assertEquals(listOf("Nox"), ok.sprites.map { it.key })
        assertEquals(12, ok.dust)
    }

    @Test
    fun catalogue_dex_number_rejects_fractions_and_overflow() {
        val fractional = SpriteCatalog.parse(
            """{"data":[{"name":"Water","id":"Water","dexNumber":1.5}]}"""
        )!!
        assertNull(fractional.sprite("Water")!!.dexNumber)
        val overflow = SpriteCatalog.parse(
            """{"data":[{"name":"Water","id":"Water","dexNumber":4294967296}]}"""
        )!!
        assertNull(overflow.sprite("Water")!!.dexNumber)
        val whole = SpriteCatalog.parse(
            """{"data":[{"name":"Water","id":"Water","dexNumber":3}]}"""
        )!!
        assertEquals(3, whole.sprite("Water")!!.dexNumber)
    }
}
