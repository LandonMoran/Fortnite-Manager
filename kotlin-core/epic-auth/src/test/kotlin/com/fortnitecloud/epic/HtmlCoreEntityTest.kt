package com.fortnitecloud.epic

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Epic's page is unescaped even when the entity table files are not in the APK.
 *
 * 1.0.59: the two table files are jar resources, and a jar resource can arrive
 * empty inside an APK. With an empty table `&quot;` stayed as it was, Epic's JSON
 * was never found, and the sign-in said the page could not be read.
 */
class HtmlCoreEntityTest {

    @AfterEach
    fun restore() {
        Html.useCoreEntitiesOnlyForTest(false)
    }

    @Test
    fun a_quoted_json_page_is_read_with_no_table_files_at_all() {
        Html.useCoreEntitiesOnlyForTest(true)
        val page = "{&quot;code&quot;:&quot;abc123&quot;}"
        assertEquals("""{"code":"abc123"}""", Html.unescape(page))
    }

    @Test
    fun the_core_entities_are_always_present() {
        Html.useCoreEntitiesOnlyForTest(true)
        assertEquals("\"", Html.unescape("&quot;"))
        assertEquals("&", Html.unescape("&amp;"))
        assertEquals("<", Html.unescape("&lt;"))
        assertEquals(">", Html.unescape("&gt;"))
        assertEquals("'", Html.unescape("&apos;"))
        assertEquals("\u00A0", Html.unescape("&nbsp;"))
    }

    @Test
    fun the_big_table_is_used_when_it_is_there() {
        Html.useCoreEntitiesOnlyForTest(false)
        // An entity that only the generated table knows.
        assertTrue(
            "the generated table did not load in a plain test run",
            Html.unescape("&eacute;") != "&eacute;"
        )
    }
}
