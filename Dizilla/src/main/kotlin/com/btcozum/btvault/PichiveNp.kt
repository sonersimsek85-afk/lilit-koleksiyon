package com.btcozum.btvault

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import java.security.MessageDigest

/** four.pichive.online NP_CONFIG + proof-of-work cozucusu. */
object PichiveNp {
    private fun extractConfig(html: String): JSONObject? {
        val start = html.indexOf("window.NP_CONFIG")
        if (start < 0) return null
        val brace = html.indexOf('{', start)
        if (brace < 0) return null
        val end = listOf(html.indexOf("window.localStorage2", brace), html.indexOf("</script>", brace))
            .filter { it > brace }.minOrNull() ?: return null
        var json = html.substring(brace, end).trim().trimEnd(';').trim()
        val last = json.lastIndexOf('}')
        if (last >= 0) json = json.substring(0, last + 1)
        return try { JSONObject(json) } catch (_: Exception) { null }
    }

    private fun extractSecret(html: String): String {
        val m = Regex("String\\.fromCharCode\\(([0-9,\\s]+)\\)").find(html) ?: return "6rhqUr0qWv"
        return m.groupValues[1].split(',').mapNotNull { it.trim().toIntOrNull() }
            .takeIf { it.isNotEmpty() }?.map { it.toChar() }?.joinToString("") ?: "6rhqUr0qWv"
    }

