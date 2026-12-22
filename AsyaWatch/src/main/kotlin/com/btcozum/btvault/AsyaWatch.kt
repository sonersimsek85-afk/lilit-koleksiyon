package com.btcozum.btvault

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup

class AsyaWatch : MainAPI() {
    override var mainUrl = "https://asyawatch.com"
    override var name = "AsyaWatch"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.TvSeries)

    override val mainPage = mainPageOf(
        mainUrl to "Ana Sayfa"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val document = app.get(request.data).document
        // Sadece gorselli dizi kartlari (a.tcn metin linkleri afissiz kaliyordu)
        val selector = "a.sc, a.nwc, a.sc.pcard, a.pcard"
        val items = document.select(selector).mapNotNull { it.toSearchResult() }.distinctBy { it.url }
        return newHomePageResponse(request.name, items)
    }

    private fun org.jsoup.nodes.Element.toSearchResult(): SearchResponse? {
        val href = fixUrlNull(this.attr("href")) ?: return null
        if (!href.contains("/dizi/")) return null
        // a.sc.pcard: title in b, poster in img
        // a.tcn: title in text, poster in sibling a.tci img
        val title = this.selectFirst("b")?.text()?.trim()
            ?: this.text().trim().takeIf { it.isNotBlank() && it != "?" }
            ?: this.parent()?.selectFirst("a.tcn")?.text()?.trim()
            ?: return null
        if (title.isBlank() || title == "?") return null
        val posterUrl = fixUrlNull(this.selectFirst("img")?.attr("src"))
            ?: fixUrlNull(this.parent()?.selectFirst("a.tci img, img")?.attr("src"))
        val score = (this.selectFirst("span.tnum.scm b.tnum")
            ?: this.selectFirst(".tcs b.tnum")
            ?: this.selectFirst(".scm b")
            ?: this.parent()?.selectFirst(".tcs b.tnum"))?.text()
            ?.let { Regex("([0-9]+(?:[.,][0-9]+)?)").find(it)?.groupValues?.get(1)?.replace(",", ".") }
        return newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
            this.posterUrl = posterUrl
            this.score = Score.from10(score)
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("${mainUrl}/ara?q=${query}").document
        return document.select("a.sc.pcard, a.pcard, #dzm-series a[href*=\"/dizi/\"]").mapNotNull { it.toSearchResult() }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document
        val mapper = com.fasterxml.jackson.databind.ObjectMapper()
        val candidates = document.select("script[type=\"application/ld+json\"]").mapNotNull {
            try { mapper.readValue(it.data(), Map::class.java) as Map<String, Any> } catch (_: Exception) { null }
        }
        val ld: Map<String, Any> = candidates.firstOrNull {
            val t = it["@type"]?.toString().orEmpty()
            t.contains("TVSeries", true) || t.contains("Movie", true)
        } ?: candidates.firstOrNull { !it["name"].toString().equals("Asyawatch", true) } ?: candidates.firstOrNull() ?: emptyMap()
        val title = ld["name"]?.toString() ?: document.selectFirst("title")?.text()?.substringBefore(" izle") ?: return null
        val description = ld["description"]?.toString()
        val posterUrl = fixUrlNull(ld["image"]?.toString())
        val rating = ((ld["aggregateRating"] as? Map<*, *>)?.get("ratingValue"))?.toString()
        val year = ld["startDate"]?.toString()?.take(4)?.toIntOrNull()
            ?: ld["datePublished"]?.toString()?.take(4)?.toIntOrNull()
        val episodes = mutableListOf<Episode>()
        val rawSeasons = ld["containsSeason"]
        val seasons: List<*> = when (rawSeasons) {
            is List<*> -> rawSeasons
            is Map<*, *> -> listOf(rawSeasons)
            else -> emptyList<Any?>()
        }
        seasons.forEach { season ->
            val sm = season as? Map<*, *> ?: return@forEach
            val seasonNum = sm["seasonNumber"]?.toString()?.toIntOrNull() ?: 1
            val rawEps = sm["episode"]
            val eps: List<*> = when (rawEps) {
                is List<*> -> rawEps
                is Map<*, *> -> listOf(rawEps)
                else -> emptyList<Any?>()
            }
            eps.forEach { ep ->
                val em = ep as? Map<*, *> ?: return@forEach
                val epName = em["name"]?.toString() ?: return@forEach
                val epUrl = fixUrlNull(em["url"]?.toString()) ?: return@forEach
                val epNum = em["episodeNumber"]?.toString()?.toIntOrNull()
                episodes.add(newEpisode(epUrl) {
                    this.name = epName
                    this.season = seasonNum
                    this.episode = epNum
                })
            }
        }
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = posterUrl
            this.plot = description
            this.year = year
            this.score = Score.from10(rating)
        }
    }

    override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        val html = app.get(data).text

        // 2026-11: kaynaklar four.pichive.online/iframe.php uzerinde (NP player + proof-of-work kapisi)
        val iframes = Regex("""https?://[A-Za-z0-9.\-]+/iframe\.php\?v=[A-Za-z0-9_\-]+""")
            .findAll(html)
            .map { it.value }
            .distinct()
            .toList()

        var resolved = false
        for (iframe in iframes) {
            if (AsyaWatchPichive.resolve(iframe, subtitleCallback, callback)) resolved = true
        }
        if (resolved) return true

        // Yedek: sayfada dogrudan m3u8 varsa
        val direct = Regex("""https?://[^"'\s<>\\]+\.m3u8[^"'\s<>\\]*""").find(html)?.value
            ?: return false
        callback.invoke(
            newExtractorLink(
                source = name,
                name = name,
                url = direct,
                ExtractorLinkType.M3U8
            ) {
                this.referer = data
            }
        )
        return true
    }
}
