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
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URLEncoder

class Animizu : MainAPI() {
    override var mainUrl = "https://animizu.com"
    override var name = "Animizu"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Anime)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Animeler",
        "$mainUrl/tum-bolumler/" to "Son Bölümler"
    )

    private val episodeUrlRegex = Regex("^https://animizu\\.com/[a-z0-9-]+-\\d+-sezon-\\d+-bolum/?$")

    private fun parseCategoryBoxes(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select(".episode-box").forEach { box ->
            val a = box.selectFirst("a[href*='/category/']") ?: return@forEach
            val href = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/') + "/"
            if (!catRegex.matches(href)) return@forEach
            if (!seen.add(href)) return@forEach
            val img = box.selectFirst("img")
            val title = img?.attr("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: box.selectFirst(".serie-name a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: a.attr("title").trim().takeIf { it.isNotBlank() }
                ?: a.text().trim().takeIf { it.isNotBlank() } ?: return@forEach
            val poster = img?.attr("src")?.takeIf { it.isNotBlank() && !it.contains("lazy.png") }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
            val rating = Regex("IMDb\\s*:?\\s*([0-9]+(?:[.,][0-9]+)?)").find(box.selectFirst(".episode-date")?.text().orEmpty())
                ?.groupValues?.get(1)?.replace(",", ".")
            out.add(newTvSeriesSearchResponse(title, href, TvType.Anime) {
                this.posterUrl = poster
                this.score = Score.from10(rating)
            })
        }
        if (out.isNotEmpty()) return out
        return parseCategories(doc)
    }

    private fun parseEpisodeBoxes(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select(".episode-box").forEach { box ->
            val a = box.selectFirst("a[href]") ?: return@forEach
            val href = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/') + "/"
            if (!episodeUrlRegex.matches(href)) return@forEach
            if (!seen.add(href)) return@forEach
            val img = box.selectFirst("img")
            val title = img?.attr("alt")?.trim()?.takeIf { it.isNotBlank() }
                ?: a.attr("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: box.selectFirst(".serie-name a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: return@forEach
            val poster = img?.attr("data-src")?.takeIf { it.isNotBlank() && !it.contains("lazy.png") }
                ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.contains("lazy.png") }
            out.add(newMovieSearchResponse(title, href, TvType.Anime) { this.posterUrl = poster })
        }
        return out
    }

    private val catRegex = Regex("^https://animizu\\.com/category/([^/]+)/?$")

    private fun parseCategories(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("a[href*='/category/']").forEach { a ->
            val href = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/') + "/"
            if (!catRegex.matches(href)) return@forEach
            if (!seen.add(href)) return@forEach
            val title = a.attr("title").trim().ifBlank { a.text().trim() }.takeIf { it.isNotBlank() } ?: return@forEach
            out.add(newTvSeriesSearchResponse(title, href, TvType.Anime) {})
        }
        return out
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(request.name, emptyList())
        val doc = try { app.get(request.data, headers = LILIT_HEADERS).document } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
        val items = if (request.data.contains("tum-bolumler")) parseEpisodeBoxes(doc) else parseCategoryBoxes(doc)
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val doc = app.get("$mainUrl/?s=$enc", headers = LILIT_HEADERS).document
            parseEpisodeBoxes(doc)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        if (episodeUrlRegex.matches(url)) {
            val epTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" |")?.trim()?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: doc.title().substringBefore(" |").trim().takeIf { it.isNotBlank() } ?: return null
            val epPoster = doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst(".poster img")?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst(".poster img")?.attr("src")?.takeIf { it.isNotBlank() }
            val epPlot = doc.selectFirst("meta[name=description]")?.attr("content")
                ?: doc.selectFirst("meta[property=og:description]")?.attr("content")
            return newMovieLoadResponse(epTitle, url, TvType.Anime, url) {
                this.posterUrl = epPoster
                this.plot = epPlot
            }
        }
        val title = doc.title().substringBefore(" |").trim().ifBlank {
            doc.selectFirst("h1")?.text()?.trim().orEmpty()
        }.takeIf { it.isNotBlank() } ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")
        val metaText = doc.selectFirst("#icerikcat2")?.text().orEmpty()
        val year = Regex("Yapım Yılı\\s*:\\s*(\\d{4})").find(metaText)?.groupValues?.get(1)?.toIntOrNull()
        val rating = Regex("IMDB\\s*:\\s*([0-9]+(?:[.,][0-9]+)?)").find(metaText)?.groupValues?.get(1)?.replace(",", ".")

        val eps = linkedMapOf<String, Episode>()
        doc.select("a[href*='-bolum']").forEach { a ->
            val href = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/') + "/"
            val m = Regex("^https://animizu\\.com/[a-z0-9-]+-(\\d+)-sezon-(\\d+)-bolum/?$").find(href) ?: return@forEach
            val s = m.groupValues[1].toIntOrNull() ?: return@forEach
            val e = m.groupValues[2].toIntOrNull() ?: return@forEach
            if (!eps.containsKey(href)) {
                eps[href] = newEpisode(href) {
                    this.name = "${s}. Sezon ${e}. Bölüm"
                    this.season = s
                    this.episode = e
                }
            }
        }
        return newTvSeriesLoadResponse(title, url, TvType.Anime, eps.values.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))) {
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
        val anizmIframe = doc.selectFirst("iframe[src*='anizmplayer.com/video/']")?.attr("src")
        if (anizmIframe == null) {
            val other = doc.selectFirst("iframe[src]")?.attr("src") ?: return false
            val fixedOther = if (other.startsWith("//")) "https:$other" else other
            return try { loadExtractor(fixedOther, "$mainUrl/", subtitleCallback, callback) } catch (_: Exception) { false }
        }
        val fixed = if (anizmIframe.startsWith("//")) "https:$anizmIframe" else anizmIframe
        val hash = Regex("anizmplayer\\.com/video/([a-zA-Z0-9]+)").find(fixed)?.groupValues?.get(1) ?: return false
        val api = "https://anizmplayer.com/player/index.php?data=$hash&do=getVideo"
        val jsonText = try {
            app.post(
                api,
                data = mapOf("hash" to hash, "r" to "$mainUrl/"),
                headers = LILIT_HEADERS + (mapOf(
                    "X-Requested-With" to "XMLHttpRequest",
                    "Referer" to "https://anizmplayer.com/",
                    "Origin" to "https://anizmplayer.com"
                )),
                referer = "https://anizmplayer.com/video/$hash"
            ).text
        } catch (_: Exception) {
            return false
        }
        val j = try { JSONObject(jsonText) } catch (_: Exception) { return false }
        val source = j.optString("videoSource").takeIf { it.isNotBlank() }
        val secured = j.optString("securedLink").takeIf { it.isNotBlank() }
        val chosen = source ?: secured ?: return false
        val url = if (chosen.startsWith("//")) "https:$chosen" else chosen
        callback.invoke(newExtractorLink(
            source = name,
            name = name,
            url = url,
            type = if (url.contains(".m3u8") || url.contains("master.txt")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
        ) {
            this.referer = "https://anizmplayer.com/"
            this.quality = Qualities.Unknown.value
            this.headers = mapOf("Referer" to "https://anizmplayer.com/", "User-Agent" to LILIT_UA)
        })
        return true
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