    private fun solveGate(html: String, gateN: String, bits: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        val inlineGate = html.contains("NP_GATE") && html.contains("fromCharCode")
        if (inlineGate) {
            val secret = extractSecret(html)
            // 02.01.2027 NP_GATE bicimi: (sha256(secret + gateN + "." + nonce(radix))[word] >>> shift) == 0
            val m9 = Regex("""NP_GATE\s*=\s*function\s*\(\s*\w+\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([0-9,\s]+\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*[^;]*?\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\1\(\s*\2\s*\+\s*\w+\s*\+\s*'\s*\.\s*'\s*\+\s*\3\s*\)\s*\[(\d+)\]\s*>>>\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m9 != null) {
                val radix = m9.groupValues[4].toIntOrNull() ?: 36
                val idx = m9.groupValues[5].toIntOrNull() ?: 0
                val shift = m9.groupValues[6].toIntOrNull() ?: 20
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((secret + gateN + "." + nonce).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or
                            ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or
                            (h[off + 3].toInt() and 0xFF)
                        if ((w ushr shift) == 0) return nonce
                    }
                }
                return ""
            }

            // 28.12.2026 NP_GATE bicimi: (sha256(secret + gateN + "." + nonce(radix))[word] & mask) == 0
            val m8 = Regex("""NP_GATE\s*=\s*function\s*\(\s*\w+\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([0-9,\s]+\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*[^;]*?\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\1\(\s*\2\s*\+\s*\w+\s*\+\s*'\s*\.\s*'\s*\+\s*\3\s*\)\s*\[(\d+)\]\s*&\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m8 != null) {
                val radix = m8.groupValues[4].toIntOrNull() ?: 10
                val idx = m8.groupValues[5].toIntOrNull() ?: 0
                val mask = m8.groupValues[6].toIntOrNull() ?: 4095
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((secret + gateN + "." + nonce).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or
                            ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or
                            (h[off + 3].toInt() and 0xFF)
                        if ((w and mask) == 0) return nonce
                    }
                }
                return ""
            }

            // 26.12.2026 NP_GATE bicimi: (sha256(gateN + secret + nonce(radix) + secret)[word] >>> shift) == 0
            val m7 = Regex("""NP_GATE\s*=\s*function\s*\(\s*\w+\s*,\s*(\w+)\s*\)\s*\{\s*var\s+\w+\s*=\s*String\.fromCharCode\([^)]*\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*[^;]*?\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\1\(\s*\w+\s*\+\s*\w+\s*\+\s*\2\s*\+\s*\w+\s*\)\s*\[(\d+)\]\s*>>>\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m7 != null) {
                val radix = m7.groupValues[3].toIntOrNull() ?: 10
                val idx = m7.groupValues[4].toIntOrNull() ?: 0
                val shift = m7.groupValues[5].toIntOrNull() ?: 20
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((gateN + secret + nonce + secret).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or
                            ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or
                            (h[off + 3].toInt() and 0xFF)
                        if ((w ushr shift) == 0) return nonce
                    }
                }
                return ""
            }

            // 25.12.2026 NP_GATE bicimi: (sha256(gateN + ":" + secret + ":" + nonce(radix))[word] >>> shift) == 0
            val m6 = Regex("""NP_GATE\s*=\s*function\s*\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\(([0-9,\s]+)\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*\w+\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\2\(\s*\1\s*\+\s*'\s*:\s*'\s*\+\s*\3\s*\+\s*'\s*:\s*'\s*\+\s*\5\s*\)\s*\[(\d+)\]\s*>>>\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m6 != null) {
                val radix = m6.groupValues[6].toIntOrNull() ?: 36
                val idx = m6.groupValues[7].toIntOrNull() ?: 0
                val shift = m6.groupValues[8].toIntOrNull() ?: 20
                val sec6 = m6.groupValues[4].split(',').mapNotNull { it.trim().toIntOrNull() }.map { it.toChar() }.joinToString("")
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((gateN + ":" + sec6 + ":" + nonce).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or
                            ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or
                            (h[off + 3].toInt() and 0xFF)
                        if ((w ushr shift) == 0) return nonce
                    }
                }
                return ""
            }

            // 23.12.2026 NP_GATE bicimi: (sha256(nonce + "|" + secret + "|" + gateN)[word] & mask) == 0
            val m4 = Regex("""NP_GATE\s*=\s*function\s*\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([^)]*\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*\w+\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\2\(\s*\4\s*\+\s*'\s*\|\s*'\s*\+\s*\3\s*\+\s*'\s*\|\s*'\s*\+\s*\1\s*\)\s*\[(\d+)\]\s*&\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m4 != null) {
                val radix = m4.groupValues[5].toIntOrNull() ?: 36
                val idx = m4.groupValues[6].toIntOrNull() ?: 0
                val mask = m4.groupValues[7].toIntOrNull() ?: 4095
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((nonce + "|" + secret + "|" + gateN).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or
                            ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or
                            (h[off + 3].toInt() and 0xFF)
                        if ((w and mask) == 0) return nonce
                    }
                }
                return ""
            }

            // 22.12.2026 NP_GATE bicimi: hash(gateN + secret + nonce(radix) + secret)[idx] & mask == 0
            val m = Regex("""NP_GATE\s*=\s*function\s*\(\s*\w+\s*,\s*(\w+)\s*\)\s*\{\s*var\s+\w+\s*=\s*String\.fromCharCode\([^)]*\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*[^;]*?\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\1\(\s*\w+\s*\+\s*\w+\s*\+\s*\2\s*\+\s*\w+\s*\)\s*\[(\d+)\]\s*&\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m != null) {
                val radix = m.groupValues[3].toIntOrNull() ?: 10
                val idx = m.groupValues[4].toIntOrNull() ?: 0
                val mask = m.groupValues[5].toIntOrNull() ?: 4095
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((gateN + secret + nonce + secret).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or (h[off + 3].toInt() and 0xFF)
                        if ((w and mask) == 0) return nonce
                    }
                }
                return ""
            }
            // 23.12.2026 NP_GATE bicimi: sha256(nonce + "|" + secret + "|" + gateN)[word] >>> shift == 0
            val m3 = Regex("""NP_GATE\s*=\s*function\s*\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([^)]*\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*\w+\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\2\(\s*\4\s*\+\s*'\s*\|\s*'\s*\+\s*\3\s*\+\s*'\s*\|\s*'\s*\+\s*\1\s*\)\s*\[(\d+)\]\s*>>>\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m3 != null) {
                val radix = m3.groupValues[5].toIntOrNull() ?: 10
                val idx = m3.groupValues[6].toIntOrNull() ?: 0
                val shift = m3.groupValues[7].toIntOrNull() ?: 20
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((nonce + "|" + secret + "|" + gateN).toByteArray(Charsets.UTF_8)); md.reset()
                    if (off + 4 <= h.size) {
                        val w = ((h[off].toInt() and 0xFF) shl 24) or
                            ((h[off + 1].toInt() and 0xFF) shl 16) or
                            ((h[off + 2].toInt() and 0xFF) shl 8) or
                            (h[off + 3].toInt() and 0xFF)
                        if ((w ushr shift) == 0) return nonce
                    }
                }
                return ""
            }
            // Onceki inline bicim: sha256(nonce + "|" + secret + "|" + gateN)[4] >>> (32 - bits) == 0
            val shift = (32 - bits).coerceIn(1, 31)
            for (i in 0 until 20_000_000) {
                val nonce = i.toString(36)
                val h = md.digest((nonce + "|" + secret + "|" + gateN).toByteArray(Charsets.UTF_8)); md.reset()
                val w4 = ((h[16].toInt() and 0xFF) shl 24) or ((h[17].toInt() and 0xFF) shl 16) or
                    ((h[18].toInt() and 0xFF) shl 8) or (h[19].toInt() and 0xFF)
                if ((w4 ushr shift) == 0) return nonce
            }
            return ""
        }
        // Eski sabit bicim: sha256(gateN:nonce)[0..3] >>> (32-bits) == 0
        val shift = (32 - bits).coerceIn(1, 31)
        for (i in 0 until 20_000_000) {
            val nonce = i.toString()
            val h = md.digest((gateN + ":" + nonce).toByteArray(Charsets.UTF_8)); md.reset()
            val w0 = ((h[0].toInt() and 0xFF) shl 24) or ((h[1].toInt() and 0xFF) shl 16) or
                ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
            if ((w0 ushr shift) == 0) return nonce
        }
        return ""
    }

    suspend fun resolve(
        iframeUrl: String,
        referer: String,
        sourceName: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val url = if (iframeUrl.startsWith("//")) "https:$iframeUrl" else iframeUrl
        val html = try {
            app.get(url, referer = referer, headers = LILIT_HEADERS + (mapOf("Referer" to referer))).text
        } catch (_: Exception) {
            return false
        }
        val config = extractConfig(html) ?: return false
        val gate = config.optJSONObject("gate")
        val gateN = gate?.optString("n").orEmpty()
        val bits = gate?.optInt("b", 12) ?: 12
        val suffix = if (gateN.isNotBlank()) "&p=${solveGate(html, gateN, bits)}" else ""
        var found = false
        val sources = config.optJSONArray("sources")
        if (sources != null) {
            for (i in 0 until sources.length()) {
                val s = sources.optJSONObject(i) ?: continue
                val master = s.optString("master").takeIf { it.isNotBlank() } ?: continue
                val label = s.optString("title").ifBlank { "Kaynak" }
                val type = s.optString("kind").ifBlank { label }
                callback.invoke(newExtractorLink(
                    source = sourceName,
                    name = "$sourceName - $type",
                    url = if (suffix.isBlank()) master else master + suffix,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                    this.headers = mapOf("Referer" to url, "User-Agent" to LILIT_UA)
                })
                found = true
            }
        }
        val subs = config.optJSONArray("subtitles")
        if (subs != null) {
            for (i in 0 until subs.length()) {
                val s = subs.optJSONObject(i) ?: continue
                val u = s.optString("url").takeIf { it.isNotBlank() } ?: continue
                val label = s.optString("label").ifBlank { "Altyazı" }
                subtitleCallback.invoke(SubtitleFile(label, if (suffix.isBlank()) u else u + suffix))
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
