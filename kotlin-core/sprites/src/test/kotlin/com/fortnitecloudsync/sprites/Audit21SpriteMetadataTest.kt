package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 21 item 13: present metadata that is not an object fails the sparse read. */
class Audit21SpriteMetadataTest {

    private fun module(extra: String): String =
        """{"inventory":[{"moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07","counts":{"Nox":1},$extra}]}"""

    @Test
    fun a_malformed_entitlement_metadata_fails_the_read() {
        assertNull(SpriteInventoryParser.parse(module(""""entitlementMetadata":123""")))
        assertNull(SpriteInventoryParser.parse(module(""""entitlementMetadata":"not json"""")))
        assertNull(SpriteInventoryParser.parse(module(""""entitlementMetadata":[]""")))
    }

    @Test
    fun a_malformed_module_metadata_fails_the_read() {
        assertNull(SpriteInventoryParser.parse(module(""""metadata":123""")))
        assertNull(SpriteInventoryParser.parse(module(""""metadata":"not json"""")))
        assertNull(SpriteInventoryParser.parse(module(""""metadata":[]""")))
    }

    @Test
    fun object_and_json_string_metadata_still_parse() {
        val asString = SpriteInventoryParser.parse(
            module(""""entitlementMetadata":"{}","metadata":"{}"""")
        )!!
        assertEquals(1, asString.sprites.size)
        val asObject = SpriteInventoryParser.parse(
            module(""""entitlementMetadata":{},"metadata":{"StarterRelic":"Nox"}""")
        )!!
        assertEquals("Nox", asObject.starterKey)
    }
}
