package com.nuvio.tv

import android.content.Context
import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.tmdb.TmdbCollectionSourceResolver
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.FolderViewMode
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Ana sayfa satırlarını panelden yönetilen uzaktan/kategoriler.json dosyasından kurar. */
@Singleton
class Kategoriler @Inject constructor(
    @ApplicationContext context: Context,
    private val collections: CollectionsDataStore,
    private val resolver: TmdbCollectionSourceResolver
) {
    /** Sıradaki her öğe ya bir klasör satırı (collectionId) ya da bir Top 10 rafıdır. */
    data class Satir(val collectionId: String? = null, val top10: CatalogRow? = null)

    private val prefs = context.getSharedPreferences("kategoriler", Context.MODE_PRIVATE)
    private val _satirlar = MutableStateFlow<List<Satir>>(emptyList())
    val satirlar = _satirlar.asStateFlow()

    suspend fun yukle() = withContext(Dispatchers.IO) {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return@withContext
        runCatching {
            val yeni = runCatching { indir("$LISTE?t=${System.currentTimeMillis()}").also { JSONObject(it) } }.getOrNull()
            if (yeni != null) prefs.edit().putString("liste", yeni).apply()
            val metin = yeni ?: prefs.getString("liste", null) ?: return@runCatching
            val satirlar = JSONObject(metin).getJSONArray("satirlar").nesneler()

            val platformlar by lazy { platformListesi() }
            val klasorSatirlari = satirlar.filter { it.optString("tip") == "klasor" }.mapNotNull { satir ->
                val klasorler = satir.getJSONArray("klasorler").nesneler().mapNotNull { k ->
                    runCatching { klasor(satir.getString("id"), k, platformlar) }.getOrNull()
                }
                if (klasorler.isEmpty()) null else Collection(
                    id = "$ON_EK${satir.getString("id")}",
                    title = satir.getString("ad"),
                    pinToTop = true,
                    viewMode = FolderViewMode.ROWS,
                    showAllTab = false,
                    folders = klasorler + listOfNotNull(tumuKlasoru(satir, platformlar))
                )
            }
            val mevcut = collections.getCurrentCollections()
            // Raf satırlarının tam ekran listeleri; ana sayfada görünmez
            val listeKlasorleri = satirlar.filter { it.optString("tip") != "klasor" }.mapNotNull { satir ->
                val kaynak = runCatching { rafKaynagi(satir, platformlar) }.getOrNull() ?: return@mapNotNull null
                CollectionFolder(id = satir.getString("id"), title = satir.getString("ad"), sources = listOf(kaynak))
            }
            val listeler = if (listeKlasorleri.isEmpty()) emptyList() else listOf(
                Collection(id = LISTE_ID, title = "Listeler", showAllTab = false, folders = listeKlasorleri)
            )
            val sonuc = klasorSatirlari + listeler + mevcut.filterNot { it.id.startsWith(ON_EK) }
            if (sonuc != mevcut) collections.setCollections(sonuc)

            val sira = satirlar.map { satir ->
                if (satir.optString("tip") != "klasor") Satir() else Satir(collectionId = "$ON_EK${satir.getString("id")}")
            }.toMutableList()
            _satirlar.value = sira.filter { it.collectionId != null }
            satirlar.forEachIndexed { i, satir ->
                if (satir.optString("tip") == "klasor") return@forEachIndexed
                val raf = runCatching { raf(satir, platformlar) }.getOrNull() ?: return@forEachIndexed
                sira[i] = Satir(top10 = raf)
                _satirlar.value = sira.filter { it.collectionId != null || it.top10 != null }
            }
        }.onFailure { Log.w("Kategoriler", "Kategoriler yüklenemedi", it) }
        Unit
    }

    private fun rafKaynagi(satir: JSONObject, platformlar: List<Platform>): TmdbCollectionSource? {
        val tur = tur(satir.optString("tur"))
        val sirala = when {
            satir.optString("sirala") != "yeni" -> "popularity.desc"
            tur == TmdbCollectionMediaType.TV -> "first_air_date.desc"
            else -> "primary_release_date.desc"
        }
        return kaynak(satir.getString("ad"), tur, satir.getString("filtre"), satir.getString("deger"),
            sirala, null, platformlar)
    }

    private suspend fun raf(satir: JSONObject, platformlar: List<Platform>): CatalogRow? {
        val kaynak = rafKaynagi(satir, platformlar) ?: return null
        val sonuc = resolver.resolve(kaynak).first { it !is NetworkResult.Loading }
        val raf = (sonuc as? NetworkResult.Success)?.data ?: return null
        if (raf.items.isEmpty()) return null
        val top = satir.optString("tip") == "top10"
        val id = satir.getString("id")
        return raf.copy(
            addonId = if (top) TOP10 else RAF,
            catalogId = id,
            catalogName = satir.getString("ad"),
            items = raf.items.take(if (top) 10 else 20) + tumuKarti(id, raf.items.first().type),
            hasMore = false,
            supportsSkip = false
        )
    }

    /** Raf sonundaki kart; kumandayla tam ekran listeyi açar. */
    private fun tumuKarti(id: String, tur: ContentType) = MetaPreview(
        id = "$TUMU$id",
        type = tur,
        name = "Tümünü Aç  ➜",
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = null,
        genres = emptyList()
    )

    private fun klasor(satirId: String, k: JSONObject, platformlar: List<Platform>): CollectionFolder? {
        val filtre = k.getString("filtre")
        val deger = k.getString("deger")
        val gorsel = k.optString("gorsel")
        val ozel = k.optJSONArray("raflar")?.nesneler().orEmpty()
        val film = TmdbCollectionMediaType.MOVIE
        val dizi = TmdbCollectionMediaType.TV
        val kaynaklar = if (ozel.isNotEmpty()) {
            ozel.mapNotNull {
                kaynak(it.getString("ad"), tur(it.optString("tur")), it.getString("filtre"), it.getString("deger"),
                    "popularity.desc", null, platformlar)
            }
        } else if (filtre == "platform") {
            listOfNotNull(
                kaynak("Yeni Filmler", film, filtre, deger, "primary_release_date.desc", null, platformlar),
                kaynak("Yeni Diziler", dizi, filtre, deger, "first_air_date.desc", null, platformlar),
                kaynak("Popüler Filmler", film, filtre, deger, "popularity.desc", null, platformlar),
                kaynak("Popüler Diziler", dizi, filtre, deger, "popularity.desc", null, platformlar),
                kaynak("Yüksek Puanlı Filmler", film, filtre, deger, "vote_average.desc", 100, platformlar),
                kaynak("Yüksek Puanlı Diziler", dizi, filtre, deger, "vote_average.desc", 100, platformlar)
            )
        } else {
            // Tür kimlikleri film ve dizide farklıdır; dizi karşılığı yoksa dizi rafı eklenmez
            val diziDegeri = if (filtre == "tur") k.optString("dizideger").ifBlank { null } else deger
            listOfNotNull(
                kaynak("Popüler Filmler", film, filtre, deger, "popularity.desc", null, platformlar),
                diziDegeri?.let { kaynak("Popüler Diziler", dizi, filtre, it, "popularity.desc", null, platformlar) }
            )
        }
        if (kaynaklar.isEmpty()) return null
        val kapak = when {
            gorsel.startsWith("http") -> gorsel
            gorsel.isNotBlank() -> "file:///android_asset/platformlar/$gorsel-cover.webp"
            filtre == "platform" -> platformlar.firstOrNull { it.esit(deger) }?.logo
            else -> null
        }
        return CollectionFolder(
            id = "$ON_EK$satirId-${k.getString("id")}",
            title = k.getString("ad"),
            coverImageUrl = kapak,
            focusGifUrl = gorsel.takeIf { it.isNotBlank() && !it.startsWith("http") }
                ?.let { "file:///android_asset/platformlar/$it-focus.webp" },
            tileShape = PosterShape.LANDSCAPE,
            hideTitle = kapak != null,
            sources = kaynaklar
        )
    }

    /** Satırın sonundaki ok kartı: her klasörü ayrı raf olarak tam ekranda açar. */
    private fun tumuKlasoru(satir: JSONObject, platformlar: List<Platform>): CollectionFolder? {
        val kaynaklar = satir.getJSONArray("klasorler").nesneler().flatMap { k ->
            val filtre = k.optString("filtre")
            val deger = k.optString("deger")
            val diziDegeri = if (filtre == "tur") k.optString("dizideger").ifBlank { null } else deger
            listOfNotNull(
                runCatching {
                    kaynak("${k.getString("ad")} · Film", TmdbCollectionMediaType.MOVIE, filtre, deger,
                        "popularity.desc", null, platformlar)
                }.getOrNull(),
                diziDegeri?.let {
                    runCatching {
                        kaynak("${k.getString("ad")} · Dizi", TmdbCollectionMediaType.TV, filtre, it,
                            "popularity.desc", null, platformlar)
                    }.getOrNull()
                }
            )
        }
        if (kaynaklar.isEmpty()) return null
        return CollectionFolder(
            id = "$ON_EK${satir.getString("id")}-tumu",
            title = "Tümünü Aç",
            coverEmoji = "➜",
            tileShape = PosterShape.LANDSCAPE,
            sources = kaynaklar
        )
    }

    private fun tur(ad: String) =
        if (ad == "dizi") TmdbCollectionMediaType.TV else TmdbCollectionMediaType.MOVIE

    private fun kaynak(
        ad: String,
        tur: TmdbCollectionMediaType,
        filtre: String,
        deger: String,
        sirala: String,
        oy: Int?,
        platformlar: List<Platform>
    ): TmdbCollectionSource? {
        val sinir = LocalDate.now().toString().takeIf { sirala.endsWith("date.desc") }
        val temel = TmdbCollectionFilters(releaseDateLte = sinir, voteCountGte = oy)
        val suzgec = when (filtre) {
            "platform" -> {
                val p = platformlar.firstOrNull { it.esit(deger) }
                val id = p?.id ?: deger.toIntOrNull() ?: return null
                // Türkiye'de olmayan platformlar için ABD kataloğu kullanılır
                temel.copy(withWatchProviders = id.toString(), watchRegion = p?.bolge ?: "US")
            }
            "tur" -> temel.copy(withGenres = deger)
            "dil" -> temel.copy(withOriginalLanguage = deger)
            "sirket" -> temel.copy(withCompanies = deger)
            "anahtar" -> temel.copy(withKeywords = (deger.toIntOrNull() ?: anahtarKimligi(deger) ?: return null).toString())
            else -> return null
        }
        return TmdbCollectionSource(
            sourceType = TmdbCollectionSourceType.DISCOVER,
            title = ad,
            mediaType = tur,
            sortBy = sirala,
            filters = suzgec
        )
    }

    private class Platform(val id: Int, val ad: String, val logo: String?, val bolge: String) {
        fun esit(deger: String) = id.toString() == deger || ad.equals(deger, ignoreCase = true)
    }

    private fun platformListesi(): List<Platform> = listOf("TR", "US").flatMap { bolge ->
        listOf("movie", "tv").flatMap { tur ->
            runCatching {
                tmdb("watch/providers/$tur?watch_region=$bolge").nesneler().map {
                    Platform(
                        it.getInt("provider_id"),
                        it.getString("provider_name"),
                        it.optString("logo_path").takeIf { yol -> yol.startsWith("/") }
                            ?.let { yol -> "https://image.tmdb.org/t/p/original$yol" },
                        bolge
                    )
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun anahtarKimligi(ad: String): Int? = prefs.getInt("anahtar_$ad", 0).takeIf { it > 0 }
        ?: runCatching {
            val sonuclar = tmdb("search/keyword?query=" + URLEncoder.encode(ad, "UTF-8")).nesneler()
            (sonuclar.firstOrNull { it.getString("name").equals(ad, ignoreCase = true) } ?: sonuclar.firstOrNull())
                ?.getInt("id")
                ?.also { prefs.edit().putInt("anahtar_$ad", it).apply() }
        }.getOrNull()

    private fun tmdb(yol: String): JSONArray = JSONObject(
        indir("https://api.themoviedb.org/3/$yol&api_key=${BuildConfig.TMDB_API_KEY}")
    ).getJSONArray("results")

    private fun indir(adres: String): String {
        val baglanti = URL(adres).openConnection() as HttpURLConnection
        baglanti.connectTimeout = 10_000
        baglanti.readTimeout = 15_000
        return try {
            baglanti.inputStream.bufferedReader().use { it.readText() }
        } finally {
            baglanti.disconnect()
        }
    }

    private fun JSONArray.nesneler() = (0 until length()).map { getJSONObject(it) }

    companion object {
        const val ON_EK = "darknes-"
        const val TOP10 = "darknes_top10"
        const val RAF = "darknes_raf"
        const val LISTE_ID = "${ON_EK}liste"
        const val TUMU = "darknes-tumu:"
        private const val LISTE =
            "https://raw.githubusercontent.com/darknesslord19/Nuvios/tv-arayuz/uzaktan/kategoriler.json"
    }
}
