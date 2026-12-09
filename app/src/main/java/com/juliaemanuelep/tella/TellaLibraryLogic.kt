package com.juliaemanuelep.tella

internal data class TellaLibraryStats(
    val seriesCount: Int,
    val movieCount: Int,
    val watchedEpisodes: Int,
    val pendingEpisodes: Int,
    val completedMovies: Int,
    val completedSeries: Int,
    val watchingSeries: Int,
    val pausedSeries: Int,
    val plannedSeries: Int,
    val ratedCount: Int,
    val averageRating: Double,
    val estimatedHours: Int,
    val finishedCount: Int,
    val completionPercent: Int,
    val genres: List<Pair<String, Int>>
)

internal fun ensureUniqueTitleIds(titles: List<TellaTitle>): List<TellaTitle> {
    val usedIds = mutableSetOf<Int>()
    var nextId = (titles.map { it.id }.filter { it > 0 }.maxOrNull() ?: 0) + 1
    return titles.map { title ->
        if (title.id > 0 && usedIds.add(title.id)) {
            title
        } else {
            while (!usedIds.add(nextId)) nextId++
            title.copy(id = nextId++)
        }
    }
}

internal fun advanceSeriesEpisode(title: TellaTitle): TellaTitle {
    if (title.type != "series") return title
    return title.copy(
        episode = title.episode.coerceAtLeast(1) + 1,
        watched = title.watched.coerceAtLeast(0) + 1,
        pending = (title.pending - 1).coerceAtLeast(0),
        lastWatchedAt = System.currentTimeMillis()
    )
}

internal fun calculateLibraryStats(titles: List<TellaTitle>): TellaLibraryStats {
    val series = titles.filter { it.type == "series" }
    val movies = titles.filter { it.type == "movie" }
    val watchedEpisodes = series.sumOf { it.watched.coerceAtLeast(0) }
    val pendingEpisodes = series.sumOf { it.pending.coerceAtLeast(0) }
    val completedMovies = movies.count { it.status == "completed" }
    val completedSeries = series.count { it.status == "completed" }
    val ratedTitles = titles.filter { it.rating in 1..5 }
    val genres = titles.filter { it.genre.isNotBlank() }
        .flatMap { item -> item.genre.split(",").map { it.trim() }.filter { it.isNotBlank() } }
        .groupingBy { it }.eachCount().toList().sortedByDescending { it.second }.take(6)
    val finished = completedSeries + completedMovies
    return TellaLibraryStats(
        seriesCount = series.size,
        movieCount = movies.size,
        watchedEpisodes = watchedEpisodes,
        pendingEpisodes = pendingEpisodes,
        completedMovies = completedMovies,
        completedSeries = completedSeries,
        watchingSeries = series.count { it.status == "watching" },
        pausedSeries = series.count { it.status == "paused" },
        plannedSeries = series.count { it.status == "planned" },
        ratedCount = ratedTitles.size,
        averageRating = if (ratedTitles.isEmpty()) 0.0 else ratedTitles.map { it.rating }.average(),
        estimatedHours = (watchedEpisodes * 45 + completedMovies * 110) / 60,
        finishedCount = finished,
        completionPercent = if (titles.isEmpty()) 0 else finished * 100 / titles.size,
        genres = genres
    )
}

internal fun isTitleAlreadyInLibrary(existingTitles: List<TellaTitle>, candidate: TellaTitle): Boolean {
    fun normalize(name: String) = name.trim().lowercase().replace(Regex("\\s+"), " ")
    return existingTitles.any { existing ->
        if (existing.type != candidate.type) {
            false
        } else if (candidate.catalogId > 0 && existing.catalogId == candidate.catalogId) {
            existing.catalogSource.equals(candidate.catalogSource, ignoreCase = true) ||
                (candidate.catalogSource.equals("tvmaze", ignoreCase = true) && existing.catalogSource.isBlank())
        } else {
            normalize(existing.name) == normalize(candidate.name) && existing.year == candidate.year
        }
    }
}
