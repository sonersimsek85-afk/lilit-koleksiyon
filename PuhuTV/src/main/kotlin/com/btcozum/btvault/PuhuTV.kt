@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.btcozum.btvault

import com.lagradost.cloudstream3.Episode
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
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * PuhuTV (puhutv.com) resmi katalog ve oynatma API'si uzerinden calisir.
 * Arama: appservice.puhutv.com/search/search
 * Detay: puhutv.com/api/slug/{slug} -> sezon/bolum -> dygvideo video_info -> HLS
 */
class PuhuTV : MainAPI() {
    override var mainUrl = "https://puhutv.com"
    override var name = "PuhuTV"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val hasDownloadSupport = false
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    override val mainPage = mainPageOf(
        "one-cikanlar" to "Öne Çıkanlar",
        "orijinal" to "puhutv Orijinal",
        "diziler" to "Diziler",
        "filmler" to "Filmler"
    )

    companion object {
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
        private const val SECRET = "NtvApiSecret2014*"

        @Volatile
        private var homeCache: Pair<Long, String>? = null

        private val ratingCache = ConcurrentHashMap<String, Float>()
    }

    private data class Card(
        val title: String,
        val url: String,
        val poster: String?,
        val year: Int?,
        val isSeries: Boolean,
        val score: Float?
    )

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun fixImage(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        return when {
            s.startsWith("//") -> "https:$s"
            s.startsWith("http") -> s
            else -> "https://$s"
        }
    }

