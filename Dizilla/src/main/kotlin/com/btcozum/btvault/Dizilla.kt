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
import org.json.JSONArray
import org.jsoup.nodes.Document
import java.net.URLEncoder

class Dizilla : MainAPI() {
    override var mainUrl = "https://dizilla.la"
    override var name = "Dizilla"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.TvSeries)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Diziler",
        "$mainUrl/#trending" to "En Çok İzlenenler",
        "$mainUrl/#new_releases" to "Yeni Diziler",
        "$mainUrl/#top_rated" to "En Yüksek Puanlılar",
        "$mainUrl/imdb-top-100" to "IMDb En İyi 100"
    )

    private val seriesRegex = Regex("(/dizi/[a-z0-9-]+)")

    private fun parseSeries(doc: Document): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        doc.select("a[href]").forEach { a ->
            val raw = a.attr("href").substringBefore("?").substringBefore("#")
            val m = seriesRegex.find(raw) ?: return@forEach
            val path = m.groupValues[1].trimEnd('/')
            if (path.count { it == '/' } != 2) return@forEach
            val href = if (raw.startsWith("http")) raw.substringBefore("?").substringBefore("#").trimEnd('/') else "$mainUrl$path"
            if (!seen.add(href)) return@forEach
            val img = a.selectFirst("img")
            val title = a.text().trim().ifBlank { img?.attr("alt")?.trim().orEmpty() }.takeIf { it.isNotBlank() } ?: return@forEach
            val poster = img?.attr("src")?.takeIf { it.isNotBlank() } ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
            var scope: org.jsoup.nodes.Element? = a
            var up = 0
            while (scope != null && scope.selectFirst(".ystar b") == null && up < 5) {
                scope = scope.parent()
                up++
            }
            val score = scope?.selectFirst(".ystar b")?.text()
                ?.let { Regex("([0-9]+(?:[.,][0-9]+)?)").find(it)?.groupValues?.get(1)?.replace(",", ".") }
            out.add(newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.score = Score.from10(score)
            })
        }
        return out
    }

    private fun decodeRows(html: String, key: String): List<SearchResponse> {
        val raw = html.replace("\\\"", "\"").replace("\\\\", "\\")
        val ki = raw.indexOf("\"key\":\"$key\"")
        if (ki < 0) return emptyList()
        val ii = raw.indexOf("\"items\":[", ki)
        if (ii < 0) return emptyList()
        val start = ii + 9
        var depth = 1
        var i = start
        var inStr = false
        var esc = false
        while (i < raw.length && depth > 0) {
            val c = raw[i]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') inStr = false
            } else {
                if (c == '"') inStr = true
                else if (c == '[') depth++
                else if (c == ']') depth--
            }
            i++
        }
        if (depth != 0) return emptyList()
        val arr = try { JSONArray(raw.substring(start, i - 1)) } catch (_: Exception) { return emptyList() }
        val out = mutableListOf<SearchResponse>()
        for (j in 0 until arr.length()) {
            val o = arr.optJSONObject(j) ?: continue
            val hrefRaw = o.optString("href").takeIf { it.isNotBlank() } ?: continue
            val href = if (hrefRaw.startsWith("http")) hrefRaw else "$mainUrl$hrefRaw"
            val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
            val poster = o.optString("poster").ifBlank { o.optString("cover") }.takeIf { it.isNotBlank() }
            val scoreVal = if (o.has("imdb") && !o.isNull("imdb")) o.optDouble("imdb", 0.0) else o.optDouble("score", 0.0)
            val score = if (scoreVal > 0.0) scoreVal.toString() else null
            val year = o.optInt("year", 0).takeIf { it > 0 }
            out.add(newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                this.score = Score.from10(score)
            })
        }
        return out.distinctBy { it.url }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(list = HomePageList(request.name, emptyList()), hasNext = false)
        val data = request.data
        val key = when {
            data.contains("#trending") -> "trending"
            data.contains("#new_releases") -> "new_releases"
            data.contains("#top_rated") -> "top_rated"
            data.endsWith("/imdb-top-100") -> "imdb"
            else -> null
        }
        if (key != null) {
            val url = if (data.endsWith("/imdb-top-100")) data else "$mainUrl/"
            val html = try { app.get(url, headers = LILIT_HEADERS).text } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
            return newHomePageResponse(list = HomePageList(request.name, decodeRows(html, key)), hasNext = false)
        }
        val doc = try { app.get(data, headers = LILIT_HEADERS).document } catch (_: Exception) { return newHomePageResponse(request.name, emptyList()) }
        val items = parseSeries(doc).take(60)
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val doc = app.get("$mainUrl/ara?q=$enc", headers = LILIT_HEADERS).document
            parseSeries(doc)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, headers = LILIT_HEADERS).document
        val html = doc.html()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" izle")?.trim()
            ?: doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().substringBefore(" izle").trim().takeIf { it.isNotBlank() }
            ?: return null
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?: doc.selectFirst("meta[name=description]")?.attr("content")
        val year = Regex("\\((19|20)\\d{2}\\)").find(title)?.value?.filter { it.isDigit() }?.toIntOrNull()
            ?: Regex("\"(19|20)\\d{2}\"").find(html)?.value?.trim('"')?.toIntOrNull()
        val rating = Regex("\"ratingValue\"\\s*:\\s*\"?([0-9.]+)").find(html)?.groupValues?.get(1)

        val epsMap = linkedMapOf<String, Episode>()
        val epRegex = Regex("/([a-z0-9-]+)-(\\d+)-sezon-(\\d+)-bolum(?:-[a-z0-9]+)?")
        epRegex.findAll(html).forEach { m ->
            val slug = m.groupValues[1]
            val s = m.groupValues[2].toIntOrNull() ?: return@forEach
            val e = m.groupValues[3].toIntOrNull() ?: return@forEach
            val full = m.value.trimStart('/')
            val href = "$mainUrl/$full"
            if (!epsMap.containsKey(href)) {
                epsMap[href] = newEpisode(href) {
                    this.name = "${s}. Sezon ${e}. Bölüm"
                    this.season = s
                    this.episode = e
                }
            }
        }
        val episodes = epsMap.values.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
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
        val html = app.get(data, headers = LILIT_HEADERS, referer = "$mainUrl/").text.replace("\\/", "/")
        val urls = Regex("https://[a-z0-9.-]*pichive\\.online/iframe\\.php\\?v=[a-fA-F0-9]+").findAll(html)
            .map { it.value.replace("&amp;", "&") }
            .distinct()
            .toList()
        var found = false
        for (u in urls) {
            if (PichiveNp.resolve(u, "$mainUrl/", name, subtitleCallback, callback)) found = true
        }
        return found
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
