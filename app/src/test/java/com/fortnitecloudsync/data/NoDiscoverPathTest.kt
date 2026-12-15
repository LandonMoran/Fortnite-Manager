package com.fortnitecloudsync.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Nothing in the app reads a Discover panel or a Creative island code any more. */
class NoDiscoverPathTest {

    @Test
    fun app_main_reads_no_discover_panel_and_no_creative_island_code() {
        val root = File("src/main/java")
        require(root.isDirectory) { "the app sources are not where the test expects them" }
        val banned = listOf(
            "DiscoverPanel",
            "DiscoverList",
            "DiscoverRow",
            "Creative",
            "island code",
            "islandCode",
            "IslandCode",
            "isIsland",
            "whole freaking"
        )
        val found = root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .flatMap { file ->
                val text = file.readText()
                banned.filter { text.contains(it) }.map { "${file.name}: $it" }
            }
            .toList()
        assertTrue("still in src/main: $found", found.isEmpty())
    }
}
