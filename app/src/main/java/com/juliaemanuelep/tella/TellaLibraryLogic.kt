package com.juliaemanuelep.tella

internal data class TellaLibraryStats(
    val seriesCount: Int,
    val movieCount: Int,
    val watchedEpisodes: Int,
    val watchedMinutes: Int,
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

internal fun advanceSeriesEpisode(
    title: TellaTitle,
    seasonEpisodeCounts: Map<Int, Int> = emptyMap()
): TellaTitle {
    if (title.type != "series" || title.status == "completed") return title

    // Séries vinculadas ao catálogo precisam dos dados reais antes de avançar.
    if (title.catalogId > 0 && seasonEpisodeCounts.isEmpty()) return title

    val currentSeason = title.season.coerceAtLeast(1)
    val currentEpisode = title.episode.coerceAtLeast(1)
    val seasonCount = seasonEpisodeCounts[currentSeason]

    val nextSeason = if (seasonCount != null && currentEpisode >= seasonCount) {
        seasonEpisodeCounts.keys.filter { it > currentSeason }.minOrNull()
    } else {
        currentSeason
    }
    val isFinalEpisode = seasonCount != null && currentEpisode >= seasonCount && nextSeason == null

    return title.copy(
        season = if (isFinalEpisode) currentSeason else (nextSeason ?: currentSeason),
        episode = if (isFinalEpisode) currentEpisode else if (nextSeason != null && nextSeason > currentSeason) 1 else currentEpisode + 1,
        status = if (isFinalEpisode) "completed" else "watching",
        watched = title.watched.coerceAtLeast(0) + 1,
        pending = (title.pending - 1).coerceAtLeast(0),
        lastWatchedAt = System.currentTimeMillis()
    )
}

/**
 * Marca como assistidos todos os episódios ainda não vistos até o fim da temporada escolhida.
 * A progressão permanece sequencial para que o contador e a próxima temporada não tenham lacunas.
 */
internal fun markSeasonWatched(
    title: TellaTitle,
    targetSeason: Int,
    seasonEpisodeCounts: Map<Int, Int>
): TellaTitle {
    if (title.type != "series" || title.status == "completed" || seasonEpisodeCounts.isEmpty()) return title

    val currentSeason = title.season.coerceAtLeast(1)
    val currentEpisode = title.episode.coerceAtLeast(1)
    if (targetSeason < currentSeason) return title

    val currentSeasonCount = seasonEpisodeCounts[currentSeason] ?: return title
    val targetSeasonCount = seasonEpisodeCounts[targetSeason] ?: return title
    if (currentEpisode > currentSeasonCount) return title

    val episodesToMark = seasonEpisodeCounts
        .filterKeys { it in currentSeason..targetSeason }
        .values.sum() - (currentEpisode - 1)
    if (episodesToMark <= 0) return title

    val nextSeason = seasonEpisodeCounts.keys.filter { it > targetSeason }.minOrNull()
    val isFinalSeason = nextSeason == null

    return title.copy(
        season = if (isFinalSeason) targetSeason else nextSeason,
        episode = if (isFinalSeason) targetSeasonCount else 1,
        status = if (isFinalSeason) "completed" else "watching",
        watched = title.watched.coerceAtLeast(0) + episodesToMark,
        pending = (title.pending - episodesToMark).coerceAtLeast(0),
        lastWatchedAt = System.currentTimeMillis()
    )
}

/** Soma a duração real dos episódios assistidos, conforme o catálogo TVmaze. */
internal fun calculateWatchedRuntimeMinutes(watchedCount: Int, episodes: List<TellaEpisode>): Int {
    if (watchedCount <= 0) return 0
    return episodes.sortedWith(compareBy<TellaEpisode> { it.season }.thenBy { it.number })
        .take(watchedCount)
        .sumOf { it.runtime.coerceAtLeast(0) }
}

internal fun syncWatchedRuntime(title: TellaTitle, episodes: List<TellaEpisode>): TellaTitle {
    if (title.type != "series" || episodes.isEmpty()) return title
    val minutes = calculateWatchedRuntimeMinutes(title.watched, episodes)
    return if (minutes == title.watchedMinutes) title else title.copy(watchedMinutes = minutes)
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
        watchedMinutes = series.sumOf { it.watchedMinutes.coerceAtLeast(0) },
        pendingEpisodes = pendingEpisodes,
        completedMovies = completedMovies,
        completedSeries = completedSeries,
        watchingSeries = series.count { it.status == "watching" },
        pausedSeries = series.count { it.status == "paused" },
        plannedSeries = series.count { it.status == "planned" },
        ratedCount = ratedTitles.size,
        averageRating = if (ratedTitles.isEmpty()) 0.0 else ratedTitles.map { it.rating }.average(),
        estimatedHours = series.sumOf { it.watchedMinutes.coerceAtLeast(0) } / 60,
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
        } else {
            val sameName = normalize(existing.name) == normalize(candidate.name)
            val sameKnownYear = existing.year > 0 && candidate.year > 0 && existing.year == candidate.year
            val bothHaveCatalogIdentity = existing.catalogId > 0 && candidate.catalogId > 0 &&
                existing.catalogSource.isNotBlank() && candidate.catalogSource.isNotBlank()
            if (bothHaveCatalogIdentity) {
                existing.catalogId == candidate.catalogId &&
                    existing.catalogSource.equals(candidate.catalogSource, ignoreCase = true) &&
                    sameName && (sameKnownYear || existing.year <= 0 || candidate.year <= 0)
            } else {
                sameName && (sameKnownYear || existing.year <= 0 || candidate.year <= 0)
            }
        }
    }
}
