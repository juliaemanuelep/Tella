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


/** Pesquisa séries no AniList (anime) usando a API GraphQL pública. */
internal fun searchAniListAnime(query: String): List<CatalogShow> {
    val connection = java.net.URL("https://graphql.anilist.co").openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 15000
    connection.requestMethod = "POST"
    connection.doOutput = true
    connection.setRequestProperty("Content-Type", "application/json")
    connection.setRequestProperty("Accept", "application/json")
    val graph = """query (${' {
      Page(page: 1, perPage: 20) {
        media(search: ${' isAdult: false, sort: [SEARCH_MATCH]) {
          id title { romaji english native } startDate { year } genres
          coverImage { extraLarge large } description(asHtml: false) format
        }
      }
    }"""
    val payload = JSONObject().put("query", graph).put("variables", JSONObject().put("search", query))
    return try {
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("AniList respondeu com código $code")
        val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val media = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
        buildList {
            for (i in 0 until media.length()) {
                val item = media.optJSONObject(i) ?: continue
                val titles = item.optJSONObject("title") ?: JSONObject()
                val name = titles.optString("english").ifBlank { titles.optString("romaji").ifBlank { titles.optString("native") } }
                if (name.isBlank()) continue
                val cover = item.optJSONObject("coverImage")
                val poster = cover?.optString("extraLarge").orEmpty().ifBlank { cover?.optString("large").orEmpty() }
                val genres = item.optJSONArray("genres") ?: JSONArray()
                val description = item.optString("description").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
                add(CatalogShow(item.optInt("id"), name, item.optJSONObject("startDate")?.optInt("year") ?: 0,
                    (0 until genres.length()).map { genres.optString(it) }.joinToString(", "),
                    poster, description, "series", "anilist", item.optString("format")))
            }
        }
    } finally { connection.disconnect() }
}

/** Pesquisa séries no TheTVDB V4. A chave é fornecida pelo usuário nas configurações. */
internal fun searchTheTvDbSeries(query: String, apiKey: String): List<CatalogShow> {
    require(apiKey.isNotBlank()) { "Chave do TheTVDB não configurada" }
    val login = java.net.URL("https://api4.thetvdb.com/v4/login").openConnection() as java.net.HttpURLConnection
    login.connectTimeout = 12000
    login.readTimeout = 15000
    login.requestMethod = "POST"
    login.doOutput = true
    login.setRequestProperty("Content-Type", "application/json")
    try {
        login.outputStream.use { it.write(JSONObject().put("apikey", apiKey).toString().toByteArray(Charsets.UTF_8)) }
        val code = login.responseCode
        if (code !in 200..299) throw IllegalStateException("TheTVDB recusou a chave (HTTP $code)")
        val token = JSONObject(login.inputStream.bufferedReader().use { it.readText() })
            .optJSONObject("data")?.optString("token").orEmpty()
        if (token.isBlank()) throw IllegalStateException("TheTVDB não retornou token")
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val search = java.net.URL("https://api4.thetvdb.com/v4/search?query=$encoded&type=series&language=por")
            .openConnection() as java.net.HttpURLConnection
        search.connectTimeout = 12000
        search.readTimeout = 15000
        search.requestMethod = "GET"
        search.setRequestProperty("Authorization", "Bearer $token")
        return try {
            val searchCode = search.responseCode
            if (searchCode !in 200..299) throw IllegalStateException("TheTVDB respondeu com código $searchCode")
            val data = JSONObject(search.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until minOf(data.length(), 30)) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("tvdb_id").toIntOrNull() ?: item.optString("id").toIntOrNull() ?: continue
                    val name = item.optString("name").ifBlank { item.optJSONObject("translations")?.optString("por").orEmpty() }
                    if (name.isBlank()) continue
                    add(CatalogShow(id, name, item.optString("year").take(4).toIntOrNull() ?: 0,
                        item.optString("genres"), item.optString("image_url").ifBlank { item.optString("thumbnail") },
                        item.optString("overview"), "series", "thetvdb", item.optString("type")))
                }
            }
        } finally { search.disconnect() }
    } finally { login.disconnect() }
}

