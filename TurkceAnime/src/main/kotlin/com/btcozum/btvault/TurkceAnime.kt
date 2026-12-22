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
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URLEncoder

class TurkceAnime : MainAPI() {
    override var mainUrl = "https://turkceanime.com"
    override var name = "TürkçeAnime"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Anime)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Animeler",
        "$mainUrl/son-eklenenler/" to "Son Eklenenler",
        "$mainUrl/devam-edenler/" to "Devam Edenler",
        "$mainUrl/anime/?sirala=puan" to "En Popüler",
        "$mainUrl/turkce-dublaj/" to "Türkçe Dublaj",
        "$mainUrl/tur/aksiyon/" to "Aksiyon",
        "$mainUrl/tur/fantastik/" to "Fantastik",
        "$mainUrl/tur/komedi/" to "Komedi",
        "$mainUrl/tur/dram/" to "Dram",
        "$mainUrl/tur/romantik/" to "Romantik",
        "$mainUrl/tur/bilim-kurgu/" to "Bilim Kurgu"
    )

    private fun parseAnime(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("a[href]").forEach { a ->
            val raw = a.attr("href").substringBefore("?").substringBefore("#")
            val path = if (raw.startsWith("http")) {
                val m = Regex("^https://turkceanime\\.com(/anime/[^/]+/?)$").find(raw) ?: return@forEach
                m.groupValues[1]
            } else raw
            if (!Regex("^/anime/[^/]+/?$").matches(path)) return@forEach
            val href = "$mainUrl${path.trimEnd('/')}/"
            if (seen.contains(href)) return@forEach
            val img = a.selectFirst("img") ?: return@forEach
            val poster = img.attr("src").takeIf { it.isNotBlank() }
                ?: img.attr("data-src").takeIf { it.isNotBlank() }
                ?: return@forEach
            seen.add(href)
            val title = a.selectFirst(".tile-title")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: img.attr("alt").trim().takeIf { it.isNotBlank() }
                ?: a.text().trim().takeIf { it.isNotBlank() } ?: return@forEach
            out.add(newTvSeriesSearchResponse(title, href, TvType.Anime) {
                this.posterUrl = poster
            })
        }
        return out
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val data = request.data
        if (page > 1 && data.contains("?")) return newHomePageResponse(list = HomePageList(request.name, emptyList()), hasNext = false)
        val url = if (page <= 1) data else data.trimEnd('/') + "/page/$page/"
        val doc = try { app.get(url, headers = LILIT_HEADERS).document } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
        val items = parseAnime(doc)
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = page < 5 && items.isNotEmpty() && !data.contains("?"))
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val doc = app.get("$mainUrl/ara/?q=$enc", headers = LILIT_HEADERS).document
            parseAnime(doc)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" izle")?.trim()
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")
        val html = doc.html()
        val rating = (Regex("\"ratingValue\"\\s*:\\s*\"?([0-9]+(?:[.,][0-9]+)?)").find(html)?.groupValues?.get(1)
            ?: Regex("([0-9]+(?:[.,][0-9]+)?)").find(doc.selectFirst(".score, .rating, [class*=score], [class*=rating]")?.text().orEmpty())?.groupValues?.get(1))
            ?.replace(",", ".")
        val year = Regex("\"datePublished\"\\s*:\\s*\"(\\d{4})").find(html)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("/(?:yil)/(\\d{4})").find(html)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("(19|20)\\d{2}").find(doc.selectFirst("meta[name=description]")?.attr("content").orEmpty())?.value?.toIntOrNull()

        val episodes = mutableListOf<Episode>()
        doc.select("a[href]").forEach { a ->
            val raw = a.attr("href").substringBefore("?").substringBefore("#")
            val path = if (raw.startsWith("http")) raw.replace(mainUrl, "") else raw
            val m = Regex("^/anime/[^/]+/(\\d+)-sezon/(\\d+)-bolum/?$").find(path) ?: return@forEach
            val s = m.groupValues[1].toIntOrNull() ?: return@forEach
            val e = m.groupValues[2].toIntOrNull() ?: return@forEach
            val href = "$mainUrl${path.trimEnd('/')}/"
            val name = a.text().trim().takeIf { it.isNotBlank() && it.length < 80 } ?: "${s}. Sezon ${e}. Bölüm"
            episodes.add(newEpisode(href) { this.name = name; this.season = s; this.episode = e })
        }
        return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes.distinctBy { it.data }.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))) {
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
        val episodeId = doc.selectFirst("[data-episode-id]")?.attr("data-episode-id")?.takeIf { it.isNotBlank() }
            ?: Regex("data-episode-id=\"(\\d+)\"").find(doc.html())?.groupValues?.get(1)
            ?: return false
        val api = app.get(
            "$mainUrl/api/episode/$episodeId/sources",
            headers = LILIT_HEADERS + (mapOf("Accept" to "application/json", "Referer" to data))
        ).text
        val root = try { JSONObject(api) } catch (_: Exception) { return false }
        val translators = root.optJSONArray("translators") ?: return false
        var found = false
        val seen = mutableSetOf<String>()
        for (i in 0 until translators.length()) {
            val tr = translators.optJSONObject(i) ?: continue
            val sources = tr.optJSONArray("sources") ?: continue
            for (j in 0 until sources.length()) {
                val s = sources.optJSONObject(j) ?: continue
                if (s.optBoolean("locked", false) || s.optBoolean("premium", false)) continue
                val token = s.optString("token").takeIf { it.isNotBlank() } ?: continue
                val player = try {
                    app.get("$mainUrl/player/$token", referer = data, headers = LILIT_HEADERS + (mapOf("Referer" to data))).text
                } catch (_: Exception) { continue }
                val streamPath = Regex("<script[^>]*id=\"stream-url\"[^>]*>\\s*\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL)
                    .find(player)?.groupValues?.get(1)?.replace("\\/", "/")
                    ?: continue
                if (!seen.add(streamPath)) continue
                val url = if (streamPath.startsWith("http")) streamPath else "$mainUrl$streamPath"
                val quality = s.optString("quality").takeIf { it.contains("p") }
                callback.invoke(newExtractorLink(
                    source = name,
                    name = "$name ${tr.optString("name").ifBlank { "" }}".trim(),
                    url = url,
                    type = if (url.contains(".m3u8") || url.contains("/hls?")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = getQualityFromName(quality)
                    this.headers = mapOf("Referer" to "$mainUrl/", "User-Agent" to LILIT_UA)
                })
                found = true
            }
        }
        return found
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
