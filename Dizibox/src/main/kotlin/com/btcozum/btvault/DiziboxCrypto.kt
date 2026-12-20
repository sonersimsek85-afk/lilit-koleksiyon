package com.btcozum.btvault

import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** OpenSSL "Salted__" ve CryptoJS AES sifrelerini cozen bagimsiz yardimci. */
object DiziboxCrypto {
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

    fun decryptOpenSsl(cipherB64: String, passphrase: String): String? {
        return try {
            val ct = Base64.decode(cipherB64, Base64.DEFAULT)
            if (ct.size < 32 || String(ct, 0, 8, Charsets.ISO_8859_1) != "Salted__") return null
            val salt = ct.copyOfRange(8, 16)
            val data = ct.copyOfRange(16, ct.size)
            val km = evpBytesToKey(passphrase.toByteArray(Charsets.UTF_8), salt, 48)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(km, 0, 32, "AES"),
                IvParameterSpec(km, 32, 16)
            )
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
