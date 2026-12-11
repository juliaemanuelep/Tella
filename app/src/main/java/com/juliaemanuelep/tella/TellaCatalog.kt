package com.juliaemanuelep.tella

import org.json.JSONArray
import org.json.JSONObject

internal data class CatalogShow(val id: Int, val name: String, val year: Int, val genres: String, val posterUrl: String, val summary: String, val type: String = "series", val source: String = "tvmaze", val format: String = "")

internal fun searchTvMaze(query: String): List<CatalogShow> {
    val encoded = java.net.URLEncoder.encode(query, "UTF-8")
    val connection = java.net.URL("https://api.tvmaze.com/search/shows?q=$encoded").openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 10000
    connection.readTimeout = 10000
    connection.requestMethod = "GET"
    return try {
        val response = connection.inputStream.bufferedReader().use { it.readText() }
        val array = JSONArray(response)
        buildList {
            for (i in 0 until array.length()) {
                val show = array.getJSONObject(i).optJSONObject("show") ?: continue
                val image = show.optJSONObject("image")
                val premiered = show.optString("premiered")
                val genresArray = show.optJSONArray("genres") ?: JSONArray()
                val genres = (0 until genresArray.length()).map { genresArray.optString(it) }.joinToString(", ")
                val rawSummary = show.optString("summary")
                val summary = rawSummary.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
                add(CatalogShow(
                    id = show.optInt("id"),
                    name = show.optString("name"),
                    year = premiered.take(4).toIntOrNull() ?: 0,
                    genres = genres,
                    posterUrl = image?.optString("medium").orEmpty().ifBlank { image?.optString("original").orEmpty() },
                    summary = summary,
                    type = "series",
                    source = "tvmaze",
                    format = show.optString("type")
                ))
            }
        }
    } finally {
        connection.disconnect()
    }
}


/**
 * Retorna a quantidade de episódios regulares por temporada para uma série TVmaze.
 * O endpoint fornece a numeração real por temporada, permitindo avançar corretamente.
 */
internal data class TellaEpisode(
    val season: Int,
    val number: Int,
    val name: String,
    val summary: String,
    val airDate: String,
    val runtime: Int
)

/** Carrega a lista completa de episódios regulares, com nomes e dados por temporada. */
internal fun getTvMazeEpisodes(showId: Int): List<TellaEpisode> {
    require(showId > 0) { "ID da série inválido" }
    val connection = java.net.URL("https://api.tvmaze.com/shows/$showId/episodes?specials=0")
        .openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 15000
    connection.requestMethod = "GET"
    return try {
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) throw IllegalStateException("TVmaze respondeu com código $responseCode")
        val episodes = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        buildList {
            for (i in 0 until episodes.length()) {
                val episode = episodes.optJSONObject(i) ?: continue
                val season = episode.optInt("season", 0)
                val number = episode.optInt("number", 0)
                if (season <= 0 || number <= 0 || episode.optString("type", "regular") != "regular") continue
                val rawSummary = episode.optString("summary")
                add(TellaEpisode(
                    season = season,
                    number = number,
                    name = episode.optString("name").ifBlank { "Episódio $number" },
                    summary = rawSummary.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim(),
                    airDate = episode.optString("airdate"),
                    runtime = episode.optInt("runtime", 0)
                ))
            }
        }.sortedWith(compareBy<TellaEpisode> { it.season }.thenBy { it.number })
    } finally {
        connection.disconnect()
    }
}

internal fun getTvMazeSeasonEpisodeCounts(showId: Int): Map<Int, Int> {
    require(showId > 0) { "ID da série inválido" }
    val connection = java.net.URL("https://api.tvmaze.com/shows/$showId/episodes?specials=0")
        .openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 12000
    connection.requestMethod = "GET"
    return try {
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) throw IllegalStateException("TVmaze respondeu com código $responseCode")
        val episodes = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        val counts = mutableMapOf<Int, Int>()
        for (i in 0 until episodes.length()) {
            val episode = episodes.optJSONObject(i) ?: continue
            val season = episode.optInt("season", 0)
            val number = episode.optInt("number", 0)
            val type = episode.optString("type", "regular")
            if (season > 0 && number > 0 && type == "regular") {
                counts[season] = maxOf(counts[season] ?: 0, number)
            }
        }
        counts.toSortedMap()
    } finally {
        connection.disconnect()
    }
}

