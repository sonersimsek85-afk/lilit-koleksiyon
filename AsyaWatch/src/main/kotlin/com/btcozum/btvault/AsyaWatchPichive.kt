package com.btcozum.btvault

import com.lagradost.api.Log
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import java.security.MessageDigest

/**
 * AsyaWatch -> four.pichive.online (NP player) cozucusu.
 *
 * iframe.php sayfasi `window.NP_CONFIG` icinde kaynak listesi ve bir
 * proof-of-work kapisi (gate) yayinlar:
 *
 *   np.js: window.NP_GATE(n, ee) -> ee(n + ":MOT_u8HCc5:" + base36(n))[3] & 0xFFF == 0
 *
 * Bulunan nonce `&p=` olarak master ve altyazi adreslerine eklenir.
 * Adresler Referer istiyor; m3u8 jetonlari da ayni Referer'a bagli.
 */
object AsyaWatchPichive {

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val SALT = "MOT_u8HCc5"

    private fun solveGate(html: String, n: String, bits: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        val secret = extractSecret(html)
        if (secret.isNotEmpty()) {
            // 02.01.2027 NP_GATE bicimi: (sha256(secret + gateN + "." + nonce(radix))[word] >>> shift) == 0
            val m9 = Regex("""NP_GATE\s*=\s*function\s*\(\s*\w+\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([0-9,\s]+\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*[^;]*?\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\1\(\s*\2\s*\+\s*\w+\s*\+\s*'\s*\.\s*'\s*\+\s*\3\s*\)\s*\[(\d+)\]\s*>>>\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m9 != null) {
                val radix = m9.groupValues[4].toIntOrNull() ?: 36
                val idx = m9.groupValues[5].toIntOrNull() ?: 0
                val shift = m9.groupValues[6].toIntOrNull() ?: 20
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((secret + n + "." + nonce).toByteArray(Charsets.UTF_8)); md.reset()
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
                    val h = md.digest((secret + n + "." + nonce).toByteArray(Charsets.UTF_8)); md.reset()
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
                    val h = md.digest((n + secret + nonce + secret).toByteArray(Charsets.UTF_8)); md.reset()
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
                    val h = md.digest((n + ":" + sec6 + ":" + nonce).toByteArray(Charsets.UTF_8)); md.reset()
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

            // 24.12.2026 NP_GATE bicimi: (sha256(gateN + ":" + secret + ":" + nonce(radix))[word] & mask) == 0
            val m5 = Regex("""NP_GATE\s*=\s*function\s*\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\(([0-9,\s]+)\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*\w+\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\2\(\s*\1\s*\+\s*'\s*:\s*'\s*\+\s*\3\s*\+\s*'\s*:\s*'\s*\+\s*\5\s*\)\s*\[(\d+)\]\s*&\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m5 != null) {
                val radix = m5.groupValues[6].toIntOrNull() ?: 36
                val idx = m5.groupValues[7].toIntOrNull() ?: 0
                val mask = m5.groupValues[8].toIntOrNull() ?: 4095
                val sec5 = m5.groupValues[4].split(',').mapNotNull { it.trim().toIntOrNull() }.map { it.toChar() }.joinToString("")
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((n + ":" + sec5 + ":" + nonce).toByteArray(Charsets.UTF_8)); md.reset()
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

            // 23.12.2026 NP_GATE bicimi: (sha256(nonce + "|" + secret + "|" + gateN)[word] & mask) == 0
            val m4 = Regex("""NP_GATE\s*=\s*function\s*\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([^)]*\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*\w+\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\2\(\s*\4\s*\+\s*'\s*\|\s*'\s*\+\s*\3\s*\+\s*'\s*\|\s*'\s*\+\s*\1\s*\)\s*\[(\d+)\]\s*&\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m4 != null) {
                val radix = m4.groupValues[5].toIntOrNull() ?: 36
                val idx = m4.groupValues[6].toIntOrNull() ?: 0
                val mask = m4.groupValues[7].toIntOrNull() ?: 4095
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((nonce + "|" + secret + "|" + n).toByteArray(Charsets.UTF_8)); md.reset()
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
                    val h = md.digest((n + secret + nonce + secret).toByteArray(Charsets.UTF_8)); md.reset()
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
            // 23.12.2026 NP_GATE bicimi: sha256(nonce + "|" + secret + "|" + gateN)[word] >>> shift == 0
            val m3 = Regex("""NP_GATE\s*=\s*function\s*\(\s*(\w+)\s*,\s*(\w+)\s*\)\s*\{\s*var\s+(\w+)\s*=\s*String\.fromCharCode\([^)]*\)\s*;\s*for\s*\([^)]*\)\s*\{\s*var\s+(\w+)\s*=\s*\w+\.toString\((\d+)\)\s*;\s*if\s*\(\(\s*\2\(\s*\4\s*\+\s*'\s*\|\s*'\s*\+\s*\3\s*\+\s*'\s*\|\s*'\s*\+\s*\1\s*\)\s*\[(\d+)\]\s*>>>\s*(\d+)\s*\)\s*={2,3}\s*0\s*\)""").find(html)
            if (m3 != null) {
                val radix = m3.groupValues[5].toIntOrNull() ?: 10
                val idx = m3.groupValues[6].toIntOrNull() ?: 0
                val shift = m3.groupValues[7].toIntOrNull() ?: 20
                val off = idx * 4
                for (i in 0 until 20_000_000) {
                    val nonce = i.toString(radix)
                    val h = md.digest((nonce + "|" + secret + "|" + n).toByteArray(Charsets.UTF_8)); md.reset()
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
            // Onceki inline NP_GATE bicimi: sha256(nonce + "|" + secret + "|" + gateN)[4] >>> (32 - bits) == 0
            val shift = (32 - bits).coerceIn(1, 31)
            for (i in 0 until 20_000_000) {
                val nonce = i.toString(36)
                val h = md.digest((nonce + "|" + secret + "|" + n).toByteArray(Charsets.UTF_8))
                md.reset()
                val w4 = ((h[16].toInt() and 0xFF) shl 24) or
                    ((h[17].toInt() and 0xFF) shl 16) or
                    ((h[18].toInt() and 0xFF) shl 8) or
                    (h[19].toInt() and 0xFF)
                if ((w4 ushr shift) == 0) return nonce
            }
            return ""
        }
        // Eski sabit bicim: sha256(gateN:nonce)[0..3] >>> (32-bits) == 0
        val shift = (32 - bits).coerceIn(1, 31)
        for (i in 0 until 20_000_000) {
            val nonce = i.toString()
            val h = md.digest((n + ":" + nonce).toByteArray(Charsets.UTF_8)); md.reset()
            val w0 = ((h[0].toInt() and 0xFF) shl 24) or
                ((h[1].toInt() and 0xFF) shl 16) or
                ((h[2].toInt() and 0xFF) shl 8) or
                (h[3].toInt() and 0xFF)
            if ((w0 ushr shift) == 0) return nonce
        }
        return ""
    }

    private fun extractSecret(html: String): String {
        return Regex("String\\.fromCharCode\\(([0-9,\\s]+)\\)").find(html)
            ?.groupValues?.get(1)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.isNotEmpty() }?.map { it.toChar() }?.joinToString("") ?: ""
    }

    private fun extractConfig(html: String): JSONObject? {
        val start = html.indexOf("window.NP_CONFIG")
        if (start < 0) return null
        val braceStart = html.indexOf('{', start)
        if (braceStart < 0) return null
        val endMarker = html.indexOf("window.localStorage2", braceStart).let {
            if (it < 0) html.indexOf("</script>", braceStart) else it
        }
        if (endMarker < 0) return null
        var json = html.substring(braceStart, endMarker).trim()
        json = json.removeSuffix(";").trim()
        // NP_CONFIG her zaman } ile biter
        val lastBrace = json.lastIndexOf('}')
        if (lastBrace >= 0) json = json.substring(0, lastBrace + 1)
        return try {
            JSONObject(json)
        } catch (e: Exception) {
            Log.e("AsyaWatchPichive", "NP_CONFIG parse hatasi: ${e.message}")
            null
        }
    }

    suspend fun resolve(
        iframeUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // iframe sayfasi site refereri istiyor; m3u8 istegi ise iframe refereri istiyor.
        val siteReferer = "https://asyawatch.com/"
        val html = try {
            app.get(
                iframeUrl,
                headers = mapOf("User-Agent" to USER_AGENT, "Referer" to siteReferer)
            ).text
        } catch (e: Exception) {
            Log.e("AsyaWatchPichive", "iframe alinamadi: ${e.message}")
            return false
        }

        val config = extractConfig(html) ?: return false
        val gate = config.optJSONObject("gate")
        val gateN = gate?.optString("n").orEmpty()
        val gateBits = gate?.optInt("b", 12) ?: 12
        val suffix = if (gateN.isNotBlank()) solveGate(html, gateN, gateBits).takeIf { it.isNotBlank() }?.let { "&p=$it" } ?: "" else ""

        var found = false
        val sources = config.optJSONArray("sources")
        if (sources != null) {
            for (i in 0 until sources.length()) {
                val src = sources.optJSONObject(i) ?: continue
                val master = src.optString("master").takeIf { it.isNotBlank() } ?: continue
                val quality = src.optString("title").ifBlank { "AsyaWatch" }
                val url = if (suffix.isEmpty()) master else master + suffix
                callback.invoke(
                    newExtractorLink(
                        source = "AsyaWatch",
                        name = "$quality",
                        url = url,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = iframeUrl
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf(
                            "User-Agent" to USER_AGENT,
                            "Referer" to iframeUrl
                        )
                    }
                )
                found = true
            }
        }

        val subs = config.optJSONArray("subtitles")
        if (subs != null) {
            for (i in 0 until subs.length()) {
                val sub = subs.optJSONObject(i) ?: continue
                val url = sub.optString("url").takeIf { it.isNotBlank() } ?: continue
                val label = sub.optString("label").ifBlank { "Altyazı" }
                subtitleCallback.invoke(
                    SubtitleFile(label, if (suffix.isEmpty()) url else url + suffix)
                )
            }
        }

        return found
    }
}
