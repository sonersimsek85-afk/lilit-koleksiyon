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
import com.lagradost.cloudstream3.fixUrlNull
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
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URLEncoder

class DiziFilmIzle : MainAPI() {
    override var mainUrl = "https://dizifilmizle.to"
    override var name = "DiziFilmİzle"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Filmler",
        "$mainUrl/turkce-dublaj-filmler" to "Türkçe Dublaj",
        "$mainUrl/turkce-altyazili-filmler" to "Türkçe Altyazılı",
        "$mainUrl/ulke/turkiye-hd" to "Yerli Filmler",
        "$mainUrl/kesfet" to "Keşfet",
        "$mainUrl/tur/bilim-kurgu" to "Bilim Kurgu Filmleri",
        "$mainUrl/tur/gizem" to "Gizem Filmleri",
        "$mainUrl/tur/gerilim" to "Gerilim Filmleri",
        "$mainUrl/tur/aksiyon" to "Aksiyon Filmleri",
        "$mainUrl/tur/dram" to "Dram Filmleri",
        "$mainUrl/tur/komedi" to "Komedi Filmleri",
        "$mainUrl/tur/suc" to "Suç Filmleri",
        "$mainUrl/tur/fantastik" to "Fantastik Filmler",
        "$mainUrl/tur/macera" to "Macera Filmleri",
        "$mainUrl/tur/korku" to "Korku Filmleri",
        "$mainUrl/tur/animasyon" to "Animasyon Filmleri",
        "$mainUrl/tur/belgesel" to "Belgesel Filmleri"
    )

    private val filmRegex = Regex("^(?:https://dizifilmizle\\.to)?(/film/[^/?#]+)")

    private fun parseFilms(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("a[href]").forEach { a ->
            val raw = a.attr("href")
            val m = filmRegex.find(raw) ?: return@forEach
            val path = m.groupValues[1]
            val href = "$mainUrl$path"
            if (!seen.add(href)) return@forEach
            val title = a.attr("title").trim().ifBlank { a.attr("aria-label").trim() }.ifBlank { a.text().trim() }
                .ifBlank { a.selectFirst("img")?.attr("alt")?.trim().orEmpty() }
                .takeIf { it.isNotBlank() && it.length < 120 } ?: return@forEach
            var img = a.selectFirst("img")
            var par = a.parent()
            var depth = 0
            while (img == null && par != null && depth < 5) {
                img = par.selectFirst("img")
                par = par.parent()
                depth++
            }
            val rawPoster = img?.attr("src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
            val poster = rawPoster?.replace(Regex("\\.avif(\\?.*)?$"), ".jpg")
            var scope: org.jsoup.nodes.Element? = a
            var up = 0
            while (scope != null && scope.select("span.dynamic-island").isEmpty() && up < 6) {
                scope = scope.parent()
                up++
            }
            val score = scope?.select("span.dynamic-island")
                ?.map { it.text().trim() }
                ?.firstOrNull { it.toDoubleOrNull() != null }
            out.add(newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
                this.score = Score.from10(score)
            })
        }
        return out
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(list = HomePageList(request.name, emptyList()), hasNext = false)
        val doc = app.get(request.data, headers = LILIT_HEADERS).document
        val items = parseFilms(doc)
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val text = app.get(
                "$mainUrl/api/search?q=$enc",
                headers = LILIT_HEADERS + mapOf("X-Requested-With" to "XMLHttpRequest", "Accept" to "application/json")
            ).text
            val arr = JSONObject(text).optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<SearchResponse>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").ifBlank { o.optString("original_title") }.trim()
                val slug = o.optString("slug").trim()
                if (title.isBlank() || slug.isBlank()) continue
                val isSeries = o.optString("content_type").equals("series", ignoreCase = true)
                val href = "$mainUrl/${if (isSeries) "dizi" else "film"}/$slug"
                val poster = o.optString("poster_url").takeIf { it.isNotBlank() }
                    ?.replace(Regex("\\.avif(\\?.*)?$"), ".jpg")
                val score = o.optDouble("imdb_rating", 0.0).takeIf { it > 0.0 }
                val year = o.optInt("start_year", 0).takeIf { it > 0 }
                if (isSeries) {
                    out.add(newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                        this.posterUrl = poster
                        this.score = Score.from10(score)
                        this.year = year
                    })
                } else {
                    out.add(newMovieSearchResponse(title, href, TvType.Movie) {
                        this.posterUrl = poster
                        this.score = Score.from10(score)
                        this.year = year
                    })
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val html = doc.html()
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" |")?.trim()
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?.replace(Regex("\\.avif(\\?.*)?$"), ".jpg")
        val plot = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?: doc.selectFirst("meta[name=description]")?.attr("content")
        val year = Regex("\\((\\d{4})\\)").find(doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty())
            ?.groupValues?.get(1)?.toIntOrNull()
        val rating = Regex("\"ratingValue\"\\s*:\\s*\"?([0-9]+(?:[.,][0-9]+)?)").find(html)?.groupValues?.get(1)
            ?: Regex("\"imdb_rating\"\\s*:\\s*\"?([0-9]+(?:[.,][0-9]+)?)").find(html)?.groupValues?.get(1)
            ?: Regex("\"rating\"\\s*:\\s*\"?([0-9]+(?:[.,][0-9]+)?)").find(html)?.groupValues?.get(1)
            ?: Regex("\"vote_average\"\\s*:\\s*\"?([0-9]+(?:[.,][0-9]+)?)").find(html)?.groupValues?.get(1)
        val cleanRating = rating?.replace(",", ".")
        val isEpisode = url.contains("/bolum-")
        if (url.contains("/dizi/") && !isEpisode) {
            val episodes = linkedMapOf<String, Episode>()
            doc.select("a[href*='/sezon-'][href*='/bolum-']").forEach { a ->
                val href = fixUrlNull(a.attr("href")) ?: return@forEach
                val m = Regex("/sezon-(\\d+)/bolum-(\\d+)").find(href) ?: return@forEach
                val s = m.groupValues[1].toIntOrNull() ?: return@forEach
                val e = m.groupValues[2].toIntOrNull() ?: return@forEach
                if (!episodes.containsKey(href)) {
                    episodes[href] = newEpisode(href) {
                        this.name = "$s. Sezon $e. Bölüm"
                        this.season = s
                        this.episode = e
                    }
                }
            }
            if (episodes.isNotEmpty()) {
                return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes.values.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.year = year
                    this.score = Score.from10(cleanRating)
                }
            }
        }
        return newMovieLoadResponse(title, url, if (isEpisode) TvType.TvSeries else TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.score = Score.from10(cleanRating)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val html = app.get(data, headers = LILIT_HEADERS, referer = "$mainUrl/").text
        val raw = html.replace("\\/", "/").replace("\\\"", "\"")
        val embeds = linkedSetOf<String>()
        val patterns = listOf(
            Regex("\\\\\"embed_player_url_[12]\\\\\":\\\\\"([^\"\\\\]+)"),
            Regex("\"embed_player_url_[12]\"\\s*:\\s*\"([^\"]+)\"")
        )
        patterns.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }
            ?.replace("\\/", "/")?.takeIf { it.startsWith("http") }?.let { embeds.add(it) }
        // Yeni sablon: film verisindeki "parts" dizisinde embed adresi url alaninda gelir.
        Regex("\"parts\"\\s*:\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL).find(raw)?.groupValues?.get(1)?.let { parts ->
            Regex("\"url\"\\s*:\\s*\"(https?://[^\"]+)\"").findAll(parts).forEach { m ->
                val u = m.groupValues[1].replace("\\/", "/")
                if (u.startsWith("http")) embeds.add(u)
            }
        }
        val known = embeds.toList()
        Regex("https?://vidmixi\\.com/embed/[A-Za-z0-9]+").findAll(raw).forEach { m ->
            if (!m.value.contains("\\\\")) embeds.add(m.value)
        }
        if (embeds.isEmpty()) return false
        var found = false
        for (embed in embeds.take(6)) {
            if (embed.contains("vidmixi")) {
                if (handleVidmixi(embed, callback)) found = true
            } else {
                try {
                    if (loadExtractor(embed, "$mainUrl/", subtitleCallback, callback)) found = true
                } catch (_: Exception) {
                }
            }
        }
        return found
    }

    private suspend fun handleVidmixi(embedUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
        return try {
            val html = app.get(embedUrl, headers = LILIT_HEADERS, referer = "$mainUrl/").text
            val m = Regex("bePlayer\\('([^']+)',\\s*'([^']+)'\\)").find(html) ?: return false
            val pass = m.groupValues[1]
            val payload = JSONObject(m.groupValues[2].replace("\\/", "/"))
            val decrypted = DiziFilmIzleCrypto.decryptCryptoJsJson(
                pass, payload.optString("ct"), payload.optString("iv"), payload.optString("s")
            ) ?: return false
            val j = JSONObject(decrypted)
            val video = j.optString("video_location").takeIf { it.isNotBlank() } ?: return false
            val videoUrl = if (video.startsWith("//")) "https:$video" else video
            callback.invoke(newExtractorLink(
                source = name,
                name = name,
                url = videoUrl,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = "https://vidmixi.com/"
                this.quality = Qualities.Unknown.value
                this.headers = mapOf("Referer" to "https://vidmixi.com/", "User-Agent" to LILIT_UA)
            })
            true
        } catch (_: Exception) {
            false
        }
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
