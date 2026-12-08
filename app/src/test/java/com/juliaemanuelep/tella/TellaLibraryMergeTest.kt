package com.juliaemanuelep.tella

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TellaLibraryMergeTest {
    @Test
    fun keepsTitlesThatExistOnOnlyOneDevice() {
        val local = listOf(TellaTitle(1, "Dark", 2017, "Drama", "series", "watching", watched = 12))
        val cloud = listOf(TellaTitle(2, "Interestelar", 2014, "Ficção", "movie", "completed"))

        val merged = mergeTitleLibraries(local, cloud)

        assertEquals(2, merged.size)
        assertTrue(merged.any { it.name == "Dark" })
        assertTrue(merged.any { it.name == "Interestelar" })
    }

    @Test
    fun neverDropsLocalLibraryWhenCloudLibraryIsEmpty() {
        val local = listOf(
            TellaTitle(1, "Dark", 2017, "Drama", "series", "watching", watched = 14),
            TellaTitle(2, "Interestelar", 2014, "Ficção", "movie", "completed")
        )

        val merged = mergeTitleLibraries(local, emptyList())

        assertEquals(local.size, merged.size)
        assertTrue(merged.any { it.name == "Dark" && it.watched == 14 })
        assertTrue(merged.any { it.name == "Interestelar" })
    }

    @Test
    fun combinesProgressForSameCatalogTitleAndKeepsLocalId() {
        val local = TellaTitle(
            7, "Série", 2020, "Drama", "series", "watching",
            season = 2, episode = 4, watched = 20, catalogId = 123, catalogSource = "tvmaze"
        )
        val cloud = local.copy(
            id = 99, season = 3, episode = 2, watched = 28,
            status = "completed", rating = 5
        )

        val merged = mergeTitleLibraries(listOf(local), listOf(cloud)).single()

        assertEquals(7, merged.id)
        assertEquals(28, merged.watched)
        assertEquals(3, merged.season)
        assertEquals(2, merged.episode)
        assertEquals("completed", merged.status)
        assertEquals(5, merged.rating)
    }

    @Test
    fun identifiesLegacyTitlesByNormalizedNameAndYear() {
        val local = TellaTitle(3, "  Minha   Série ", 2021, "", "series", "watching", watched = 4)
        val cloud = TellaTitle(8, "minha série", 2021, "Drama", "series", "watching", watched = 9)

        val merged = mergeTitleLibraries(listOf(local), listOf(cloud))

        assertEquals(1, merged.size)
        assertEquals(9, merged.single().watched)
        assertEquals("Drama", merged.single().genre)
    }

    @Test
    fun resolvesIdCollisionsBetweenDifferentTitles() {
        val local = listOf(
            TellaTitle(1, "Dark", 2017, "", "series", "watching"),
            TellaTitle(1, "Duna", 2021, "", "movie", "planned")
        )

        val merged = mergeTitleLibraries(local, emptyList())

        assertEquals(2, merged.map { it.id }.distinct().size)
        assertEquals(2, merged.size)
    }
}