internal fun searchTmdbMovies(query: String, apiKey: String): List<CatalogShow> {
    require(apiKey.isNotBlank()) { "Chave do TMDB não configurada" }
    val encoded = java.net.URLEncoder.encode(query, "UTF-8")
    val key = java.net.URLEncoder.encode(apiKey, "UTF-8")
    val url = "https://api.themoviedb.org/3/search/movie?api_key=$key&language=pt-BR&query=$encoded&include_adult=false"
    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 12000
    connection.requestMethod = "GET"
    return try {
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) throw IllegalStateException("TMDB respondeu com código $responseCode")
        val response = connection.inputStream.bufferedReader().use { it.readText() }
        val array = JSONObject(response).optJSONArray("results") ?: JSONArray()
        val genres = mapOf(28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia", 80 to "Crime",
            99 to "Documentário", 18 to "Drama", 10751 to "Família", 14 to "Fantasia", 36 to "História",
            27 to "Terror", 10402 to "Música", 9648 to "Mistério", 10749 to "Romance", 878 to "Ficção científica",
            10770 to "Cinema TV", 53 to "Suspense", 10752 to "Guerra", 37 to "Faroeste")
        buildList {
            for (i in 0 until array.length()) {
                val movie = array.getJSONObject(i)
                val date = movie.optString("release_date")
                val genreIds = movie.optJSONArray("genre_ids") ?: JSONArray()
                val genreNames = (0 until genreIds.length()).mapNotNull { genres[genreIds.optInt(it)] }.distinct().joinToString(", ")
                val poster = movie.optString("poster_path")
                add(CatalogShow(
                    id = movie.optInt("id"),
                    name = movie.optString("title"),
                    year = date.take(4).toIntOrNull() ?: 0,
                    genres = genreNames,
                    posterUrl = if (poster.isNotBlank() && poster != "null") "https://image.tmdb.org/t/p/w500$poster" else "",
                    summary = movie.optString("overview"),
                    type = "movie",
                    source = "tmdb"
                ))
            }
        }
    } finally {
        connection.disconnect()
    }
}



internal fun getSuggestedTvMaze(): List<CatalogShow> {
    val connection = java.net.URL("https://api.tvmaze.com/shows?page=0").openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 10000
    connection.readTimeout = 10000
    connection.requestMethod = "GET"
    return try {
        val response = connection.inputStream.bufferedReader().use { it.readText() }
        val array = JSONArray(response)
        buildList {
            for (i in 0 until minOf(array.length(), 250)) {
                val show = array.getJSONObject(i)
                val image = show.optJSONObject("image")
                val premiered = show.optString("premiered")
                val genresArray = show.optJSONArray("genres") ?: JSONArray()
                val genres = (0 until genresArray.length()).map { genresArray.optString(it) }.joinToString(", ")
                val summary = show.optString("summary").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
                val poster = image?.optString("medium").orEmpty().ifBlank { image?.optString("original").orEmpty() }
                if (poster.isNotBlank()) add(CatalogShow(show.optInt("id"), show.optString("name"), premiered.take(4).toIntOrNull() ?: 0, genres, poster, summary, "series", "tvmaze", show.optString("type")) )
            }
        }
    } finally {
        connection.disconnect()
    }
}

internal fun getSuggestedTmdbMovies(apiKey: String): List<CatalogShow> {
    require(apiKey.isNotBlank()) { "Chave do TMDB não configurada" }
    val key = java.net.URLEncoder.encode(apiKey, "UTF-8")
    val url = "https://api.themoviedb.org/3/movie/popular?api_key=$key&language=pt-BR&page=1"
    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 12000
    connection.requestMethod = "GET"
    return try {
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) throw IllegalStateException("TMDB respondeu com código $responseCode")
        val response = connection.inputStream.bufferedReader().use { it.readText() }
        val array = JSONObject(response).optJSONArray("results") ?: JSONArray()
        val genres = mapOf(28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia", 80 to "Crime", 99 to "Documentário", 18 to "Drama", 10751 to "Família", 14 to "Fantasia", 36 to "História", 27 to "Terror", 10402 to "Música", 9648 to "Mistério", 10749 to "Romance", 878 to "Ficção científica", 10770 to "Cinema TV", 53 to "Suspense", 10752 to "Guerra", 37 to "Faroeste")
        buildList {
            for (i in 0 until array.length()) {
                val movie = array.getJSONObject(i)
                val date = movie.optString("release_date")
                val genreIds = movie.optJSONArray("genre_ids") ?: JSONArray()
                val genreNames = (0 until genreIds.length()).mapNotNull { genres[genreIds.optInt(it)] }.distinct().joinToString(", ")
                val poster = movie.optString("poster_path")
                if (poster.isNotBlank() && poster != "null") add(CatalogShow(movie.optInt("id"), movie.optString("title"), date.take(4).toIntOrNull() ?: 0, genreNames, "https://image.tmdb.org/t/p/w500$poster", movie.optString("overview"), "movie", "tmdb"))
            }
        }
    } finally {
        connection.disconnect()
    }
}


