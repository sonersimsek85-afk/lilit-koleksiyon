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
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

class Diziyo : MainAPI() {
    override var mainUrl = "https://www.diziyo.app"
    override var name = "Diziyo"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Son Eklenenler",
        "$mainUrl/dizi-arsivi/" to "Diziler",
        "$mainUrl/film/" to "Filmler"
    )

    private val contentRegex = Regex("^https://www\\.diziyo\\.app/(dizi|film)/([^/]+)/?$")

    private fun parseCards(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        doc.select("a[href]").forEach { a ->
            val href = a.attr("href").substringBefore("?").substringBefore("#")
            val m = contentRegex.matchEntire(href) ?: return@forEach
            val isMovie = m.groupValues[1] == "film"
            val scope: Element = a.closest(".single-item, .episode-box, .list-series-main, article, li") ?: a.parent() ?: a
            val title = a.text().trim().ifBlank {
                a.selectFirst("img")?.attr("alt")?.trim().orEmpty()
            }.ifBlank {
                scope.selectFirst(".categorytitle a, .title a, h2 a, h3 a")?.text()?.trim().orEmpty()
            }.takeIf { it.isNotBlank() } ?: return@forEach
            val img = a.selectFirst("img") ?: scope.selectFirst("img")
            val poster = img?.attr("src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
            val rating = Regex("IMDb\\s*:?\\s*([0-9]+(?:[.,][0-9]+)?)").find(scope.selectFirst(".imdbp")?.text().orEmpty() ?: "")
                ?.groupValues?.get(1)?.replace(",", ".")
            val result: SearchResponse = if (isMovie) {
                newMovieSearchResponse(title, href, TvType.Movie) {
                    this.posterUrl = poster
                    this.score = Score.from10(rating)
                }
            } else {
                newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                    this.posterUrl = poster
                    this.score = Score.from10(rating)
                }
            }
            out.add(result)
        }
        return out.distinctBy { it.url }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) request.data else "${request.data.trimEnd('/')}/page/$page/"
        val doc = try { app.get(url, headers = LILIT_HEADERS).document } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
        val items = parseCards(doc)
        return newHomePageResponse(request.name, items, page < 5 && items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val doc = app.get("$mainUrl/?s=$enc", headers = LILIT_HEADERS).document
            parseCards(doc)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val isMovie = url.contains("/film/")
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().substringBefore(" İzle").trim().takeIf { it.isNotBlank() }
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")
            ?: doc.select("p").map { it.text().trim() }.filter { it.length > 60 }.maxByOrNull { it.length }
        val body = doc.text()
        val year = Regex("Yapım Yılı\\s*:\\s*((19|20)\\d{2})").find(body)?.groupValues?.get(1)?.toIntOrNull()
        val rating = Regex("IMDb\\s*:?\\s*([0-9]+[.,][0-9]+)").find(body)?.groupValues?.get(1)?.replace(',', '.')

        if (isMovie) {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.score = Score.from10(rating)
            }
        }

        val episodes = mutableListOf<Episode>()
        doc.select("a[href]").forEach { a ->
            val href = a.attr("href").substringBefore("?").substringBefore("#")
            if (!href.startsWith("$mainUrl/dizi/")) return@forEach
            val m = Regex("-(\\d+)-sezon-(\\d+)-bolum/?$").find(href) ?: return@forEach
            val season = m.groupValues[1].toIntOrNull() ?: return@forEach
            val ep = m.groupValues[2].toIntOrNull() ?: return@forEach
            val epName = a.text().trim().takeIf { it.isNotBlank() } ?: "${season}. Sezon ${ep}. Bölüm"
            episodes.add(newEpisode(href) {
                this.name = epName
                this.season = season
                this.episode = ep
            })
        }
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes.distinctBy { it.data }.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.score = Score.from10(rating)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data, headers = LILIT_HEADERS, referer = "$mainUrl/").document
        val iframe = doc.selectFirst("iframe[src*='cdn-storage']")?.attr("src")
            ?: doc.selectFirst("iframe[src*='/e/']")?.attr("src")
        if (iframe == null) {
            val other = doc.selectFirst("iframe[src]")?.attr("src") ?: return false
            val fixedOther = if (other.startsWith("//")) "https:$other" else other
            return try { loadExtractor(fixedOther, "$mainUrl/", subtitleCallback, callback) } catch (_: Exception) { false }
        }
        val fixed = if (iframe.startsWith("//")) "https:$iframe" else iframe
        val m = Regex("^(https?://[^/]+)/e/([^/]+)/(\\d+)/(\\d+)").find(fixed) ?: return false
        val host = m.groupValues[1]
        val slug = m.groupValues[2]
        val season = m.groupValues[3]
        val episode = m.groupValues[4]
        val base = "$host/media/$slug/s$season/e$episode"
        val abr = "$base/abr/master.m3u8"
        val source = "$base/source/index.m3u8"

        var chosen = source
        try {
            val txt = app.get(abr, headers = LILIT_HEADERS, referer = "$mainUrl/").text
            if (txt.contains("#EXTM3U")) chosen = abr
        } catch (_: Exception) {
        }

        callback.invoke(newExtractorLink(
            source = name,
            name = name,
            url = chosen,
            type = ExtractorLinkType.M3U8
        ) {
            this.referer = "$mainUrl/"
            this.quality = Qualities.Unknown.value
            this.headers = mapOf("Referer" to "$mainUrl/", "User-Agent" to LILIT_UA)
        })

        try {
            val sub = app.get("$base/altyazi/tr.vtt", headers = LILIT_HEADERS, referer = "$mainUrl/").text
            if (sub.contains("WEBVTT")) subtitleCallback.invoke(SubtitleFile("Türkçe", "$base/altyazi/tr.vtt"))
        } catch (_: Exception) {
        }
        return true
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
