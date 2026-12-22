@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package com.btcozum.btvault

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element

/**
 * DiziLife (dizi91.life) platform sayfalarinin ayri kaynaklara bolunmus hali.
 * Kaynak adi yalnizca platform adidir: Netflix, Exxen, Disney+ ...
 * DiziLife.cs3 kaynak kodundan uyarlanmistir (blackhope01/cloudstream-plugins).
 */
abstract class DiziLifePlatform(
    private val platformName: String,
    private val platformSlug: String,
    private val hasMovies: Boolean = true
) : MainAPI() {
    override var mainUrl = "https://dizi91.life"
    override var name = platformName
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = if (hasMovies) mainPageOf(
        "$mainUrl/platform/$platformSlug?series_page=1" to "Diziler",
        "$mainUrl/platform/$platformSlug?movies_page=1" to "Filmler"
    ) else mainPageOf(
        "$mainUrl/platform/$platformSlug?series_page=1" to "Diziler"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val isMovies = request.data.contains("movies_page=") && !request.data.contains("series_page=")
        val url = if (page > 1) {
            when {
                request.data.contains("series_page=") ->
                    request.data.replace(Regex("series_page=\\d+"), "series_page=$page")
                request.data.contains("movies_page=") ->
                    request.data.replace(Regex("movies_page=\\d+"), "movies_page=$page")
                else -> request.data + (if (request.data.contains("?")) "&" else "?") + "page=$page"
            }
        } else request.data

        val document = try {
            app.get(url).document
        } catch (_: Exception) {
            return newHomePageResponse(request.name, emptyList(), false)
        }
        val selector = if (isMovies) "a[href*='/film/']" else "a[href*='/dizi/']"
        val home = document.select(selector)
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
        Log.d(name, "getMainPage $name ${request.name} sayfa=$page -> ${home.size} icerik")
        return newHomePageResponse(request.name, home, home.isNotEmpty())
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val href = fixUrlNull(this.attr("href")) ?: return null
        if (Regex("""/(sezon|bolum)/\d+""").containsMatchIn(href)) return null

        val title = this.selectFirst(".font-display")?.text()?.trim()
            ?: this.selectFirst("img")?.attr("alt")?.trim()
            ?: return null

        val poster = fixUrlNull(this.selectFirst("img")?.attr("src"))
            ?: fixUrlNull(this.selectFirst("img")?.attr("data-src"))

        val scoreText = this.selectFirst(".text-gold")?.text()?.trim()
        val imdbScore = Regex("""([0-9]+(?:[.,][0-9]+)?)""").find(scoreText.orEmpty())
            ?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()
        val year = Regex("""\b(19|20)\d{2}\b""").find(this.text())?.value?.toIntOrNull()

        val isSeries = href.contains("/dizi/")
        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                this.score = imdbScore?.let { Score.from10(it) }
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.score = imdbScore?.let { Score.from10(it) }
            }
        }
    }

    // Platform sayfasinda site ici arama platformla sinirli degil; yanlis platform icerigi
    // donmemesi icin arama bos birakilir, katalog satirlari kullanilir.
    override suspend fun search(query: String): List<SearchResponse> = emptyList()

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document
        val isSeries = url.contains("/dizi/")
        val headerBlock = document.selectFirst("h1")?.parent()
        val title = document.selectFirst("h1")?.text()?.trim() ?: return null

        val poster = fixUrlNull(document.selectFirst("img[alt*='posteri']")?.attr("src"))
            ?: fixUrlNull(document.selectFirst(".bg-card img")?.attr("src"))
            ?: fixUrlNull(document.selectFirst("meta[property=og:image]")?.attr("content"))

        val scoreText = headerBlock?.selectFirst(".text-gold")?.text()?.trim()
            ?: document.selectFirst(".text-gold")?.text()?.trim()
        val imdbScore = Regex("""([0-9]+(?:[.,][0-9]+)?)""").find(scoreText.orEmpty())
            ?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()

        val year = headerBlock?.selectFirst(".text-text-dim")?.text()?.let { text ->
            Regex("""\b(19|20)\d{2}\b""").find(text)?.value?.toIntOrNull()
        }
        val plot = document.selectFirst("p.text-text-dim")?.text()?.trim()
        val tags = document.select("a[href*='/tur/']")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val totalDuration = Regex("""(\d+)\s*dk""").find(document.text())?.groupValues?.get(1)?.toIntOrNull()

        val recommendations = document.select("a[href*='/dizi/'], a[href*='/film/']")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return if (isSeries) {
            val episodeElements = document.select("a[href*='/sezon/'][href*='/bolum/']")
                .filter { it.selectFirst("img") != null }
            val episodes = mutableListOf<Episode>()
            for (a in episodeElements) {
                val href = fixUrlNull(a.attr("href")) ?: continue
                val match = Regex("""/sezon/(\d+)/bolum/(\d+)""").find(href) ?: continue
                val seasonNum = match.groupValues[1].toIntOrNull() ?: continue
                val episodeNum = match.groupValues[2].toIntOrNull() ?: continue
                val episodeTitle = a.selectFirst(".font-display")?.text()?.trim()
                    ?: a.selectFirst("img")?.attr("alt")?.trim()
                    ?: "Bölüm $episodeNum"
                val thumb = fixUrlNull(a.selectFirst("img")?.attr("src"))
                val episodeDescription = a.selectFirst("p")?.text()?.trim()
                episodes.add(newEpisode(href) {
                    this.name = episodeTitle
                    this.season = seasonNum
                    this.episode = episodeNum
                    this.posterUrl = thumb
                    this.description = episodeDescription
                })
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes.distinctBy { it.data }) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags.toList()
                this.score = imdbScore?.let { Score.from10(it) }
                this.duration = totalDuration
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags.toList()
                this.score = imdbScore?.let { Score.from10(it) }
                this.duration = totalDuration
                this.recommendations = recommendations
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data).document
        val iframeRaw = document.selectFirst("iframe[src]")?.attr("src")
        if (iframeRaw.isNullOrBlank()) return false
        val iframeSrc = when {
            iframeRaw.startsWith("//") -> "https:$iframeRaw"
            iframeRaw.startsWith("http") -> iframeRaw
            else -> fixUrlNull(iframeRaw) ?: return false
        }
        val videoId = Regex("""/player/([^/?]+)""").find(iframeSrc)?.groupValues?.get(1)
            ?: iframeSrc.substringAfterLast("/")
        if (videoId.isBlank()) return false

        val m3u8Url = "https://one.makesomthingup.click/$videoId/master.m3u8"
        callback.invoke(
            newExtractorLink(
                source = name,
                name = name,
                url = m3u8Url,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = iframeSrc
                this.quality = Qualities.Unknown.value
                this.headers = mapOf("Referer" to iframeSrc)
            }
        )
        return true
    }
}

class NetflixPlatform : DiziLifePlatform("Netflix", "netflix")
class ExxenPlatform : DiziLifePlatform("Exxen", "exxen", hasMovies = false)
class DisneyPlusPlatform : DiziLifePlatform("Disney+", "disney")
class PrimeVideoPlatform : DiziLifePlatform("Prime Video", "prime-video")
class HboMaxPlatform : DiziLifePlatform("HBO Max", "hbo-max")
class AppleTvPlatform : DiziLifePlatform("Apple TV+", "apple-tv")
class TodPlatform : DiziLifePlatform("TOD", "tod")
class GainPlatform : DiziLifePlatform("Gain", "gain")
class TabiiPlatform : DiziLifePlatform("Tabii", "tabii")
class BlutvPlatform : DiziLifePlatform("BluTV", "blutv")
class HuluPlatform : DiziLifePlatform("Hulu", "hulu")
