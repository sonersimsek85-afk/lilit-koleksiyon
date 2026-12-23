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
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class Dizibox : MainAPI() {
    override var mainUrl = "https://www.dizibox.live"
    override var name = "Dizibox"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.TvSeries)

    private data class SeriesItem(
        val url: String,
        val title: String,
        val poster: String?,
        val rating: String?
    )

    @Volatile
    private var seriesCache: List<SeriesItem>? = null

    override val mainPage = mainPageOf(
        "$mainUrl/#all" to "Tüm Diziler",
        "$mainUrl/#top" to "En Yüksek Puanlılar",
        "$mainUrl/#imdb8" to "IMDb 8+",
        "$mainUrl/tur/bilimkurgu/" to "Bilimkurgu Dizileri",
        "$mainUrl/tur/gizem/" to "Gizem Dizileri",
        "$mainUrl/tur/gerilim/" to "Gerilim Dizileri",
        "$mainUrl/tur/aksiyon/" to "Aksiyon Dizileri",
        "$mainUrl/tur/dram/" to "Dram Dizileri",
        "$mainUrl/tur/komedi/" to "Komedi Dizileri",
        "$mainUrl/tur/suc/" to "Suç Dizileri",
        "$mainUrl/tur/fantastik/" to "Fantastik Dizileri",
        "$mainUrl/tur/macera/" to "Macera Dizileri",
        "$mainUrl/tur/korku/" to "Korku Dizileri",
        "$mainUrl/tur/romantik/" to "Romantik Dizileri",
        "$mainUrl/tur/belgesel/" to "Belgesel Dizileri"
    )

    private suspend fun getSeries(): List<SeriesItem> {
        seriesCache?.let { return it }
        val doc = app.get("$mainUrl/", headers = LILIT_HEADERS).document
        val found = LinkedHashMap<String, SeriesItem>()
        fun add(item: SeriesItem?) {
            if (item == null || item.url.isBlank() || item.title.isBlank()) return
            val prev = found[item.url]
            found[item.url] = if (prev == null) item else prev.copy(
                poster = prev.poster ?: item.poster,
                rating = prev.rating ?: item.rating
            )
        }
        doc.select("ul#all-tv-series-list li.search-target a[href*='/diziler/']").forEach { a ->
            val img = a.selectFirst("img")
            val raw = img?.attr("data-src")?.takeIf { it.isNotBlank() } ?: img?.attr("src")?.takeIf { it.isNotBlank() }
            add(SeriesItem(
                a.attr("href"),
                a.text().trim(),
                raw?.replace(Regex("-50x50\\.(jpg|jpeg|png|webp)$"), "-200x290.$1"),
                a.parent()?.selectFirst("span.label")?.text()?.trim()
            ))
        }
        // 23.12.2026: ana sayfa artik yil sirali liste kullaniyor (alfabetik katalog); kartlar icin
        // ayni sayfadaki one cikan poster/article kartlarindan afis ve puan tamamlanir.
        doc.select("ul.alphabetical-category-list li a[href*='/diziler/']").forEach { a ->
            val title = a.attr("title").removeSuffix(" izle").trim().ifBlank { a.text().trim() }
            add(SeriesItem(a.attr("href"), title, null, null))
        }
        doc.select("article.article-series-poster, article.poster-article").forEach { card ->
            val a = card.selectFirst("a[href*='/diziler/']") ?: return@forEach
            val img = card.selectFirst("img")
            val title = card.selectFirst(".poster-title, .archive")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: img?.attr("alt")?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
            val raw = img?.attr("data-src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
            val rating = card.selectFirst(".imdb, .label")?.text()?.let { Regex("[0-9]+(?:[.,][0-9]+)?").find(it)?.value }
            add(SeriesItem(a.attr("href"), title, raw?.replace(Regex("-50x50\\.(jpg|jpeg|png|webp)$"), "-200x290.$1"), rating))
        }
        val items = found.values.toList()
        seriesCache = items
        return items
    }

    private fun SeriesItem.toResult(): SearchResponse {
        return newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
            this.posterUrl = poster
            this.posterHeaders = LILIT_HEADERS
            this.score = Score.from10(rating)
        }
    }

    private suspend fun getGenrePage(genreUrl: String, page: Int): Pair<List<SearchResponse>, Boolean> {
        val url = if (page <= 1) genreUrl else "${genreUrl.trimEnd('/')}/page/$page/"
        val doc: Document = app.get(url, headers = LILIT_HEADERS).document
        val known = try { getSeries().associateBy { it.url } } catch (_: Exception) { emptyMap() }
        val cards = doc.select("article.poster-article, article.article-series-poster")
        val items = cards.mapNotNull { card ->
            val a = card.selectFirst("a.figure-link[href], a[href*='/diziler/']") ?: return@mapNotNull null
            val href = a.attr("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val img = card.selectFirst("img")
            val title = card.selectFirst(".archive, .poster-title")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: img?.attr("alt")?.trim()?.takeIf { it.isNotBlank() }
                ?: a.attr("title").removeSuffix(" izle").trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val rawPoster = img?.attr("data-src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
            val poster = rawPoster?.replace(Regex("-50x50\\.(jpg|jpeg|png|webp)$"), "-200x290.$1")
            val rating = card.selectFirst(".imdb, .label")?.text()?.let { Regex("[0-9]+(?:[.,][0-9]+)?").find(it)?.value }
                ?: known[href]?.rating
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.posterHeaders = LILIT_HEADERS
                this.score = Score.from10(rating)
            }
        }.distinctBy { it.url }
        val pagesText = doc.selectFirst("span.pages, .woca-pagination .pages")?.text().orEmpty()
        val total = Regex("(\\d+)\\s*/\\s*(\\d+)").find(pagesText)?.groupValues?.get(2)?.toIntOrNull()
        val hasNext = if (total != null) page < total else cards.size >= 30
        return items to hasNext
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data.contains("/tur/")) {
            val (items, hasNext) = try {
                getGenrePage(request.data, page)
            } catch (_: Exception) {
                emptyList<SearchResponse>() to false
            }
            return newHomePageResponse(list = HomePageList(request.name, items), hasNext = hasNext)
        }
        val base = getSeries()
        val key = request.data.substringAfter("#", "all")
        val rated = { min: Double -> base.filter { (it.rating?.replace(",", ".")?.toDoubleOrNull() ?: 0.0) >= min } }
        val all: List<SeriesItem> = when (key) {
            "top" -> base.filter { !it.rating.isNullOrBlank() }.sortedByDescending { it.rating?.replace(",", ".")?.toDoubleOrNull() ?: 0.0 }
            "imdb8" -> rated(8.0)
            else -> base
        }
        val perPage = 30
        val start = (page - 1) * perPage
        val slice = if (start >= all.size) emptyList() else all.subList(start, minOf(start + perPage, all.size))
        val items = slice.map { it.toResult() }
        return newHomePageResponse(
            list = HomePageList(name = request.name, list = items),
            hasNext = start + perPage < all.size
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        return getSeries()
            .filter { item ->
                val t = item.title.lowercase()
                tokens.all { t.contains(it) }
            }
            .take(40)
            .map { it.toResult() }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        if (!url.contains("/diziler/")) return null
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val title = doc.selectFirst("#tv-story h1 a")?.text()?.trim()
            ?: doc.selectFirst("#tv-story h1")?.text()?.trim()
            ?: doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().substringBefore(" izle").trim().takeIf { it.isNotBlank() }
            ?: return null

        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val poster = doc.selectFirst("img.main-cover")?.let {
            it.attr("src").ifBlank { it.attr("data-src") }
        }?.takeIf { it.isNotBlank() } ?: ogImage

        val plot = doc.select("#tv-story p, .tv-overview p")
            .map { it.text().trim() }
            .filter { it.length in 40..2000 }
            .maxByOrNull { it.length }
            ?: doc.selectFirst("meta[name=description]")?.attr("content")

        val bodyText = doc.selectFirst("#tv-story")?.text().orEmpty()
        val year = Regex("(19|20)\\d{2}").find(bodyText)?.value?.toIntOrNull()
            ?: Regex("\"datePublished\"\\s*:\\s*\"(\\d{4})").find(doc.html())?.groupValues?.get(1)?.toIntOrNull()
        val score = doc.selectFirst("#tv-story .imdb, .imdb-pill__score, span.label-imdb")?.text()?.trim()
            ?: Regex("\"ratingValue\"\\s*:\\s*\"?([0-9.]+)").find(doc.html())?.groupValues?.get(1)

        val episodes = mutableListOf<com.lagradost.cloudstream3.Episode>()
        val seasonLinks = doc.select("#seasons-list a[href]").map { it.attr("href") }
            .filter { it.isNotBlank() }.distinct()
        val pages = if (seasonLinks.isNotEmpty()) seasonLinks else listOf(url)
        for (seasonUrl in pages) {
            val sdoc = if (seasonUrl == url) doc else try { app.get(seasonUrl, headers = LILIT_HEADERS).document } catch (_: Exception) { continue }
            sdoc.select("#episodes a.season-episode, #category-posts a.season-episode, a.season-episode").forEach { a ->
                val href = a.attr("href").takeIf { it.isNotBlank() } ?: return@forEach
                val m = Regex("-(\\d+)-sezon-(\\d+)-bolum").find(href) ?: return@forEach
                val s = m.groupValues[1].toIntOrNull() ?: return@forEach
                val e = m.groupValues[2].toIntOrNull() ?: return@forEach
                val epName = a.selectFirst("h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() }
                    ?: a.text().trim().takeIf { it.isNotBlank() }
                    ?: "${s}. Sezon ${e}. Bölüm"
                episodes.add(newEpisode(href) {
                    this.name = epName
                    this.season = s
                    this.episode = e
                })
            }
        }

        val uniqueEpisodes = episodes.distinctBy { it.data }.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, uniqueEpisodes) {
            this.posterUrl = poster
            this.posterHeaders = LILIT_HEADERS
            this.year = year
            this.plot = plot
            this.score = Score.from10(score)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val page = app.get(data, headers = LILIT_HEADERS, referer = "$mainUrl/").text
        val playerIframe = Regex("<iframe[^>]+src=[\"']([^\"']*player/[^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(page)?.groupValues?.get(1)?.replace("&amp;", "&")
            ?: Regex("<iframe[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(page)?.groupValues?.get(1)
            ?: return false
        val playerUrl = if (playerIframe.startsWith("//")) "https:$playerIframe"
            else if (playerIframe.startsWith("/")) "$mainUrl$playerIframe" else playerIframe
        val playerHtml = app.get(playerUrl, headers = LILIT_HEADERS, referer = data).text
        val innerIframe = Regex("<iframe[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(playerHtml)?.groupValues?.get(1)?.takeIf { it.contains("molystream") } ?: return false
        val innerUrl = if (innerIframe.startsWith("//")) "https:$innerIframe" else innerIframe
        val embedHtml = app.get(innerUrl, headers = LILIT_HEADERS, referer = playerUrl).text
        val m = Regex("CryptoJS\\.AES\\.decrypt\\(\"([^\"]+)\",\\s*\"([^\"]+)\"\\)").find(embedHtml) ?: return false
        val decrypted = DiziboxCrypto.decryptOpenSsl(m.groupValues[1], m.groupValues[2]) ?: return false
        val file = Regex("file:\\s*'([^']+)'").find(decrypted)?.groupValues?.get(1)
            ?: Regex("file:\\s*\"([^\"]+)\"").find(decrypted)?.groupValues?.get(1)
            ?: return false
        val fixed = if (file.startsWith("//")) "https:$file" else file.replace("\\/", "/")
        callback.invoke(newExtractorLink(
            source = name,
            name = name,
            url = fixed,
            type = ExtractorLinkType.M3U8
        ) {
            this.referer = "https://dbx.molystream.org/"
            this.quality = Qualities.Unknown.value
            this.headers = mapOf("Referer" to "https://dbx.molystream.org/", "User-Agent" to LILIT_UA)
        })
        return true
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
