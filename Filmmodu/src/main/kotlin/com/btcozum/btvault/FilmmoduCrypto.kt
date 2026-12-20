package com.btcozum.btvault

import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object FilmmoduCrypto {
    private fun evpBytesToKey(pass: ByteArray, salt: ByteArray, total: Int): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        val out = ByteArray(total)
        var prev = ByteArray(0)
        var pos = 0
        while (pos < total) {
            md.reset()
            md.update(prev)
            md.update(pass)
            md.update(salt)
            prev = md.digest()
            val n = minOf(prev.size, total - pos)
            System.arraycopy(prev, 0, out, pos, n)
            pos += n
        }
        return out
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    /** CryptoJS.AES.decrypt(json, passphrase) ile sifrelenmis {ct, iv, s} paketini cozer. */
    fun decryptCryptoJsJson(passphrase: String, ctB64: String, ivHex: String, saltHex: String): String? {
        return try {
            val ct = Base64.decode(ctB64, Base64.DEFAULT)
            val iv = hexToBytes(ivHex)
            val salt = hexToBytes(saltHex)
            val km = evpBytesToKey(passphrase.toByteArray(Charsets.UTF_8), salt, 48)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(km, 0, 32, "AES"),
                IvParameterSpec(iv)
            )
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
