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
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import java.net.URLEncoder

class AniArsiv : MainAPI() {
    override var mainUrl = "https://aniarsiv.com"
    override var name = "AniArşiv"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Anime)

    override val mainPage = mainPageOf(
        "$mainUrl/api/animes?sort=default" to "Tüm Animeler",
        "$mainUrl/api/animes?sirala=puan_desc" to "En Yüksek Puanlılar",
        "$mainUrl/api/animes?tur=Aksiyon&sirala=puan_desc" to "Aksiyon",
        "$mainUrl/api/animes?tur=Komedi&sirala=puan_desc" to "Komedi",
        "$mainUrl/api/animes?tur=Fantastik&sirala=puan_desc" to "Fantastik",
        "$mainUrl/api/animes?tur=Dram&sirala=puan_desc" to "Dram",
        "$mainUrl/api/animes?tur=Romantizm&sirala=puan_desc" to "Romantizm",
        "$mainUrl/api/animes?tur=Macera&sirala=puan_desc" to "Macera",
        "$mainUrl/api/animes?tur=Bilim%20Kurgu&sirala=puan_desc" to "Bilim Kurgu",
        "$mainUrl/api/animes?tur=Do%C4%9Fa%C3%BCst%C3%BC%20G%C3%BC%C3%A7ler&sirala=puan_desc" to "Doğaüstü Güçler",
        "$mainUrl/api/animes?tur=Shounen&sirala=puan_desc" to "Gençlere Yönelik",
        "$mainUrl/api/animes?tur=Okul&sirala=puan_desc" to "Okul",
        "$mainUrl/api/animes?tur=Gizem&sirala=puan_desc" to "Gizem",
        "$mainUrl/api/animes?tur=Korku&sirala=puan_desc" to "Korku"
    )

    private fun itemToResult(o: JSONObject): SearchResponse? {
        val slug = o.optString("slug").takeIf { it.isNotBlank() } ?: return null
        val title = o.optString("baslik").ifBlank { slug }.trim()
        val poster = o.optString("cover_image").ifBlank { o.optString("resim") }.takeIf { it.isNotBlank() }
        val year = o.optInt("yil", 0).takeIf { it > 0 }
        val rating = o.optDouble("puani", 0.0).takeIf { it > 0.0 }?.toString()
        val isMovie = o.optString("kategori").equals("Movie", ignoreCase = true) || o.optInt("bolum_sayisi", 1) <= 1
        val url = "$mainUrl/anime/$slug"
        return if (isMovie) {
            newTvSeriesSearchResponse(title, url, TvType.Anime) {
                this.posterUrl = poster; this.year = year; this.score = Score.from10(rating)
            }
        } else {
            newTvSeriesSearchResponse(title, url, TvType.Anime) {
                this.posterUrl = poster; this.year = year; this.score = Score.from10(rating)
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = if (request.data.contains("?")) request.data else "$mainUrl/api/animes?sort=default"
        val url = "$base&page=$page&limit=30"
        val items = mutableListOf<SearchResponse>()
        var hasNext = false
        try {
            val root = JSONObject(app.get(url, headers = LILIT_HEADERS).text)
            val arr = root.optJSONArray("items") ?: return newHomePageResponse(request.name, emptyList())
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { itemToResult(it) }?.let { items.add(it) }
            hasNext = root.optInt("page", page) < root.optInt("total_pages", page)
        } catch (_: Exception) {
        }
        return newHomePageResponse(list = HomePageList(request.name, items), hasNext = hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return try {
            val root = JSONObject(app.get("$mainUrl/api/animes?q=$enc&limit=30&page=1", headers = LILIT_HEADERS).text)
            val arr = root.optJSONArray("items") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { o -> itemToResult(o) } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        val slug = Regex("/anime/([^/?#]+)").find(url)?.groupValues?.get(1) ?: return null
        val o = try { JSONObject(app.get("$mainUrl/api/anime/$slug", headers = LILIT_HEADERS).text) } catch (_: Exception) { return null }
        val title = o.optString("baslik").ifBlank { slug }.trim()
        val poster = o.optString("cover_image").ifBlank { o.optString("resim") }.takeIf { it.isNotBlank() }
        val plot = o.optString("ozet").takeIf { it.isNotBlank() }
        val year = o.optInt("yil", 0).takeIf { it > 0 }
        val rating = o.optDouble("puani", 0.0).takeIf { it > 0.0 }?.toString()
        val eps = mutableListOf<Episode>()
        val arr = o.optJSONArray("bolumler")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val ep = arr.optJSONObject(i) ?: continue
                val epSlug = ep.optString("slug").takeIf { it.isNotBlank() } ?: continue
                val name = ep.optString("ad").ifBlank { epSlug }
                val epNo = Regex("-(\\d+)-bolum").find(epSlug)?.groupValues?.get(1)?.toIntOrNull()
                val season = Regex("(\\d+)\\.\\s*Sezon", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                eps.add(newEpisode(epSlug) {
                    this.name = name
                    this.season = season
                    this.episode = epNo
                })
            }
        }
        return newTvSeriesLoadResponse(title, url, TvType.Anime, eps.distinctBy { it.data }) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.score = Score.from10(rating)
        }
    }

    private suspend fun resolveTau(embedUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
        val id = Regex("tau-video\\.xyz/embed/([a-zA-Z0-9]+)").find(embedUrl)?.groupValues?.get(1) ?: return false
        return try {
            val json = app.get(
                "https://tau-video.xyz/api/video/$id",
                headers = LILIT_HEADERS + (mapOf("Accept" to "application/json", "Referer" to embedUrl))
            ).text
            val root = JSONObject(json)
            val urls = root.optJSONArray("urls") ?: return false
            var found = false
            val seen = mutableSetOf<String>()
            for (i in 0 until urls.length()) {
                val o = urls.optJSONObject(i) ?: continue
                val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                if (!seen.add(url)) continue
                val label = o.optString("label")
                callback.invoke(newExtractorLink(
                    source = name,
                    name = "$name - ${label.ifBlank { "TauVideo" }}",
                    url = url,
                    type = if (url.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "https://tau-video.xyz/"
                    this.quality = getQualityFromName(label)
                    this.headers = mapOf("Referer" to "https://tau-video.xyz/", "User-Agent" to LILIT_UA)
                })
                found = true
            }
            found
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveAnizm(embedUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
        val hash = Regex("anizmplayer\\.com/video/([a-zA-Z0-9]+)").find(embedUrl)?.groupValues?.get(1) ?: return false
        return try {
            val txt = app.post(
                "https://anizmplayer.com/player/index.php?data=$hash&do=getVideo",
                data = mapOf("hash" to hash, "r" to "$mainUrl/"),
                headers = LILIT_HEADERS + (mapOf(
                    "X-Requested-With" to "XMLHttpRequest",
                    "Referer" to "https://anizmplayer.com/",
                    "Origin" to "https://anizmplayer.com"
                )),
                referer = "https://anizmplayer.com/video/$hash"
            ).text
            val j = JSONObject(txt)
            // AnizmPlayer'da videoSource (master.txt) calisiyor; securedLink 403 donebiliyor.
            val url = j.optString("videoSource").ifBlank { j.optString("securedLink") }.takeIf { it.isNotBlank() } ?: return false
            val fixed = if (url.startsWith("//")) "https:$url" else url
            callback.invoke(newExtractorLink(
                source = name, name = name, url = fixed,
                type = if (fixed.contains(".m3u8") || fixed.contains("master.txt")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = "https://anizmplayer.com/"
                this.headers = mapOf("Referer" to "https://anizmplayer.com/", "User-Agent" to LILIT_UA)
            })
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveLink(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return when {
            url.contains("tau-video.xyz/embed/") -> resolveTau(url, callback)
            url.contains("anizmplayer.com/video/") -> resolveAnizm(url, callback)
            Regex("\\.(mp4|m3u8)(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(url) || url.contains("master.txt") -> {
                val isHls = url.contains(".m3u8") || url.contains("master.txt")
                callback.invoke(newExtractorLink(
                    source = name, name = name, url = url,
                    type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.headers = mapOf("Referer" to "$mainUrl/", "User-Agent" to LILIT_UA)
                })
                true
            }
            url.startsWith("http") -> try {
                loadExtractor(url, "$mainUrl/", subtitleCallback, callback)
            } catch (_: Exception) {
                false
            }
            else -> false
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val epSlug = if (data.startsWith("http")) {
            Regex("/bolum/([^/?#]+)").find(data)?.groupValues?.get(1)
                ?: data.substringBefore("?").substringBefore("#").trimEnd('/').substringAfterLast('/')
        } else data
        val root = try { JSONObject(app.get("$mainUrl/api/bolum/$epSlug", headers = LILIT_HEADERS).text) } catch (_: Exception) { return false }
        val links = root.optJSONArray("links") ?: return false
        var found = 0
        // 1. tur: AnizmPlayer disi kaynaklar (TauVideo, dogrudan mp4/m3u8)
        for (i in 0 until links.length()) {
            if (found >= 3) break
            val l = links.optJSONObject(i) ?: continue
            val url = l.optString("url").takeIf { it.isNotBlank() } ?: continue
            if (url.contains("anizmplayer.com/video/")) continue
            if (resolveLink(url, subtitleCallback, callback)) found++
        }
        if (found > 0) return true
        // 2. tur: AnizmPlayer kaynaklari
        for (i in 0 until links.length()) {
            if (found >= 2) break
            val l = links.optJSONObject(i) ?: continue
            val url = l.optString("url").takeIf { it.isNotBlank() } ?: continue
            if (!url.contains("anizmplayer.com/video/")) continue
            if (resolveLink(url, subtitleCallback, callback)) found++
        }
        return found > 0
    }
}

private const val LILIT_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val LILIT_HEADERS = mapOf(
    "User-Agent" to LILIT_UA,
    "Accept-Language" to "tr-TR,tr;q=0.9"
)
