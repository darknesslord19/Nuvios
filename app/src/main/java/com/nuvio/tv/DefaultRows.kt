package com.nuvio.tv

import android.content.Context
import android.util.Log
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.TmdbCollectionFilters
import com.nuvio.tv.domain.model.TmdbCollectionMediaType
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TmdbCollectionSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** İlk açılışta ana sayfaya platform raflarını ekler. Bir kez çalışır; sonradan silinirse geri gelmez. */
@Singleton
class DefaultRows @Inject constructor(
    @ApplicationContext context: Context,
    private val collections: CollectionsDataStore
) {
    private val prefs = context.getSharedPreferences("varsayilan_raflar", Context.MODE_PRIVATE)

    private class Provider(val id: Int, val name: String, val logo: String)

    suspend fun install() = withContext(Dispatchers.IO) {
        if (prefs.getBoolean(KEY, false) || BuildConfig.TMDB_API_KEY.isBlank()) return@withContext
        runCatching {
            // Platform kimlikleri ve logoları TMDB'nin Türkiye listesinden alınır
            val available = providers("movie") + providers("tv")
            val rows = listOfNotNull(
                row("darknes-populer", "Popüler Platformlar", available,
                    listOf("Netflix", "Disney Plus", "Amazon Prime Video", "HBO Max", "Apple TV Plus", "Apple TV")),
                row("darknes-yerli", "Yerli Platformlar", available,
                    listOf("tabii", "Exxen", "GAIN", "puhutv", "BluTV", "TV+"))
            )
            val all = rows + listOfNotNull(genreRow(), themeRow())
            if (all.isEmpty()) return@runCatching
            val current = collections.getCurrentCollections()
            val existing = current.map { it.id }.toSet()
            collections.setCollections(current + all.filter { it.id !in existing })
            prefs.edit().putBoolean(KEY, true).apply()
        }.onFailure { Log.w("DefaultRows", "Raflar eklenemedi", it) }
        Unit
    }

    // Ad, film tür kimliği, dizi tür kimliği
    private fun genreRow(): Collection {
        val genres = listOf(
            Triple("Aksiyon", 28, 10759), Triple("Macera", 12, 10759), Triple("Komedi", 35, 35),
            Triple("Romantik", 10749, null), Triple("Bilim Kurgu", 878, 10765), Triple("Dram", 18, 18),
            Triple("Suç", 80, 80), Triple("Gizem", 9648, 9648), Triple("Korku", 27, null),
            Triple("Vahşi Batı", 37, 37), Triple("Belgesel", 99, 99)
        )
        val folders = genres.map { (name, movieId, tvId) ->
            folder("darknes-tur-$movieId", name, listOfNotNull(
                discover("Popüler Filmler", TmdbCollectionMediaType.MOVIE, "popularity.desc",
                    TmdbCollectionFilters(withGenres = movieId.toString())),
                tvId?.let {
                    discover("Popüler Diziler", TmdbCollectionMediaType.TV, "popularity.desc",
                        TmdbCollectionFilters(withGenres = it.toString()))
                }
            ))
        }
        return Collection(id = "darknes-turler", title = "Türler", folders = folders)
    }

    private fun themeRow(): Collection? {
        val themes = listOf(
            "Anime" to "anime", "Zaman Yolculuğu" to "time travel", "Paralel Evrenler" to "parallel universe",
            "Salgın" to "pandemic", "Vampir" to "vampire", "Akıl Oyunları" to "psychological thriller",
            "Hafıza Kaybı" to "amnesia", "Soygun" to "heist", "Mafya" to "mafia", "Casuslar" to "spy",
            "Yasak Aşk" to "forbidden love", "Video Oyunları" to "based on video game",
            "Kitap Uyarlamaları" to "based on novel or book", "Vahşi Doğa" to "wilderness",
            "Issız Ada" to "desert island"
        )
        val folders = themes.mapNotNull { (name, query) ->
            val keyword = runCatching { keywordId(query) }.getOrNull() ?: return@mapNotNull null
            val filters = TmdbCollectionFilters(withKeywords = keyword.toString())
            folder("darknes-tema-$keyword", name, listOf(
                discover("Filmler", TmdbCollectionMediaType.MOVIE, "popularity.desc", filters),
                discover("Diziler", TmdbCollectionMediaType.TV, "popularity.desc", filters)
            ))
        }
        return if (folders.isEmpty()) null else Collection(id = "darknes-temalar", title = "Temalar", folders = folders)
    }

    private fun folder(id: String, name: String, sources: List<TmdbCollectionSource>) =
        CollectionFolder(id = id, title = name, tileShape = PosterShape.LANDSCAPE, sources = sources)

    private fun discover(
        title: String,
        type: TmdbCollectionMediaType,
        sort: String,
        filters: TmdbCollectionFilters
    ) = TmdbCollectionSource(
        sourceType = TmdbCollectionSourceType.DISCOVER,
        title = title,
        mediaType = type,
        sortBy = sort,
        filters = filters
    )

    private fun keywordId(query: String): Int? {
        val results = get("search/keyword?query=" + URLEncoder.encode(query, "UTF-8"))
        val items = (0 until results.length()).map { results.getJSONObject(it) }
        val match = items.firstOrNull { it.getString("name").equals(query, ignoreCase = true) } ?: items.firstOrNull()
        return match?.getInt("id")
    }

    private fun get(path: String): JSONArray {
        val url = "https://api.themoviedb.org/3/$path&api_key=${BuildConfig.TMDB_API_KEY}"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        val text = try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        return JSONObject(text).getJSONArray("results")
    }

    private fun providers(type: String): List<Provider> {
        val results = get("watch/providers/$type?watch_region=TR&language=tr-TR")
        return (0 until results.length()).map { index ->
            val item = results.getJSONObject(index)
            Provider(item.getInt("provider_id"), item.getString("provider_name"), item.optString("logo_path"))
        }
    }

    private fun row(id: String, title: String, available: List<Provider>, names: List<String>): Collection? {
        val folders = names.mapNotNull { name ->
            available.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }.distinctBy { it.id }.map { provider ->
            CollectionFolder(
                id = "$id-${provider.id}",
                title = provider.name,
                coverImageUrl = provider.logo.takeIf { it.isNotBlank() }
                    ?.let { "https://image.tmdb.org/t/p/original$it" },
                tileShape = PosterShape.LANDSCAPE,
                hideTitle = true,
                sources = sources(provider.id)
            )
        }
        return if (folders.isEmpty()) null else Collection(id = id, title = title, pinToTop = true, folders = folders)
    }

    private fun sources(providerId: Int): List<TmdbCollectionSource> {
        val today = LocalDate.now().toString()
        fun source(title: String, type: TmdbCollectionMediaType, sort: String, votes: Int? = null) =
            TmdbCollectionSource(
                sourceType = TmdbCollectionSourceType.DISCOVER,
                title = title,
                mediaType = type,
                sortBy = sort,
                filters = TmdbCollectionFilters(
                    watchRegion = "TR",
                    withWatchProviders = providerId.toString(),
                    releaseDateLte = today.takeIf { sort.endsWith("date.desc") },
                    voteCountGte = votes
                )
            )
        val movie = TmdbCollectionMediaType.MOVIE
        val tv = TmdbCollectionMediaType.TV
        return listOf(
            source("Yeni Filmler", movie, "primary_release_date.desc"),
            source("Yeni Diziler", tv, "first_air_date.desc"),
            source("Popüler Filmler", movie, "popularity.desc"),
            source("Popüler Diziler", tv, "popularity.desc"),
            source("Yüksek Puanlı Filmler", movie, "vote_average.desc", 100),
            source("Yüksek Puanlı Diziler", tv, "vote_average.desc", 100)
        )
    }

    private companion object {
        const val KEY = "kuruldu_v2"
    }
}
