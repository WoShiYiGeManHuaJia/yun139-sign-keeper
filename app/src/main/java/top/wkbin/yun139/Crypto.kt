package top.wkbin.yun139

import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 加密原语：AES-128-CBC(PKCS7) / MD5 / Base64 —— 全部 framework 自带，零第三方依赖 */
object Crypto {

    fun aes(key: String, iv: String, data: ByteArray, encrypt: Boolean): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        return c.doFinal(data)
    }

    fun aes(key: String, iv: ByteArray, data: ByteArray, encrypt: Boolean): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv)
        )
        return c.doFinal(data)
    }

    fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun b64e(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)

    fun b64d(s: String): ByteArray =
        Base64.decode(s.replace("\\s".toRegex(), ""), Base64.DEFAULT)
}