/** Client ID público do aplicativo TELLA cadastrado no Trakt. */
private const val TRAKT_CLIENT_ID = "fB_i3-GTVLyyEZuGxG4Wp2KC1fZrDS2Qfue7ezZV9dc"

/** Pesquisa séries no catálogo público do Trakt usando somente o Client ID. */
internal fun searchTraktSeries(query: String): List<CatalogShow> {
    val encoded = java.net.URLEncoder.encode(query, "UTF-8")
    val connection = java.net.URL("https://api.trakt.tv/search/show?query=$encoded&extended=full")
        .openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 15000
    connection.requestMethod = "GET"
    connection.setRequestProperty("Content-Type", "application/json")
    connection.setRequestProperty("trakt-api-version", "2")
    connection.setRequestProperty("trakt-api-key", TRAKT_CLIENT_ID)
    return try {
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("Trakt respondeu com código $code")
        val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        buildList {
            for (i in 0 until minOf(array.length(), 30)) {
                val result = array.optJSONObject(i) ?: continue
                val show = result.optJSONObject("show") ?: continue
                val ids = show.optJSONObject("ids") ?: JSONObject()
                val id = ids.optInt("trakt", 0)
                val name = show.optString("title")
                if (id <= 0 || name.isBlank()) continue
                val images = show.optJSONObject("images")?.optJSONObject("poster")
                val poster = when (images) {
                    is JSONArray -> images.optString(0)
                    is JSONObject -> images.optString("full").ifBlank { images.optString("medium") }
                    else -> ""
                }
                val genres = show.optJSONArray("genres") ?: JSONArray()
                val overview = show.optString("overview")
                add(CatalogShow(
                    id = id,
                    name = name,
                    year = show.optInt("year", 0),
                    genres = (0 until genres.length()).map { genres.optString(it) }.joinToString(", "),
                    posterUrl = poster,
                    summary = overview,
                    type = "series",
                    source = "trakt"
                ))
            }
        }
    } finally {
        connection.disconnect()
    }
}

