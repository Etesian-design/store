package com.bompotis.etesian.store

import com.bompotis.etesian.store.data.Category
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.data.RepoIndex
import com.bompotis.etesian.store.data.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoIndexTest {
    private fun app(pkg: String, name: String, summary: String = "", cats: List<String> = emptyList(), updated: Long = 0) =
        FdroidApp(pkg, name, summary, "", null, null, null, null, cats, emptyList(), 0, updated,
            Version("1", 1, "/a.apk", "", 0, 31, emptyList(), emptyList(), 0))

    private val index = RepoIndex(
        1,
        listOf(
            app("org.a.maps", "Maps", "Offline maps", listOf("Navigation"), 3),
            app("org.b.mapsplus", "Maps Plus", "More maps", listOf("Navigation"), 5),
            app("org.c.notes", "Notes", "Notes with maps of ideas", listOf("Writing"), 4),
            app("org.maps.tool", "Compass", "Finds north", listOf("Unlisted"), 1),
        ).associateBy { it.packageName },
        listOf(Category("Navigation", "Navigation"), Category("Writing", "Writing")),
    )

    @Test fun searchRanksExactNameThenPrefixThenSummaryThenPackage() =
        assertEquals(listOf("Maps", "Maps Plus", "Notes", "Compass"), index.search(" maps ").map { it.name })

    @Test fun emptySearchFindsNothing() = assertTrue(index.search("  ").isEmpty())

    @Test fun categoriesIncludeOnesTheRepoDidNotName() =
        assertEquals(listOf("Navigation", "Unlisted", "Writing"), index.categories.map { it.id })

    @Test fun aCategoryListsNewestFirst() =
        assertEquals(listOf("Maps Plus", "Maps"), index.inCategory("Navigation").map { it.name })

    /** What the phone's search gets ([SearchProvider]): the apps still to install, by name first, not more than asked for. */
    @Test fun thePhonesSearchGetsWhatIsNotInstalled() {
        fun found(limit: Int, vararg installed: String) = SearchProvider.found(index, "maps", limit) { it in installed }.map { it.packageName }
        assertEquals(listOf("org.a.maps", "org.b.mapsplus", "org.c.notes"), found(8))
        assertEquals(listOf("org.b.mapsplus", "org.c.notes"), found(8, "org.a.maps"))
        assertEquals(listOf("org.a.maps"), found(1))
        fun by(words: String) = SearchProvider.found(index, words, 8) { false }.map { it.packageName }
        assertEquals("every word, of the name or the summary", listOf("org.a.maps"), by("OFFLINE mapś"))
        assertEquals("words from their start only", emptyList<String>(), by("aps"))
        assertEquals(emptyList<String>(), by(" . "))
        assertEquals(listOf("org.a.maps", "Maps", "Offline maps", ""), SearchProvider.row(index.apps.getValue("org.a.maps")).toList())
    }
}
