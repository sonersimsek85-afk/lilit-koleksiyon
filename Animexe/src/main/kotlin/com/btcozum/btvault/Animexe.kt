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
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import java.net.URLEncoder

class Animexe : MainAPI() {
    override var mainUrl = "https://animexe.com"
    override var name = "Animexe"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Anime)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Popüler Animeler",
        "$mainUrl/anime-filmleri" to "Anime Filmleri",
        "$mainUrl/genre/aksiyon" to "Aksiyon",
        "$mainUrl/genre/bilim-kurgu" to "Bilim Kurgu",
        "$mainUrl/genre/fantezi" to "Fantastik",
        "$mainUrl/genre/komedi" to "Komedi",
        "$mainUrl/genre/drama" to "Dram",
        "$mainUrl/genre/romantizm" to "Romantizm",
        "$mainUrl/genre/gizem" to "Gizem",
        "$mainUrl/genre/gerilim" to "Gerilim"
    )

    private fun parseAnime(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("a[href]").forEach { a ->
            val raw = a.attr("href").substringBefore("?").substringBefore("#")
            val path = if (raw.startsWith("http")) raw else "$mainUrl$raw"
            val m = Regex("^https://animexe\\.com/anime/([^/]+)/?$").find(path) ?: return@forEach
            val href = "$mainUrl/anime/${m.groupValues[1]}"
            if (seen.contains(href)) return@forEach
            val holder: org.jsoup.nodes.Element = when {
                a.hasClass("ax-card") || a.hasClass("ax-v4-card") || a.hasClass("a-card") -> a
                a.closest(".ax-card") != null -> a.closest(".ax-card")!!
                a.closest(".a-card") != null -> a.closest(".a-card")!!
                else -> a
            }
            val img = holder.selectFirst("img") ?: return@forEach
            val poster = img.attr("src").takeIf { it.isNotBlank() }
                ?: img.attr("data-src").takeIf { it.isNotBlank() }
                ?: img.attr("data-lazy-src").takeIf { it.isNotBlank() }
                ?: return@forEach
            seen.add(href)
            val title = holder.selectFirst(".a-title, .ax-card-title, strong, h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: img.attr("alt").trim().replace(Regex("\\s+anime filmi$", RegexOption.IGNORE_CASE), "").takeIf { it.isNotBlank() }
                ?: a.attr("title").trim().takeIf { it.isNotBlank() }
                ?: m.groupValues[1]
            val rating = holder.selectFirst(".a-rating, .ax-rating")?.text()?.let { Regex("([0-9]+(?:[.,][0-9]+)?)").find(it)?.groupValues?.get(1)?.replace(",", ".") }
            val yearText = holder.selectFirst(".a-meta, .ax-card-meta")?.text()
                ?: holder.selectFirst("p, small")?.text().orEmpty()
            val year = Regex("(19|20)\\d{2}").find(yearText)?.value?.toIntOrNull()
            out.add(newTvSeriesSearchResponse(title, href, TvType.Anime) {
                this.posterUrl = poster
                this.year = year
                this.score = Score.from10(rating)
            })
        }
        return out
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(request.name, emptyList())
        val doc = try { app.get(request.data, headers = LILIT_HEADERS).document } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
        val items = parseAnime(doc)
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val doc = app.get("$mainUrl/search?q=$enc", headers = LILIT_HEADERS).document
            parseAnime(doc)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val html = doc.html()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.substringBefore(" İzle")?.substringBefore(" izle")?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1")?.text()?.trim()?.removeSuffix(" İzle")?.removeSuffix(" izle")?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")
        val rating = Regex("\"ratingValue\"\\s*:\\s*\"?([0-9]+(?:[.,][0-9]+)?)").find(html)?.groupValues?.get(1)
            ?: Regex("([0-9]+(?:[.,][0-9]+)?)").find(doc.selectFirst(".ah-poster-score, .ah-inline-score")?.text().orEmpty())?.groupValues?.get(1)
            ?: Regex("([0-9]+[.,][0-9]+)\\s*/\\s*10").find(doc.text())?.groupValues?.get(1)
        val cleanRating = rating?.replace(",", ".")
        val year = Regex("Yıl\\s*:?\\s*((?:19|20)\\d{2})").find(doc.select("tr").map { it.text() }.joinToString(" "))?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("Yıl\\s*:?\\s*((?:19|20)\\d{2})").find(doc.text())?.groupValues?.get(1)?.toIntOrNull()

        val eps = linkedMapOf<String, Episode>()
        Regex("/watch/([^/\"'\\s]+)/(\\d+)/(\\d+)").findAll(html).forEach { m ->
            val slug = m.groupValues[1]
            val s = m.groupValues[2].toIntOrNull() ?: return@forEach
            val e = m.groupValues[3].toIntOrNull() ?: return@forEach
            val href = "$mainUrl/watch/$slug/$s/$e"
            eps[href] = newEpisode(href) {
                this.name = "${s}. Sezon ${e}. Bölüm"
                this.season = s
                this.episode = e
            }
        }
        val episodes = eps.values.toList().sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
        return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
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
        val urls = mutableListOf<String>()
        Regex("const\\s+MP4\\s*=\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?.replace("\\/", "/")?.takeIf { it.startsWith("http") }?.let { urls.add(it) }
        Regex("const\\s+M3U8\\s*=\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?.replace("\\/", "/")?.takeIf { it.startsWith("http") }?.let { urls.add(it) }
        if (urls.isEmpty()) {
            Regex("\"url\"\\s*:\\s*\"(https:[^\"]+\\.(?:mp4|m3u8)[^\"]*)\"").find(html)?.groupValues?.get(1)
                ?.replace("\\/", "/")?.let { urls.add(it) }
        }
        var found = false
        for (u in urls.distinct()) {
            callback.invoke(newExtractorLink(
                source = name,
                name = name,
                url = u,
                type = if (u.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = "$mainUrl/"
                this.quality = Qualities.Unknown.value
                this.headers = mapOf("Referer" to "$mainUrl/", "User-Agent" to LILIT_UA)
            })
            found = true
        }
        return found
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
