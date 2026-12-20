@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package com.btcozum.btvault

import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Anizium (anizium.co) — katalog, arama, bölüm listesi sitedeki herkese açık API'den okunur.
 * Oynatma bağlantıları Anizium oturumu (üyelik) istediği için oturumsuz cihazda video açılamaz.
 */
class Anizium : MainAPI() {
    override var mainUrl = "https://anizium.co"
    override var name = "Anizium"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)

    private val apiUrl = "https://api.anizium.co"

    override val mainPage = mainPageOf(
        "special:Popüler" to "Popüler",
        "special:Öne Çıkanlar" to "Öne Çıkanlar",
        "catalog:series" to "Tüm Animeler",
        "catalog:movie" to "Tüm Anime Filmleri",
        "special:Anime Filmler" to "Anime Filmler",
        "special:Anizium'da Yeni İçerikler" to "Yeni İçerikler",
        "special:Türkçe Dublaj" to "Türkçe Dublaj",
        "special:Fantastik ve Doğaüstü Temalı" to "Fantastik ve Doğaüstü",
        "special:Romantik" to "Romantik Animeler",
        "special:Bilim Kurgu" to "Bilim Kurgu",
        "special:Macera Animeleri" to "Macera Animeleri",
        "special:Aksiyon Severler Buraya" to "Aksiyon Animeleri",
        "special:Psikolojik Animeler" to "Psikolojik Animeler",
        "special:Sizi Kahkahaya Boğacak Animeler" to "Komedi Animeleri",
        "special:Duygusal Animeler" to "Duygu Yüklü Animeler"
    )

    private fun xorHex(text: String, key: String): String {
        val t = text.toByteArray(Charsets.UTF_8)
        val k = key.toByteArray(Charsets.UTF_8)
        val out = ByteArray(t.size) { i -> (t[i].toInt() xor k[i % k.size].toInt()).toByte() }
        return out.joinToString("") { "%02x".format(it) }
    }

    private fun cfControl(): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Istanbul"), Locale.US)
        val weekday = cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.US).lowercase(Locale.US)
        val key = "hlxjl1c2w281ax473rt1ofgrvhyjvi_$weekday"
        val chars = "0123456789abcdefghijklmnopqrstuvwxyz"
        val rnd = (1..6).map { chars[(Math.random() * chars.length).toInt()] }.joinToString("")
        return xorHex("{\"$rnd\":${System.currentTimeMillis()}}", key)
    }

    private fun apiHeaders(): Map<String, String> = mapOf(
        "Cf-Control" to cfControl(),
        "device" to "browser",
        "user-session" to "null",
        "user-profile" to "null",
        "language" to "tr",
        "site" to "main",
        "Accept" to "application/json",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/",
        "User-Agent" to LILIT_UA
    )

    private suspend fun apiGet(path: String, params: Map<String, String> = emptyMap()): JSONObject? {
        val q = if (params.isEmpty()) "" else "?" + params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        return try {
            JSONObject(app.get("$apiUrl$path$q", headers = apiHeaders()).text)
        } catch (_: Exception) {
            null
        }
    }

    private fun itemUrl(id: String) = "$mainUrl/anime/$id"

    private fun parseItem(o: JSONObject): SearchResponse? {
        val id = o.optString("ID").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val title = o.optString("name_tr").takeIf { it.isNotBlank() && it != "null" }
            ?: o.optString("name").takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val poster = o.optString("poster").takeIf { it.isNotBlank() && it != "null" }
            ?: o.optString("logo").takeIf { it.isNotBlank() && it != "null" }
        val isMovie = o.optString("type") == "movie"
        return newAnimeSearchResponse(title, itemUrl(id), if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = poster
        }
    }

    private fun parseList(arr: JSONArray?): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        if (arr == null) return out
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val item = parseItem(o) ?: continue
            if (seen.add(item.url)) out.add(item)
        }
        return out
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(request.name, emptyList())
        val sel = request.data
        val items: List<SearchResponse> = when {
            sel.startsWith("catalog:") -> {
                val type = sel.removePrefix("catalog:")
                parseList(apiGet("/page/catalog", mapOf("id" to type, "type" to "type", "page" to "1"))?.optJSONObject("page")?.optJSONArray("data"))
            }
            sel.startsWith("special:") -> {
                val wanted = sel.removePrefix("special:")
                val home = apiGet("/page/home")
                val lists = home?.optJSONArray("special_list")
                var found: JSONArray? = null
                if (lists != null) {
                    for (i in 0 until lists.length()) {
                        val row = lists.optJSONObject(i) ?: continue
                        if (row.optString("name") == wanted) {
                            found = row.optJSONArray("data")
                            break
                        }
                    }
                }
                parseList(found)
            }
            else -> emptyList()
        }
        return newHomePageResponse(HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val res = apiGet("/page/search", mapOf("value" to query, "page" to "1")) ?: return emptyList()
        return parseList(res.optJSONObject("page")?.optJSONArray("data"))
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val id = url.substringAfter("/anime/").substringBefore("?").substringBefore("/").trim()
            .takeIf { it.isNotBlank() } ?: return null
        val data = apiGet("/anime/get", mapOf("id" to id))?.optJSONObject("data") ?: return null
        val title = data.optString("name_tr").takeIf { it.isNotBlank() && it != "null" }
            ?: data.optString("name").takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val poster = data.optString("poster").takeIf { it.isNotBlank() && it != "null" }
            ?: data.optString("logo").takeIf { it.isNotBlank() && it != "null" }
        val plot = data.optString("overview").takeIf { it.isNotBlank() && it != "null" }
            ?: data.optString("overview_short").takeIf { it.isNotBlank() && it != "null" }
        val year = data.optString("release_year").toIntOrNull()
        val scoreVal = listOf("imdb_point", "tmdb_point", "mal_point", "anilist_point")
            .map { data.optString(it) }
            .firstOrNull { it.isNotBlank() && it != "null" && it.toDoubleOrNull() != null }
        val score = scoreVal?.let { Score.from10(it.toDouble()) }
        val tags = mutableListOf<String>()
        data.optJSONArray("genre")?.let { g ->
            for (i in 0 until g.length()) {
                val n = g.optJSONObject(i)?.optString("name") ?: continue
                if (n.isNotBlank()) tags.add(n)
            }
        }
        // AniArşiv türlerindeki "Shounen" gibi yabancı etiketleri Türkçeleştir.
        val trTags = tags.map { if (it.equals("Shounen", ignoreCase = true)) "Gençlere Yönelik" else it }

        val isMovie = data.optString("type") == "movie"
        if (isMovie) {
            return newMovieLoadResponse(title, url, TvType.AnimeMovie, "$url?season=0&episode=0") {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.score = score
                this.tags = trTags
            }
        }

        val episodes = mutableListOf<Episode>()
        val seasons = data.optJSONArray("seasons")
        if (seasons != null) {
            for (i in 0 until seasons.length()) {
                val season = seasons.optJSONObject(i) ?: continue
                val seasonNo = season.optInt("number", i + 1)
                val eps = season.optJSONArray("episodes") ?: continue
                for (j in 0 until eps.length()) {
                    val ep = eps.optJSONObject(j) ?: continue
                    val epNo = ep.optInt("number", j + 1)
                    val href = "$mainUrl/anime/$id?season=$seasonNo&episode=$epNo"
                    val epName = ep.optString("name").takeIf { it.isNotBlank() && it != "null" }
                    episodes.add(newEpisode(href) {
                        this.name = epName ?: "${seasonNo}. Sezon ${epNo}. Bölüm"
                        this.season = seasonNo
                        this.episode = epNo
                        this.posterUrl = poster
                    })
                }
            }
        }
        return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.score = score
            this.tags = trTags
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // Anizium video kaynaklarını yalnız üye oturumuyla veriyor (oturumsuz istek 401 döner).
        return false
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