    private fun headersJson(referer: String = "$mainUrl/"): Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Accept" to "application/json, text/plain, */*",
        "Accept-Language" to "tr-TR,tr;q=0.9",
        "Referer" to referer
    )

    private suspend fun getJson(url: String, referer: String = "$mainUrl/"): JSONObject? {
        return try {
            JSONObject(app.get(url, headers = headersJson(referer)).text)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun homeHtml(): String? {
        val now = System.currentTimeMillis()
        homeCache?.let { if (now - it.first < 5 * 60_000L) return it.second }
        return try {
            val text = app.get(
                "$mainUrl/",
                headers = mapOf(
                    "User-Agent" to UA,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "tr-TR,tr;q=0.9",
                    "Referer" to "$mainUrl/"
                )
            ).text
            if (text.contains("__NEXT_DATA__")) {
                homeCache = now to text
                text
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun homeContainers(html: String): List<JSONObject> {
        return try {
            val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
                .find(html) ?: return emptyList()
            val root = JSONObject(m.groupValues[1])
            val data = root.optJSONObject("props")
                ?.optJSONObject("pageProps")
                ?.optJSONObject("data")
                ?.optJSONObject("data")
                ?: return emptyList()
            val items = data.optJSONArray("container_items") ?: return emptyList()
            val out = mutableListOf<JSONObject>()
            for (i in 0 until items.length()) {
                items.optJSONObject(i)?.let { out.add(it) }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun containerItems(container: JSONObject?): List<JSONObject> {
        val arr = container?.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(it) }
        }
        return out
    }

    private fun itemToCard(item: JSONObject): Card? {
        val type = item.optString("type")
        if (type != "title_serie" && type != "title_movie") return null
        val title = item.optString("name").trim()
        if (title.isEmpty()) return null
        val meta = item.optJSONObject("meta") ?: JSONObject()
        val slug = meta.optString("slug").ifBlank {
            item.optString("slug_path").ifBlank {
                item.optString("web_url").substringAfter("puhutv.com/", "").trim('/')
            }
        }
        if (slug.isBlank()) return null
        val url = if (slug.startsWith("http")) slug else "$mainUrl/$slug"
        val poster = fixImage(
            item.optString("image_vertical_mobile").ifBlank {
                item.optString("image").ifBlank { meta.optString("image") }
            }
        )
        val year = meta.optString("productionDate").toIntOrNull()?.takeIf { it in 1880..2100 }
        val score = meta.optString("imdb_score").replace(",", ".").toFloatOrNull()?.takeIf { it > 0f }
        return Card(title, url, poster, year, type == "title_serie", score)
    }

    private suspend fun ratingLookup(title: String, year: Int?, isSeries: Boolean): Float? {
        val key = "${title.lowercase()}|${year ?: 0}|${if (isSeries) "tv" else "movie"}"
        ratingCache[key]?.let { return it }
        try {
            val q = if (year != null && year > 1900) "$title $year" else title
            val sugUrl = "https://v3.sg.media-imdb.com/suggestion/t/${enc(q)}.json"
            val sug = JSONObject(app.get(sugUrl, headers = mapOf("User-Agent" to UA, "Accept" to "application/json")).text)
            val d = sug.optJSONArray("d") ?: return null
            var imdbId: String? = null
            for (i in 0 until minOf(d.length(), 8)) {
                val o = d.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (!id.startsWith("tt")) continue
                val y = o.optInt("y", 0)
                if (year == null || year <= 1900 || y == 0 || kotlin.math.abs(y - year) <= 1) {
                    imdbId = id
                    break
                }
            }
            if (imdbId == null) return null
            val kind = if (isSeries) "series" else "movie"
            val metaText = app.get(
                "https://v3-cinemeta.strem.io/meta/$kind/$imdbId.json",
                headers = mapOf("User-Agent" to UA, "Accept" to "application/json")
            ).text
            val meta = JSONObject(metaText).optJSONObject("meta") ?: return null
            val rating = meta.optString("imdbRating").toFloatOrNull()?.takeIf { it > 0f }
            if (rating != null) ratingCache[key] = rating
            return rating
        } catch (_: Exception) {
            return null
        }
    }

    private suspend fun enrichCards(cards: List<Card>): List<SearchResponse> {
        val scores = arrayOfNulls<Float>(cards.size)
        val missing = cards.indices.filter { cards[it].score == null }
        val chunks = missing.chunked(8)
        for (chunk in chunks) {
            val found = coroutineScope {
                chunk.map { idx ->
                    async {
                        val c = cards[idx]
                        idx to ratingLookup(c.title, c.year, c.isSeries)
                    }
                }.awaitAll()
            }
            for ((idx, value) in found) scores[idx] = value
        }
        return cards.mapIndexed { idx, card ->
            val score = card.score ?: scores[idx]
            if (card.isSeries) {
                newTvSeriesSearchResponse(card.title, card.url, TvType.TvSeries) {
                    this.posterUrl = card.poster
                    this.year = card.year
                    this.score = score?.let { Score.from10(it) }
                }
            } else {
                newMovieSearchResponse(card.title, card.url, TvType.Movie) {
                    this.posterUrl = card.poster
                    this.year = card.year
                    this.score = score?.let { Score.from10(it) }
                }
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(request.name, emptyList(), false)
        val html = homeHtml() ?: return newHomePageResponse(request.name, emptyList(), false)
        val containers = homeContainers(html)

        val rawItems: List<JSONObject> = when (request.data) {
            "one-cikanlar" -> {
                val target = containers.firstOrNull {
                    it.optString("display_name").equals("ÖNE ÇIKANLAR", ignoreCase = true)
                } ?: containers.firstOrNull { c ->
                    containerItems(c).any { (it.optString("type")).startsWith("title_") }
                }
                containerItems(target).take(24)
            }
            "orijinal" -> {
                val exact = containers.firstOrNull {
                    val dn = it.optString("display_name")
                    dn.contains("ORİJİNAL", ignoreCase = true) || dn.contains("ORIJINAL", ignoreCase = true)
                }
                if (exact != null) containerItems(exact).take(24)
                else containers.flatMap { containerItems(it) }
                    .filter { (it.optJSONObject("meta")?.optBoolean("is_original", false) == true) }
                    .distinctBy { (it.optJSONObject("meta") ?: JSONObject()).optString("slug") }
                    .take(24)
            }
            "diziler" -> containers.flatMap { containerItems(it) }
                .filter { it.optString("type") == "title_serie" }
                .distinctBy { (it.optJSONObject("meta") ?: JSONObject()).optString("slug") }
                .take(36)
            "filmler" -> containers.flatMap { containerItems(it) }
                .filter { it.optString("type") == "title_movie" }
                .distinctBy { (it.optJSONObject("meta") ?: JSONObject()).optString("slug") }
                .take(36)
            else -> emptyList()
        }

        val cards = rawItems.mapNotNull { itemToCard(it) }.distinctBy { it.url }
        val result = enrichCards(cards)
        return newHomePageResponse(request.name, result, false)
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        val url = "https://appservice.puhutv.com/search/search?query=${enc(query)}&v=2&source=web"
        val root = getJson(url) ?: return emptyList()
        val data = root.optJSONArray("data") ?: return emptyList()
        val flat = mutableListOf<JSONObject>()
        for (i in 0 until data.length()) {
            val entry = data.optJSONObject(i) ?: continue
            val inner: JSONArray? = entry.optJSONArray("data")
            if (inner != null) {
                for (j in 0 until inner.length()) inner.optJSONObject(j)?.let { flat.add(it) }
            } else {
                flat.add(entry)
            }
        }
        val cards = flat.mapNotNull { itemToCard(it) }.distinctBy { it.url }.take(24)
        return enrichCards(cards)
    }

    private fun imageFrom(obj: JSONObject?, key: String): String? {
        val block = obj?.optJSONObject(key) ?: return null
        return fixImage(block.optString("main"))
    }

    override suspend fun load(url: String): LoadResponse? {
        val slug = url.trimEnd('/').substringAfterLast("/")
        if (slug.isBlank()) return null
        val detail = getJson("$mainUrl/api/slug/$slug", "$mainUrl/$slug")?.optJSONObject("data") ?: return null
        val title = detail.optString("name").trim()
        if (title.isEmpty()) return null
        val images = detail.optJSONObject("images")
        val poster = imageFrom(images, "vertical_thumbnail")
            ?: imageFrom(images, "horizontal_thumbnail")
            ?: imageFrom(images, "wide")
        val year = detail.optString("released_at").toIntOrNull()?.takeIf { it in 1880..2100 }
        val plot = detail.optString("description").ifBlank { detail.optString("short_description") }.trim()
        val tags = mutableListOf<String>()
        detail.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val name = arr.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                if (name.isNotEmpty()) tags.add(name)
            }
        }
        val isMovie = detail.optBoolean("is_movie", false)
        val score = ratingLookup(title, year, !isMovie)
        val recommendations = mutableListOf<SearchResponse>()

        if (isMovie) {
            val watchSlug = detail.optString("to_watch_asset_slug_path").ifBlank {
                detail.optJSONArray("assets")?.optJSONObject(0)?.optString("slug_path").orEmpty()
            }.ifBlank { slug }
            return newMovieLoadResponse(title, url, TvType.Movie, watchSlug) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = score?.let { Score.from10(it) }
                this.recommendations = recommendations
            }
        }

        val seasons = detail.optJSONArray("seasons")
        val sorted = mutableListOf<JSONObject>()
        if (seasons != null) {
            for (i in 0 until seasons.length()) seasons.optJSONObject(i)?.let { sorted.add(it) }
        }
        sorted.sortBy { it.optInt("position", 0) }
        val episodes = mutableListOf<Episode>()
        for (season in sorted) {
            val sid = season.optString("id").ifBlank { season.optInt("id").toString() }
            if (sid.isBlank() || sid == "0") continue
            val seasonNum = season.optInt("position", 1).takeIf { it > 0 } ?: 1
            var page = 1
            while (page <= 30) {
                val data = getJson(
                    "$mainUrl/api/seasons/$sid/episodes?e_page=$page&e_per=100",
                    "$mainUrl/"
                )?.optJSONObject("data") ?: break
                val arr = data.optJSONArray("episodes") ?: break
                for (i in 0 until arr.length()) {
                    val ep = arr.optJSONObject(i) ?: continue
                    val asset = ep.optJSONArray("assets")?.optJSONObject(0)
                    val watchSlug = asset?.optString("slug_path").orEmpty()
                        .ifBlank { ep.optString("slug_path") }
                    if (watchSlug.isBlank()) continue
                    val epNum = ep.optInt("position", 0).takeIf { it > 0 }
                        ?: asset?.optInt("episode_number", 0)?.takeIf { it > 0 }
                        ?: (i + 1)
                    val epName = ep.optString("name").trim().ifBlank { "$epNum. Bölüm" }
                    val still = imageFrom(ep.optJSONObject("images"), "wide") ?: poster
                    val desc = ep.optString("short_description").trim()
                    episodes.add(newEpisode(watchSlug) {
                        this.name = epName
                        this.season = seasonNum
                        this.episode = epNum
                        this.posterUrl = still
                        this.description = desc
                    })
                }
                val hasMore = data.optBoolean("has_more", false)
                if (!hasMore) break
                page++
            }
        }

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes.distinctBy { it.data }) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.tags = tags
            this.score = score?.let { Score.from10(it) }
            this.recommendations = recommendations
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val watchSlug = data.trim().trim('/').substringAfterLast("/")
        if (watchSlug.isBlank()) return false
        val watch = getJson("$mainUrl/api/slug/$watchSlug", "$mainUrl/$watchSlug")?.optJSONObject("data")
            ?: return false
        val videoId = watch.optString("video_id").trim().ifBlank {
            watch.optJSONArray("assets")?.optJSONObject(0)?.optString("video_id")?.trim().orEmpty()
        }
        if (videoId.isBlank()) return false
        val dygUrl = "https://dygvideo.dygdigital.com/api/video_info?akamai=true&PublisherId=29" +
            "&ReferenceId=${enc(videoId)}&SecretKey=${enc(SECRET)}"
        val dyg = getJson(dygUrl, "$mainUrl/$watchSlug")?.optJSONObject("data") ?: return false
        val flavors = dyg.optJSONObject("flavors") ?: return false
        val master = flavors.optString("hls").trim().ifBlank {
            flavors.optJSONObject("0")?.optString("file_url_1")?.trim().orEmpty()
        }
        val streamUrl = when {
            master.startsWith("//") -> "https:$master"
            master.startsWith("http") -> master
            else -> return false
        }
        callback.invoke(
            newExtractorLink(
                source = name,
                name = "$name - HLS",
                url = streamUrl,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = "$mainUrl/"
                this.quality = Qualities.Unknown.value
                this.headers = mapOf("Referer" to "$mainUrl/", "User-Agent" to UA)
            }
        )
        return true
    }
}