/** Junta fontes sem duplicar títulos equivalentes entre catálogos. */
internal fun searchAllSeries(query: String, theTvDbApiKey: String): List<CatalogShow> {
    val gathered = mutableListOf<CatalogShow>()
    runCatching { gathered += searchTvMaze(query) }
    if (theTvDbApiKey.isNotBlank()) runCatching { gathered += searchTheTvDbSeries(query, theTvDbApiKey) }
    runCatching { gathered += searchAniListAnime(query) }
    runCatching { gathered += searchTraktSeries(query) }
    val seen = mutableSetOf<String>()
    return gathered.filter { show ->
        val normalized = show.name.trim().lowercase().replace(Regex("\\s+"), " ")
        seen.add("$normalized|${show.year}")
    }.sortedWith(compareBy<CatalogShow> { if (it.name.equals(query, ignoreCase = true)) 0 else 1 }.thenBy { it.name })
}
}search: String) {
      Page(page: 1, perPage: 20) {
        media(search: \$search, type: ANIME, isAdult: false, sort: [SEARCH_MATCH]) {
          id title { romaji english native } startDate { year } genres
          coverImage { extraLarge large } description(asHtml: false) format
        }
      }
    }"""
    val payload = JSONObject().put("query", graph).put("variables", JSONObject().put("search", query))
    return try {
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("AniList respondeu com código $code")
        val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val media = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
        buildList {
            for (i in 0 until media.length()) {
                val item = media.optJSONObject(i) ?: continue
                val titles = item.optJSONObject("title") ?: JSONObject()
                val name = titles.optString("english").ifBlank { titles.optString("romaji").ifBlank { titles.optString("native") } }
                if (name.isBlank()) continue
                val cover = item.optJSONObject("coverImage")
                val poster = cover?.optString("extraLarge").orEmpty().ifBlank { cover?.optString("large").orEmpty() }
                val genres = item.optJSONArray("genres") ?: JSONArray()
                val description = item.optString("description").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
                add(CatalogShow(item.optInt("id"), name, item.optJSONObject("startDate")?.optInt("year") ?: 0,
                    (0 until genres.length()).map { genres.optString(it) }.joinToString(", "),
                    poster, description, "series", "anilist", item.optString("format")))
            }
        }
    } finally { connection.disconnect() }
}

/** Pesquisa séries no TheTVDB V4. A chave é fornecida pelo usuário nas configurações. */
internal fun searchTheTvDbSeries(query: String, apiKey: String): List<CatalogShow> {
    require(apiKey.isNotBlank()) { "Chave do TheTVDB não configurada" }
    val login = java.net.URL("https://api4.thetvdb.com/v4/login").openConnection() as java.net.HttpURLConnection
    login.connectTimeout = 12000
    login.readTimeout = 15000
    login.requestMethod = "POST"
    login.doOutput = true
    login.setRequestProperty("Content-Type", "application/json")
    try {
        login.outputStream.use { it.write(JSONObject().put("apikey", apiKey).toString().toByteArray(Charsets.UTF_8)) }
        val code = login.responseCode
        if (code !in 200..299) throw IllegalStateException("TheTVDB recusou a chave (HTTP $code)")
        val token = JSONObject(login.inputStream.bufferedReader().use { it.readText() })
            .optJSONObject("data")?.optString("token").orEmpty()
        if (token.isBlank()) throw IllegalStateException("TheTVDB não retornou token")
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val search = java.net.URL("https://api4.thetvdb.com/v4/search?query=$encoded&type=series&language=por")
            .openConnection() as java.net.HttpURLConnection
        search.connectTimeout = 12000
        search.readTimeout = 15000
        search.requestMethod = "GET"
        search.setRequestProperty("Authorization", "Bearer $token")
        return try {
            val searchCode = search.responseCode
            if (searchCode !in 200..299) throw IllegalStateException("TheTVDB respondeu com código $searchCode")
            val data = JSONObject(search.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until minOf(data.length(), 30)) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("tvdb_id").toIntOrNull() ?: item.optString("id").toIntOrNull() ?: continue
                    val name = item.optString("name").ifBlank { item.optJSONObject("translations")?.optString("por").orEmpty() }
                    if (name.isBlank()) continue
                    add(CatalogShow(id, name, item.optString("year").take(4).toIntOrNull() ?: 0,
                        item.optString("genres"), item.optString("image_url").ifBlank { item.optString("thumbnail") },
                        item.optString("overview"), "series", "thetvdb", item.optString("type")))
                }
            }
        } finally { search.disconnect() }
    } finally { login.disconnect() }
}

/** Junta fontes sem duplicar títulos equivalentes entre catálogos. */
internal fun searchAllSeries(query: String, theTvDbApiKey: String): List<CatalogShow> {
    val gathered = mutableListOf<CatalogShow>()
    runCatching { gathered += searchTvMaze(query) }
    if (theTvDbApiKey.isNotBlank()) runCatching { gathered += searchTheTvDbSeries(query, theTvDbApiKey) }
    runCatching { gathered += searchAniListAnime(query) }
    val seen = mutableSetOf<String>()
    return gathered.filter { show ->
        val normalized = show.name.trim().lowercase().replace(Regex("\\s+"), " ")
        seen.add("$normalized|${show.year}")
    }.sortedWith(compareBy<CatalogShow> { if (it.name.equals(query, ignoreCase = true)) 0 else 1 }.thenBy { it.name })
}
}search, type: ANIME, isAdult: false, sort: [SEARCH_MATCH]) {
          id title { romaji english native } startDate { year } genres
          coverImage { extraLarge large } description(asHtml: false) format
        }
      }
    }"""
    val payload = JSONObject().put("query", graph).put("variables", JSONObject().put("search", query))
    return try {
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("AniList respondeu com código $code")
        val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val media = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
        buildList {
            for (i in 0 until media.length()) {
                val item = media.optJSONObject(i) ?: continue
                val titles = item.optJSONObject("title") ?: JSONObject()
                val name = titles.optString("english").ifBlank { titles.optString("romaji").ifBlank { titles.optString("native") } }
                if (name.isBlank()) continue
                val cover = item.optJSONObject("coverImage")
                val poster = cover?.optString("extraLarge").orEmpty().ifBlank { cover?.optString("large").orEmpty() }
                val genres = item.optJSONArray("genres") ?: JSONArray()
                val description = item.optString("description").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
                add(CatalogShow(item.optInt("id"), name, item.optJSONObject("startDate")?.optInt("year") ?: 0,
                    (0 until genres.length()).map { genres.optString(it) }.joinToString(", "),
                    poster, description, "series", "anilist", item.optString("format")))
            }
        }
    } finally { connection.disconnect() }
}

