package com.juliaemanuelep.tella

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TellaLibraryLogicTest {
    @Test
    fun repairsDuplicateAndInvalidIdsWithoutDroppingTitles() {
        val titles = listOf(
            TellaTitle(5, "Dark", 2017, "Drama", "series", "watching"),
            TellaTitle(5, "Duna", 2021, "Ficção", "movie", "planned"),
            TellaTitle(0, "Ruptura", 2022, "Drama", "series", "planned"),
            TellaTitle(-1, "Interestelar", 2014, "Ficção", "movie", "completed")
        )

        val repaired = ensureUniqueTitleIds(titles)

        assertEquals(titles.size, repaired.size)
        assertEquals(titles.size, repaired.map { it.id }.distinct().size)
        assertTrue(repaired.all { it.id > 0 })
        assertEquals("Dark", repaired[0].name)
        assertEquals("Duna", repaired[1].name)
        assertEquals("Ruptura", repaired[2].name)
        assertEquals("Interestelar", repaired[3].name)
    }

    @Test
    fun advancingEpisodeIncrementsWatchedAndReducesPending() {
        val series = TellaTitle(
            1, "Dark", 2017, "Drama", "series", "watching",
            season = 2, episode = 4, pending = 3, watched = 10
        )

        val updated = advanceSeriesEpisode(series)

        assertEquals(5, updated.episode)
        assertEquals(11, updated.watched)
        assertEquals(2, updated.pending)
        assertEquals(series.status, updated.status)
    }

    @Test
    fun advancesToNextSeasonAfterLastEpisodeOfCurrentSeason() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 1, episode = 8, pending = 12, watched = 7,
            catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = advanceSeriesEpisode(series, mapOf(1 to 8, 2 to 10))

        assertEquals(2, updated.season)
        assertEquals(1, updated.episode)
        assertEquals(8, updated.watched)
        assertEquals(11, updated.pending)
    }

    @Test
    fun firstWatchedEpisodeAutomaticallyMovesPlannedSeriesToWatching() {
        val planned = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "planned",
            season = 1, episode = 1, pending = 8, watched = 0,
            catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = advanceSeriesEpisode(planned, mapOf(1 to 8, 2 to 10))

        assertEquals("watching", updated.status)
        assertEquals(2, updated.episode)
        assertEquals(1, updated.watched)
    }

    @Test
    fun finishingLastEpisodeAutomaticallyCompletesSeries() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 2, episode = 10, pending = 1, watched = 19,
            catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = advanceSeriesEpisode(series, mapOf(1 to 8, 2 to 10))

        assertEquals("completed", updated.status)
        assertEquals(2, updated.season)
        assertEquals(10, updated.episode)
        assertEquals(20, updated.watched)
    }

    @Test
    fun doesNotAdvancePastLastKnownEpisodeOrSeason() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 2, episode = 10, pending = 0, watched = 19,
            catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = advanceSeriesEpisode(series, mapOf(1 to 8, 2 to 10))

        assertEquals("completed", updated.status)
        assertEquals(2, updated.season)
        assertEquals(10, updated.episode)
        assertEquals(20, updated.watched)
    }

    @Test
    fun markingCurrentSeasonWatchedMovesToNextSeasonAndUpdatesCounters() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 1, episode = 3, pending = 18, watched = 2,
            catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = markSeasonWatched(series, 1, mapOf(1 to 8, 2 to 10))

        assertEquals(2, updated.season)
        assertEquals(1, updated.episode)
        assertEquals("watching", updated.status)
        assertEquals(8, updated.watched)
        assertEquals(12, updated.pending)
    }

    @Test
    fun markingFinalSeasonWatchedAutomaticallyCompletesSeries() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 1, episode = 3, pending = 18, watched = 2,
            catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = markSeasonWatched(series, 2, mapOf(1 to 8, 2 to 10))

        assertEquals(2, updated.season)
        assertEquals(10, updated.episode)
        assertEquals("completed", updated.status)
        assertEquals(18, updated.watched)
        assertEquals(2, updated.pending)
    }

    @Test
    fun cannotMarkAnEarlierSeasonAfterProgressHasPassedIt() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 2, episode = 4, pending = 7, watched = 11,
            catalogId = 123, catalogSource = "tvmaze"
        )

        assertEquals(series, markSeasonWatched(series, 1, mapOf(1 to 8, 2 to 10)))
    }

    @Test
    fun doesNotAdvanceCatalogSeriesWhenSeasonDataIsUnavailable() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 1, episode = 8, catalogId = 123, catalogSource = "tvmaze"
        )

        assertEquals(series, advanceSeriesEpisode(series, emptyMap()))
    }

    @Test
    fun advancesWithinCurrentSeasonUntilItsRealEpisodeLimit() {
        val series = TellaTitle(
            1, "Série A", 2020, "Drama", "series", "watching",
            season = 1, episode = 7, catalogId = 123, catalogSource = "tvmaze"
        )

        val updated = advanceSeriesEpisode(series, mapOf(1 to 8, 2 to 10))

        assertEquals(1, updated.season)
        assertEquals(8, updated.episode)
    }

    @Test
    fun pendingEpisodesNeverBecomeNegative() {
        val series = TellaTitle(1, "Dark", 2017, "Drama", "series", "watching", pending = 0)

        assertEquals(0, advanceSeriesEpisode(series).pending)
    }

    @Test
    fun advancingEpisodeDoesNotChangeMovies() {
        val movie = TellaTitle(2, "Duna", 2021, "Ficção", "movie", "planned")

        assertEquals(movie, advanceSeriesEpisode(movie))
    }

    @Test
    fun calculatesCountsProgressRatingsHoursAndGenres() {
        val titles = listOf(
            TellaTitle(1, "Dark", 2017, "Drama, Ficção", "series", "watching", watched = 10, pending = 2, rating = 5, watchedMinutes = 450),
            TellaTitle(2, "Ruptura", 2022, "Drama", "series", "completed", watched = 20, rating = 3, watchedMinutes = 900),
            TellaTitle(3, "Duna", 2021, "Ficção", "movie", "completed", rating = 4),
            TellaTitle(4, "Filme", 2020, "", "movie", "planned")
        )

        val stats = calculateLibraryStats(titles)

        assertEquals(2, stats.seriesCount)
        assertEquals(2, stats.movieCount)
        assertEquals(30, stats.watchedEpisodes)
        assertEquals(2, stats.pendingEpisodes)
        assertEquals(1, stats.completedMovies)
        assertEquals(1, stats.completedSeries)
        assertEquals(1, stats.watchingSeries)
        assertEquals(3, stats.ratedCount)
        assertEquals(4.0, stats.averageRating, 0.001)
        assertEquals(1350, stats.watchedMinutes)
        assertEquals(1350 / 60, stats.estimatedHours)
        assertEquals(2, stats.finishedCount)
        assertEquals(50, stats.completionPercent)
        assertEquals(listOf("Drama" to 2, "Ficção" to 2), stats.genres)
    }

    @Test
    fun calculatesExactEpisodeRuntimeWithoutEstimatingMissingDurations() {
        val episodes = listOf(
            TellaEpisode(1, 1, "Piloto", "", "", 52),
            TellaEpisode(1, 2, "Segundo", "", "", 47),
            TellaEpisode(1, 3, "Terceiro", "", "", 0),
            TellaEpisode(2, 1, "Quarto", "", "", 61)
        )

        assertEquals(99, calculateWatchedRuntimeMinutes(2, episodes))
        assertEquals(99, calculateWatchedRuntimeMinutes(3, episodes))
        assertEquals(160, calculateWatchedRuntimeMinutes(4, episodes))
        assertEquals(0, calculateWatchedRuntimeMinutes(0, episodes))
    }

    @Test
    fun emptyLibraryProducesZeroSafeStatistics() {
        val stats = calculateLibraryStats(emptyList())

        assertEquals(0, stats.seriesCount)
        assertEquals(0, stats.movieCount)
        assertEquals(0, stats.completionPercent)
        assertEquals(0.0, stats.averageRating, 0.001)
        assertTrue(stats.genres.isEmpty())
    }

    @Test
    fun detectsDuplicateCatalogItemsAndLegacyItems() {
        val existing = listOf(
            TellaTitle(1, "Dark", 2017, "Drama", "series", "watching", catalogId = 123, catalogSource = "tvmaze"),
            TellaTitle(2, "Minha Série", 2020, "Drama", "series", "planned")
        )

        assertTrue(isTitleAlreadyInLibrary(existing, TellaTitle(9, "Dark", 2017, "", "series", "planned", catalogId = 123, catalogSource = "TVMAZE")))
        assertTrue(isTitleAlreadyInLibrary(existing, TellaTitle(10, "  Minha   Série ", 2020, "", "series", "planned")))
    }

    @Test
    fun doesNotMarkDifferentTypeOrYearAsDuplicate() {
        val existing = listOf(TellaTitle(1, "Duna", 2021, "Ficção", "movie", "planned"))

        assertFalse(isTitleAlreadyInLibrary(existing, TellaTitle(2, "Duna", 2021, "Ficção", "series", "planned")))
        assertFalse(isTitleAlreadyInLibrary(existing, TellaTitle(3, "Duna", 2024, "Ficção", "movie", "planned")))
    }

    @Test
    fun doesNotConfuseDifferentCatalogSources() {
        val existing = listOf(TellaTitle(1, "Dark", 2017, "Drama", "series", "watching", catalogId = 123, catalogSource = "tvmaze"))
        val otherSource = TellaTitle(2, "Dark", 2017, "Drama", "series", "planned", catalogId = 123, catalogSource = "tmdb")

        assertFalse(isTitleAlreadyInLibrary(existing, otherSource))
        assertNotEquals(existing.single().catalogSource, otherSource.catalogSource)
    }
}