internal fun getSimilarCatalog(show: CatalogShow, apiKey: String): List<CatalogShow> {
    val key = java.net.URLEncoder.encode(apiKey, "UTF-8")
    fun fetchJson(url: String): JSONObject {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 15000
        connection.requestMethod = "GET"
        return try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Catálogo respondeu com código $code")
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
    val genreNames = mapOf(28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia", 80 to "Crime", 99 to "Documentário", 18 to "Drama", 10751 to "Família", 14 to "Fantasia", 36 to "História", 27 to "Terror", 10402 to "Música", 9648 to "Mistério", 10749 to "Romance", 878 to "Ficção científica", 10770 to "Cinema TV", 53 to "Suspense", 10752 to "Guerra", 37 to "Faroeste")
    if (show.source == "tvmaze") {
        val connection = java.net.URL("https://api.tvmaze.com/shows/${show.id}/similar").openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 12000
        connection.requestMethod = "GET"
        return try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("TVmaze respondeu com código $code")
            val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            buildList {
                for (i in 0 until minOf(array.length(), 30)) {
                    val item = array.optJSONObject(i) ?: continue
                    val image = item.optJSONObject("image")
                    val poster = image?.optString("original").orEmpty().ifBlank { image?.optString("medium").orEmpty() }
                    if (poster.isNotBlank()) {
                        val genres = item.optJSONArray("genres") ?: JSONArray()
                        add(CatalogShow(item.optInt("id"), item.optString("name"), item.optString("premiered").take(4).toIntOrNull() ?: 0,
                            (0 until genres.length()).map { genres.optString(it) }.joinToString(", "), poster,
                            item.optString("summary").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim(),
                            "series", "tvmaze", item.optString("type")))
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    require(apiKey.isNotBlank()) { "Chave do TMDB não configurada" }
    // Busca elenco e franquia do próprio filme; recomendações genéricas por gênero são evitadas.
    val details = fetchJson("https://api.themoviedb.org/3/movie/${show.id}?api_key=$key&language=pt-BR&append_to_response=credits")
    val credits = details.optJSONObject("credits")?.optJSONArray("cast") ?: JSONArray()
    val collection = details.optJSONObject("belongs_to_collection")
    val candidates = linkedMapOf<Int, Pair<JSONObject, Int>>()

    // Filmes da mesma franquia têm prioridade (ex.: Pearl e X).
    if (collection != null && collection.optInt("id") > 0) {
        val collectionData = fetchJson("https://api.themoviedb.org/3/collection/${collection.optInt("id")}?api_key=$key&language=pt-BR")
        val parts = collectionData.optJSONArray("parts") ?: JSONArray()
        for (i in 0 until parts.length()) {
            val movie = parts.optJSONObject(i) ?: continue
            val id = movie.optInt("id")
            if (id > 0 && id != show.id && movie.optString("poster_path").isNotBlank()) candidates[id] = movie to 1000
        }
    }

    // Completa com filmes dos principais atores do elenco.
    val actorIds = (0 until minOf(credits.length(), 5)).mapNotNull { credits.optJSONObject(it)?.optInt("id")?.takeIf { id -> id > 0 } }
    for (actorId in actorIds) {
        try {
            val actorData = fetchJson("https://api.themoviedb.org/3/person/$actorId/movie_credits?api_key=$key&language=pt-BR")
            val filmography = actorData.optJSONArray("cast") ?: JSONArray()
            for (i in 0 until filmography.length()) {
                val movie = filmography.optJSONObject(i) ?: continue
                val id = movie.optInt("id")
                if (id <= 0 || id == show.id || movie.optString("poster_path").isBlank()) continue
                val current = candidates[id]
                candidates[id] = movie to ((current?.second ?: 0) + 10)
            }
        } catch (_: Exception) { }
    }

    return candidates.values
        .sortedWith(compareByDescending<Pair<JSONObject, Int>> { it.second }
            .thenByDescending { it.first.optDouble("popularity", 0.0) })
        .take(15)
        .mapNotNull { (movie, _) ->
            val poster = movie.optString("poster_path")
            if (poster.isBlank() || poster == "null") null else {
                val ids = movie.optJSONArray("genre_ids") ?: JSONArray()
                val genres = (0 until ids.length()).mapNotNull { genreNames[ids.optInt(it)] }.distinct().joinToString(", ")
                CatalogShow(movie.optInt("id"), movie.optString("title"), movie.optString("release_date").take(4).toIntOrNull() ?: 0,
                    genres, "https://image.tmdb.org/t/p/w500$poster", movie.optString("overview"), "movie", "tmdb")
            }
        }
}