/** Pesquisa séries no TheTVDB V4. A chave é fornecida pelo usuário nas configurações. */
internal fun searchTheTvDbSeries(query: String, apiKey: String): List<CatalogShow> {
    require(apiKey.isNotBlank()) { "Chave do TheTVDB não configurada" }
    val login = java.net.URL("https://api4.thetvdb.com/v4/login").openConnection() as java.net.HttpURLConnection
    login.connectTimeout = 12000
    login.readTimeout = 15000
    login.requestMethod = "POST"
    login.doOutput = true
    login.setRequestProperty("Content-Type", "application/json")
    try {
        login.outputStream.use { it.write(JSONObject().put("apikey", apiKey).toString().toByteArray(Charsets.UTF_8)) }
        val code = login.responseCode
        if (code !in 200..299) throw IllegalStateException("TheTVDB recusou a chave (HTTP $code)")
        val token = JSONObject(login.inputStream.bufferedReader().use { it.readText() })
            .optJSONObject("data")?.optString("token").orEmpty()
        if (token.isBlank()) throw IllegalStateException("TheTVDB não retornou token")
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val search = java.net.URL("https://api4.thetvdb.com/v4/search?query=$encoded&type=series&language=por")
            .openConnection() as java.net.HttpURLConnection
        search.connectTimeout = 12000
        search.readTimeout = 15000
        search.requestMethod = "GET"
        search.setRequestProperty("Authorization", "Bearer $token")
        return try {
            val searchCode = search.responseCode
            if (searchCode !in 200..299) throw IllegalStateException("TheTVDB respondeu com código $searchCode")
            val data = JSONObject(search.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until minOf(data.length(), 30)) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("tvdb_id").toIntOrNull() ?: item.optString("id").toIntOrNull() ?: continue
                    val name = item.optString("name").ifBlank { item.optJSONObject("translations")?.optString("por").orEmpty() }
                    if (name.isBlank()) continue
                    add(CatalogShow(id, name, item.optString("year").take(4).toIntOrNull() ?: 0,
                        item.optString("genres"), item.optString("image_url").ifBlank { item.optString("thumbnail") },
                        item.optString("overview"), "series", "thetvdb", item.optString("type")))
                }
            }
        } finally { search.disconnect() }
    } finally { login.disconnect() }
}

