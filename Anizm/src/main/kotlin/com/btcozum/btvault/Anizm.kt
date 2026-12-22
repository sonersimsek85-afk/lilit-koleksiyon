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
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URLEncoder

class Anizm : MainAPI() {
    override var mainUrl = "https://anizm.com.tr"
    override var name = "Anizm"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Anime)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Son Bölümler",
        "$mainUrl/yeniler" to "Yeni Bölümler",
        "$mainUrl/kategoriler/2" to "Aksiyon",
        "$mainUrl/kategoriler/4" to "Dram",
        "$mainUrl/kategoriler/3" to "Komedi",
        "$mainUrl/kategoriler/8" to "Bilim-Kurgu",
        "$mainUrl/kategoriler/13" to "Fantastik",
        "$mainUrl/kategoriler/5" to "Romantizm",
        "$mainUrl/kategoriler/15" to "Gizem"
    )

    private fun parseEpisodes(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("a[href*='-bolum-izle']").forEach { a ->
            val raw = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/')
            val href = if (raw.startsWith("http")) raw else "$mainUrl$raw"
            if (!Regex("^https://anizm\\.com\\.tr/[^/]+-\\d+-bolum-izle$").matches(href)) return@forEach
            if (!seen.add(href)) return@forEach
            val card = a.closest("article") ?: a.parent()
            val img = a.selectFirst("img") ?: card?.selectFirst("img")
            val baseTitle = card?.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: a.attr("aria-label").trim().substringBefore(" ilk bölümünü").trim().takeIf { it.isNotBlank() }
                ?: a.attr("title").trim().takeIf { it.isNotBlank() }
                ?: img?.attr("alt")?.trim()?.removeSuffix(" posteri")?.takeIf { it.isNotBlank() }
                ?: a.text().trim().takeIf { it.isNotBlank() }
                ?: href.substringAfterLast('/').removeSuffix("-izle")
            val epNo = Regex("-(\\d+)-bolum-izle$").find(href)?.groupValues?.get(1)
            val title = if (epNo != null && !baseTitle.contains(Regex("\\b$epNo\\b"))) "$baseTitle $epNo. Bölüm" else baseTitle
            val poster = img?.attr("src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-v3-deferred-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
            out.add(newMovieSearchResponse(title, href, TvType.Anime) { this.posterUrl = poster })
        }
        return out
    }

    private fun parseCatalog(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("article.v3-catalog-card").forEach { card ->
            val a = card.selectFirst("a[href]") ?: return@forEach
            val href = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/')
            if (href.contains("-bolum-izle") || !href.startsWith("$mainUrl/")) return@forEach
            if (!seen.add(href)) return@forEach
            val img = card.selectFirst("img")
            val title = card.selectFirst("h2 a")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: a.attr("aria-label").substringBefore(" anime detayları").trim()
                    .ifBlank { img?.attr("alt")?.removeSuffix(" posteri")?.trim().orEmpty() }
                .takeIf { it.isNotBlank() } ?: href.substringAfterLast('/')
            val poster = img?.attr("src")?.takeIf { it.isNotBlank() } ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
            val rating = card.selectFirst(".v3-catalog-score")?.text()?.trim()
            out.add(newTvSeriesSearchResponse(title, href, TvType.Anime) {
                this.posterUrl = poster
                this.score = Score.from10(rating)
            })
        }
        return out
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(request.name, emptyList())
        val doc = try { app.get(request.data, headers = LILIT_HEADERS).document } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
        val items = if (request.data.startsWith("$mainUrl/kategoriler/")) parseCatalog(doc) else parseEpisodes(doc)
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val doc = app.get("$mainUrl/arama?q=$enc", headers = LILIT_HEADERS).document
            parseCatalog(doc)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val html = doc.html()
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().substringBefore(" izle").trim().takeIf { it.isNotBlank() }
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")
        val body = doc.text()
        val rating = Regex("([0-9]+[.,][0-9]+)\\s*/\\s*10").find(body)?.groupValues?.get(1)?.replace(',', '.')

        if (url.contains("-bolum-izle")) {
            return newMovieLoadResponse(title, url, TvType.Anime, url) {
                this.posterUrl = poster
                this.plot = plot
                this.score = Score.from10(rating)
            }
        }

        val eps = mutableListOf<Episode>()
        doc.select("a[href*='-bolum-izle']").forEach { a ->
            val raw = a.attr("href").substringBefore("?").substringBefore("#").trimEnd('/')
            val href = if (raw.startsWith("http")) raw else "$mainUrl$raw"
            val m = Regex("-([0-9]+)-bolum-izle$").find(href) ?: return@forEach
            val no = m.groupValues[1].toIntOrNull() ?: return@forEach
            eps.add(newEpisode(href) {
                this.name = "$no. Bölüm"
                this.season = 1
                this.episode = no
            })
        }
        if (eps.isNotEmpty()) {
            return newTvSeriesLoadResponse(title, url, TvType.Anime, eps.distinctBy { it.data }.sortedBy { it.episode }) {
                this.posterUrl = poster
                this.plot = plot
                this.score = Score.from10(rating)
            }
        }
        return newMovieLoadResponse(title, url, TvType.Anime, url) {
            this.posterUrl = poster
            this.plot = plot
            this.score = Score.from10(rating)
        }
    }

    private suspend fun resolveAnizmHash(hash: String, callback: (ExtractorLink) -> Unit): Boolean {
        val txt = try {
            app.post(
                "https://anizmplayer.com/player/index.php?data=$hash&do=getVideo",
                data = mapOf("hash" to hash, "r" to "$mainUrl/"),
                headers = LILIT_HEADERS + (mapOf(
                    "X-Requested-With" to "XMLHttpRequest",
                    "Referer" to "https://anizmplayer.com/",
                    "Origin" to "https://anizmplayer.com"
                )),
                referer = "https://anizmplayer.com/video/$hash"
            ).text
        } catch (_: Exception) { return false }
        val j = try { JSONObject(txt) } catch (_: Exception) { return false }
        val url = j.optString("videoSource").ifBlank { j.optString("securedLink") }.takeIf { it.isNotBlank() } ?: return false
        val fixed = if (url.startsWith("//")) "https:$url" else url
        callback.invoke(newExtractorLink(
            source = name, name = "$name (AnizmPlayer)", url = fixed,
            type = if (fixed.contains(".m3u8") || fixed.contains("master.txt")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
        ) {
            this.referer = "https://anizmplayer.com/"
            this.quality = Qualities.Unknown.value
            this.headers = mapOf("Referer" to "https://anizmplayer.com/", "User-Agent" to LILIT_UA)
        })
        return true
    }

    private suspend fun resolveAnizmPlayer(html: String, callback: (ExtractorLink) -> Unit): Boolean {
        val hashes = Regex("([a-f0-9]{32})").findAll(html).map { it.groupValues[1] }.distinct().take(8).toList()
        for (hash in hashes) {
            val txt = try {
                app.post(
                    "https://anizmplayer.com/player/index.php?data=$hash&do=getVideo",
                    data = mapOf("hash" to hash, "r" to "$mainUrl/"),
                    headers = LILIT_HEADERS + (mapOf(
                        "X-Requested-With" to "XMLHttpRequest",
                        "Referer" to "https://anizmplayer.com/",
                        "Origin" to "https://anizmplayer.com"
                    )),
                    referer = "https://anizmplayer.com/video/$hash"
                ).text
            } catch (_: Exception) { continue }
            val j = try { JSONObject(txt) } catch (_: Exception) { continue }
            val url = j.optString("videoSource").ifBlank { j.optString("securedLink") }.takeIf { it.isNotBlank() } ?: continue
            val fixed = if (url.startsWith("//")) "https:$url" else url
            callback.invoke(newExtractorLink(
                source = name, name = "$name (AnizmPlayer)", url = fixed,
                type = if (fixed.contains(".m3u8") || fixed.contains("master.txt")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = "https://anizmplayer.com/"
                this.quality = Qualities.Unknown.value
                this.headers = mapOf("Referer" to "https://anizmplayer.com/", "User-Agent" to LILIT_UA)
            })
            return true
        }
        return false
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val html = app.get(data, headers = LILIT_HEADERS, referer = "$mainUrl/").text
        val sourceEndpoints = Regex("data-sources=\"([^\"]+)\"").findAll(html)
            .map { it.groupValues[1].replace("&amp;", "&") }.distinct().toList()
        for (endpoint in sourceEndpoints) {
            val jsonText = try {
                app.get(endpoint, headers = LILIT_HEADERS + (mapOf("X-Requested-With" to "XMLHttpRequest")), referer = data).text
            } catch (_: Exception) { continue }
            val videos = try { JSONObject(jsonText).optJSONArray("videos") } catch (_: Exception) { null } ?: continue
            val count = minOf(videos.length(), 16)
            // 1. tur: AnizmPlayer disindaki kaynaklar (Vidmoly, OK.ru, Voe vb.)
            for (i in 0 until count) {
                val v = videos.optJSONObject(i) ?: continue
                val id = v.optInt("id", 0).takeIf { it > 0 } ?: continue
                val label = v.optString("name").ifBlank { "Kaynak" }
                val playerResp = try {
                    app.get("$mainUrl/player/$id", referer = data, headers = LILIT_HEADERS + (mapOf("Referer" to data)))
                } catch (_: Exception) { continue }
                val playerText = playerResp.text
                val finalUrl = playerResp.url
                if (finalUrl.contains("anizmplayer.com/video/") || playerText.contains("anizmplayer") || playerText.contains("FirePlayer") || playerText.contains("fireload")) continue
                var got = false
                try {
                    loadExtractor(finalUrl, "$mainUrl/", subtitleCallback) { link ->
                        got = true
                        callback.invoke(link)
                    }
                } catch (_: Exception) {
                }
                if (got) return true
                val norm = playerText.replace("\\/", "/").replace("&quot;", "\"").replace("&amp;", "&")
                val m3u8 = Regex("https?://[^\"'\\s<>\\\\]+\\.m3u8[^\"'\\s<>\\\\]*").find(norm)?.value
                if (!m3u8.isNullOrBlank()) {
                    callback.invoke(newExtractorLink(
                        source = name, name = "$name - $label", url = m3u8, type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = finalUrl
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf("Referer" to finalUrl, "User-Agent" to LILIT_UA)
                    })
                    return true
                }
            }
            // 2. tur: AnizmPlayer kaynaklari
            for (i in 0 until count) {
                val v = videos.optJSONObject(i) ?: continue
                val id = v.optInt("id", 0).takeIf { it > 0 } ?: continue
                val playerResp = try {
                    app.get("$mainUrl/player/$id", referer = data, headers = LILIT_HEADERS + (mapOf("Referer" to data)))
                } catch (_: Exception) { continue }
                val playerText = playerResp.text
                val finalUrl = playerResp.url
                if (!(finalUrl.contains("anizmplayer.com/video/") || playerText.contains("anizmplayer") || playerText.contains("FirePlayer") || playerText.contains("fireload"))) continue
                val hashFromUrl = Regex("anizmplayer\\.com/video/([a-fA-F0-9]{32})").find(finalUrl)?.groupValues?.get(1)
                if (hashFromUrl != null) {
                    if (resolveAnizmHash(hashFromUrl, callback)) return true
                } else if (resolveAnizmPlayer(playerText, callback)) return true
            }
        }
        return false
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
