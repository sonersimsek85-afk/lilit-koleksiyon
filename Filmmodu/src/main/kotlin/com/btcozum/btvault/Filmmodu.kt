@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package com.btcozum.btvault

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
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class Filmmodu : MainAPI() {
    override var mainUrl = "https://filmmodu.cc"
    override var name = "Filmmodu"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Movie)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Filmler",
        "$mainUrl/populer-filmler" to "Popüler Filmler",
        "$mainUrl/trend-filmler" to "Yükselen Filmler",
        "$mainUrl/imdb-puani-yuksek-filmler" to "IMDb En Yüksek 100",
        "$mainUrl/filmizle/turkce-dublaj-filmler-izle" to "Türkçe Dublaj",
        "$mainUrl/filmizle/turkce-altyazili-filmler-izle" to "Türkçe Altyazılı",
        "$mainUrl/yabanci-filmler-izle-hd" to "Yabancı Filmler",
        "$mainUrl/filmizle/bilim-kurgu-filmleri-izle" to "Bilim Kurgu Filmleri",
        "$mainUrl/filmizle/gizem-filmleri-izle" to "Gizem Filmleri",
        "$mainUrl/filmizle/gerilim-filmleri-hd-izle" to "Gerilim Filmleri",
        "$mainUrl/filmizle/aksiyon-filmleri-izle" to "Aksiyon Filmleri",
        "$mainUrl/filmizle/dram-filmleri-izle" to "Dram Filmleri",
        "$mainUrl/filmizle/komedi-filmleri-hd-izle" to "Komedi Filmleri",
        "$mainUrl/filmizle/suc-filmleri-izle" to "Suç Filmleri",
        "$mainUrl/filmizle/fantastik-filmler-izle" to "Fantastik Filmler",
        "$mainUrl/filmizle/macera-filmleri-izle" to "Macera Filmleri",
        "$mainUrl/filmizle/korku-filmleri-izle" to "Korku Filmleri",
        "$mainUrl/filmizle/animasyon-filmleri-izle" to "Animasyon Filmleri",
        "$mainUrl/filmizle/belgesel-filmleri-izle" to "Belgesel Filmleri"
    )

    private fun Element.toResult(): SearchResponse? {
        val a = selectFirst("a.image[href]") ?: selectFirst("a[href*='/film/']") ?: return null
        val href = a.attr("href").takeIf { it.isNotBlank() } ?: return null
        val title = selectFirst("h2")?.text()?.trim()
            ?: a.attr("title").substringBefore(" izle").trim().takeIf { it.isNotBlank() }
            ?: return null
        val poster = selectFirst("img.afis")?.attr("src")?.takeIf { it.isNotBlank() }
            ?: selectFirst("img")?.attr("src")
        val year = selectFirst(".box.year")?.text()?.trim()?.toIntOrNull()
        val score = selectFirst(".box.imdb")?.text()?.trim()
        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
            this.year = year
            this.score = Score.from10(score)
        }
    }

    private fun parseAltItems(doc: Document): List<SearchResponse> {
        return doc.select("li.tr-oge, li.im-oge").mapNotNull { li ->
            val href = li.selectFirst("h3 a[href]")?.attr("href")?.takeIf { it.isNotBlank() }
                ?: li.selectFirst("a.tr-afis[href]")?.attr("href")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = li.selectFirst("h3 a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: li.selectFirst("a.tr-afis")?.attr("title")?.substringBefore(" izle")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val img = li.selectFirst("img")
            val poster = img?.attr("src")?.takeIf { it.isNotBlank() } ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
            val rawScore = li.selectFirst(".im-puan b")?.text()?.trim()
                ?: li.selectFirst(".tr-chip.imdb")?.text()?.trim()
            val score = rawScore?.let { Regex("([0-9]+(?:[.,][0-9]+)?)").find(it)?.groupValues?.get(1) }
            val year = li.select(".tr-chip").map { it.text().trim() }.firstOrNull { Regex("^(19|20)\\d{2}$").matches(it) }?.toIntOrNull()
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.score = Score.from10(score?.replace(",", "."))
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) {
            return newHomePageResponse(list = HomePageList(request.name, emptyList()), hasNext = false)
        }
        val doc = try { app.get(request.data, headers = LILIT_HEADERS).document } catch (_: Exception) {
            return newHomePageResponse(list = HomePageList(request.name, emptyList()), hasNext = false)
        }
        val items = (doc.select("article.movie_box").mapNotNull { it.toResult() } + parseAltItems(doc)).distinctBy { it.url }
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        return try {
            val resp = app.post(
                "$mainUrl/arama/oneri",
                data = mapOf("q" to query),
                headers = LILIT_HEADERS + (mapOf(
                    "Accept" to "application/json",
                    "X-Requested-With" to "XMLHttpRequest",
                    "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8"
                )),
                referer = "$mainUrl/"
            ).text
            val root = JSONObject(resp)
            val out = mutableListOf<SearchResponse>()
            for (key in listOf("films", "series")) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    val url = o.optString("url").trim()
                    if (title.isBlank() || url.isBlank()) continue
                    out.add(newMovieSearchResponse(title, url, TvType.Movie) {
                        this.posterUrl = o.optString("poster").takeIf { it.isNotBlank() }
                        this.year = o.optInt("year").takeIf { it > 0 }
                        this.score = Score.from10(o.optDouble("rating").takeIf { it > 0.0 }?.toString())
                    })
                }
            }
            out.distinctBy { it.url }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val title = doc.selectFirst("h1 a")?.text()?.trim()
            ?: doc.selectFirst("h1")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" (")?.trim()
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?: doc.select("meta[name=description]").attr("content")
        val year = Regex("(\\d{4})").find(doc.selectFirst(".fl-kunye")?.text().orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val score = doc.selectFirst(".imdb, .box.imdb, .fl-imdb")?.text()?.trim()?.let { Regex("([0-9]+([.,][0-9]+)?)").find(it)?.groupValues?.get(1) }

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.score = Score.from10(score)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data, headers = LILIT_HEADERS).document
        val dataK = doc.selectFirst("#f_player")?.attr("data-k")?.takeIf { it.isNotBlank() } ?: return false
        val sources = try { JSONArray(dataK) } catch (_: Exception) { return false }

        var cookieCz: String? = null
        try {
            val cihazBody = JSONObject()
                .put("gpu", "Mozilla WebKit")
                .put("dokunma", 1)
                .toString()
            val cihazResp = app.post(
                "$mainUrl/cihaz",
                headers = LILIT_HEADERS + (mapOf(
                    "Accept" to "application/json",
                    "X-CSRF-TOKEN" to "",
                    "Content-Type" to "application/json"
                )),
                referer = data,
                requestBody = cihazBody.toRequestBody("application/json".toMediaType())
            )
            cookieCz = cihazResp.cookies["cz"]
        } catch (_: Exception) {
        }

        var resolved = false
        for (idx in 0 until sources.length()) {
            val s = sources.optJSONObject(idx) ?: continue
            if (s.has("y")) continue
            val body = JSONObject().put("i", s.optInt("i")).put("s", s.optString("s")).toString()
            val pxText = try {
                val headers = mutableMapOf(
                    "Accept" to "application/json",
                    "X-CSRF-TOKEN" to ""
                )
                if (!cookieCz.isNullOrBlank()) headers["Cookie"] = "cz=$cookieCz"
                app.post(
                    "$mainUrl/px",
                    headers = LILIT_HEADERS + (headers),
                    cookies = if (!cookieCz.isNullOrBlank()) mapOf("cz" to cookieCz) else emptyMap(),
                    referer = data,
                    requestBody = body.toRequestBody("application/json".toMediaType())
                ).text
            } catch (_: Exception) {
                continue
            }
            val embedUrl = try { JSONObject(pxText).optString("u").takeIf { it.isNotBlank() } } catch (_: Exception) { null } ?: continue
            if (handleVidmixi(embedUrl, callback)) {
                resolved = true
                continue
            }
            try {
                if (loadExtractor(embedUrl, "$mainUrl/", subtitleCallback, callback)) resolved = true
            } catch (_: Exception) {
            }
        }
        return resolved
    }

    private suspend fun handleVidmixi(embedUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
        return try {
            val html = app.get(embedUrl, headers = LILIT_HEADERS, referer = "$mainUrl/").text
            val m = Regex("bePlayer\\('([^']+)',\\s*'([^']+)'\\)").find(html) ?: return false
            val pass = m.groupValues[1]
            val payload = JSONObject(m.groupValues[2].replace("\\/", "/"))
            val decrypted = FilmmoduCrypto.decryptCryptoJsJson(
                pass,
                payload.optString("ct"),
                payload.optString("iv"),
                payload.optString("s")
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