/** Junta fontes sem duplicar títulos equivalentes entre catálogos. */
internal fun searchAllSeries(query: String, theTvDbApiKey: String): List<CatalogShow> {
    val gathered = mutableListOf<CatalogShow>()
    runCatching { gathered += searchTvMaze(query) }
    if (theTvDbApiKey.isNotBlank()) runCatching { gathered += searchTheTvDbSeries(query, theTvDbApiKey) }
    runCatching { gathered += searchAniListAnime(query) }
    val seen = mutableSetOf<String>()
    return gathered.filter { show ->
        val normalized = show.name.trim().lowercase().replace(Regex("\\s+"), " ")
        seen.add("$normalized|${show.year}")
    }.sortedWith(compareBy<CatalogShow> { if (it.name.equals(query, ignoreCase = true)) 0 else 1 }.thenBy { it.name })
}
}search: String) {
      Page(page: 1, perPage: 20) {
        media(search: \$search, type: ANIME, isAdult: false, sort: [SEARCH_MATCH]) {
          id title { romaji english native } startDate { year } genres
          coverImage { extraLarge large } description(asHtml: false) format
        }
      }
    }"""
    val payload = JSONObject().put("query", graph).put("variables", JSONObject().put("search", query))
    return try {
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("AniList respondeu com código $code")
        val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val media = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
        buildList {
            for (i in 0 until media.length()) {
                val item = media.optJSONObject(i) ?: continue
                val titles = item.optJSONObject("title") ?: JSONObject()
                val name = titles.optString("english").ifBlank { titles.optString("romaji").ifBlank { titles.optString("native") } }
                if (name.isBlank()) continue
                val cover = item.optJSONObject("coverImage")
                val poster = cover?.optString("extraLarge").orEmpty().ifBlank { cover?.optString("large").orEmpty() }
                val genres = item.optJSONArray("genres") ?: JSONArray()
                val description = item.optString("description").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
                add(CatalogShow(item.optInt("id"), name, item.optJSONObject("startDate")?.optInt("year") ?: 0,
                    (0 until genres.length()).map { genres.optString(it) }.joinToString(", "),
                    poster, description, "series", "anilist", item.optString("format")))
            }
        }
    } finally { connection.disconnect() }
}

/** Pesquisa séries no TheTVDB V4. A chave é fornecida pelo usuário nas configurações. */
internal fun searchTheTvDbSeries(query: String, apiKey: String): List<CatalogShow> {
    require(apiKey.isNotBlank()) { "Chave do TheTVDB não configurada" }
    val login = java.net.URL("https://api4.thetvdb.com/v4/login").openConnection() as java.net.HttpURLConnection
    login.connectTimeout = 12000
    login.readTimeout = 15000
    login.requestMethod = "POST"
    login.doOutput = true
    login.setRequestProperty("Content-Type", "application/json")
    try {
        login.outputStream.use { it.write(JSONObject().put("apikey", apiKey).toString().toByteArray(Charsets.UTF_8)) }
        val code = login.responseCode
        if (code !in 200..299) throw IllegalStateException("TheTVDB recusou a chave (HTTP $code)")
        val token = JSONObject(login.inputStream.bufferedReader().use { it.readText() })
            .optJSONObject("data")?.optString("token").orEmpty()
        if (token.isBlank()) throw IllegalStateException("TheTVDB não retornou token")
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val search = java.net.URL("https://api4.thetvdb.com/v4/search?query=$encoded&type=series&language=por")
            .openConnection() as java.net.HttpURLConnection
        search.connectTimeout = 12000
        search.readTimeout = 15000
        search.requestMethod = "GET"
        search.setRequestProperty("Authorization", "Bearer $token")
        return try {
            val searchCode = search.responseCode
            if (searchCode !in 200..299) throw IllegalStateException("TheTVDB respondeu com código $searchCode")
            val data = JSONObject(search.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until minOf(data.length(), 30)) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("tvdb_id").toIntOrNull() ?: item.optString("id").toIntOrNull() ?: continue
                    val name = item.optString("name").ifBlank { item.optJSONObject("translations")?.optString("por").orEmpty() }
                    if (name.isBlank()) continue
                    add(CatalogShow(id, name, item.optString("year").take(4).toIntOrNull() ?: 0,
                        item.optString("genres"), item.optString("image_url").ifBlank { item.optString("thumbnail") },
                        item.optString("overview"), "series", "thetvdb", item.optString("type")))
                }
            }
        } finally { search.disconnect() }
    } finally { login.disconnect() }
}

/** Junta fontes sem duplicar títulos equivalentes entre catálogos. */
internal fun searchAllSeries(query: String, theTvDbApiKey: String): List<CatalogShow> {
    val gathered = mutableListOf<CatalogShow>()
    runCatching { gathered += searchTvMaze(query) }
    if (theTvDbApiKey.isNotBlank()) runCatching { gathered += searchTheTvDbSeries(query, theTvDbApiKey) }
    runCatching { gathered += searchAniListAnime(query) }
    val seen = mutableSetOf<String>()
    return gathered.filter { show ->
        val normalized = show.name.trim().lowercase().replace(Regex("\\s+"), " ")
        seen.add("$normalized|${show.year}")
    }.sortedWith(compareBy<CatalogShow> { if (it.name.equals(query, ignoreCase = true)) 0 else 1 }.thenBy { it.name })
}
