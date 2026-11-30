package top.wkbin.yun139

import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 云盘短信验证码登录（生产 run.js loginBySms 链 1:1 复刻，原生网络栈）。
 *  mail.10086.cn 无 WAF/地域限制（生产从境外 GitHub Actions 都能调通），无需 WebRunner。
 *  链路：①建会话(JSESSIONID) → ②RSA 加密手机号发码 → ③表单提交验证码(302 拿 sid/RMKEY)
 *  → ④换 artifact → ⑤thirdlogin(AES-192-CBC 加密请求 / AES-CBC+ECB 双层解密) → "pc:account:authToken"。
 *  该渠道发放的是正规登录会话（30 天），配合 Engine 每日续期保活。 */
object SmsLogin {
    private const val SALT = "fetion.com.cn:"
    private val KEY1 = hexToBytes("73634235495062495331515373756c734e7253306c673d3d") // 24B AES-192-CBC
    private val KEY2 = hexToBytes("7150714477323633586746674c337538") // 16B AES-128-ECB
    private val RSA_N = BigInteger("9ec3874c5b705b9aeaffc80684f94ce59dd13dd78dfddf856081dbe4999c7c1382a335ee4fc73ed1a9efc6d923ce0862c703659e606e84df0e61f4bbf3d62e1ffa917906c70bb39d962b0b8a574d58f1d135461c3dad16de55d21b7fbcd425caec50d73ef5e8e6e6f0d86a956c8b1c70c6ab2357727d7762e084e2097be633dc1805d52cf725eda28ae1969c98508d8657c1cdb108d62bd3f94191d3de8c79432fa68d19afbfa4541492cf38c90e4bfa466740f00b5ca9159071b2d5b4fdfb55ba974e9865af5bb276fdedddab703f52f2240b861463f7622f5c22821271d46f4c89144e2128cd32f372503493a8f272e75ebe977b201c46dcd3aed0209c7635", 16)
    private val RSA_E = BigInteger("10001", 16)
    private val UA_EDGE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36 Edg/141.0.0.0"
    private val rnd = SecureRandom()

    private class Resp(val code: Int, val body: String, val headers: Map<String, List<String>>, val location: String)

    private fun req(url: String, method: String, body: ByteArray?, headers: Map<String, String>, followRedirects: Boolean = true): Resp {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.instanceFollowRedirects = followRedirects
        c.connectTimeout = 25000; c.readTimeout = 25000
        headers.forEach { (k, v) -> if (k.lowercase() != "host") c.setRequestProperty(k, v) }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body) } }
        val code = c.responseCode
        val text = try { (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
        val loc = try { c.getHeaderField("Location") ?: "" } catch (_: Exception) { "" }
        val hs = mutableMapOf<String, List<String>>()
        try { c.headerFields?.forEach { (k, v) -> if (k != null) hs[k.lowercase()] = v } } catch (_: Exception) {}
        return Resp(code, text, hs, loc)
    }

    private fun setCookies(r: Resp): Map<String, String> {
        val out = mutableMapOf<String, String>()
        r.headers["set-cookie"]?.forEach { ck ->
            val m = Regex("^\\s*([^=;]+)=([^;]*)").find(ck)
            if (m != null) out[m.groupValues[1].trim()] = m.groupValues[2].trim()
        }
        return out
    }

    // ---- 工具 ----
    private fun hexToBytes(h: String): ByteArray = ByteArray(h.length / 2) { i -> ((Character.digit(h[i * 2], 16) shl 4) + Character.digit(h[i * 2 + 1], 16)).toByte() }
    private fun sha1Hex(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** RSA PKCS#1 v1.5（与生产 run.js 手工实现完全一致：EM=00 02 PS 00 msg，modPow） */
    private fun rsaEncrypt(text: String): String {
        val k = RSA_N.bitLength() / 8
        val msg = text.toByteArray(Charsets.UTF_8)
        val psLen = k - msg.size - 3
        require(psLen >= 8) { "RSA 明文过长" }
        val ps = ByteArray(psLen); rnd.nextBytes(ps)
        for (i in ps.indices) if (ps[i] == 0.toByte()) ps[i] = 1
        val em = ByteArray(k); em[0] = 0; em[1] = 2
        System.arraycopy(ps, 0, em, 2, psLen); em[2 + psLen] = 0
        System.arraycopy(msg, 0, em, 3 + psLen, msg.size)
        val c = BigInteger(1, em).modPow(RSA_E, RSA_N)
        return Base64.getEncoder().encodeToString(hexToBytes(c.toString(16).padStart(k * 2, '0')))
    }

    private fun aesCbcEnc(plain: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); return c.doFinal(plain)
    }
    private fun aesCbcDec(ct: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); return c.doFinal(ct)
    }
    private fun aesEcbDec(ct: ByteArray, key: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES")); return c.doFinal(ct)
    }
    private fun pkcs7Unpad(b: ByteArray): ByteArray {
        val p = b[b.size - 1].toInt() and 0xff
        if (p < 1 || p > 16 || p > b.size) throw RuntimeException("thirdlogin 内层 padding 无效")
        return b.copyOfRange(0, b.size - p)
    }

    // ---- 链路 ----
    private fun getMailSession(): String {
        var lastErr: Exception? = null
        repeat(3) {
            try {
                val r = req("https://mail.10086.cn/", "GET", null, mapOf(
                    "User-Agent" to UA_EDGE,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "zh-CN,zh;q=0.9"), followRedirects = false)
                if (r.code != 200 && r.code != 302 && r.code != 301) throw RuntimeException("HTTP ${r.code}")
                val cj = setCookies(r)
                if (cj["JSESSIONID"].isNullOrEmpty()) throw RuntimeException("首页未下发 JSESSIONID（可能被风控或接口变更）")
                return cj.entries.joinToString("; ") { "${it.key}=${it.value}" }
            } catch (e: Exception) { lastErr = e; try { Thread.sleep(2000) } catch (_: InterruptedException) {} }
        }
        throw RuntimeException("建立邮箱会话失败(已重试3次): ${lastErr?.message}")
    }

    /** 发送短信验证码 */
    fun sendCode(phone: String) {
        val encPhone = rsaEncrypt(phone)
        val cguid = System.currentTimeMillis()
        val body = "<object><string name=\"loginName\">$encPhone</string><string name=\"fv\">4</string><string name=\"clientId\">1003</string><string name=\"eMode\">1</string><string name=\"loginFailureUrl\"></string><string name=\"loginSuccessUrl\"></string><string name=\"verifyCode\"></string><string name=\"version\">1.0</string><string name=\"scene\">5</string></object>"
        val sess = getMailSession()
        val r = req("https://mail.10086.cn/s?func=login:sendSmsCodeByScene&cguid=$cguid", "POST",
            body.toByteArray(Charsets.UTF_8), mapOf(
                "User-Agent" to UA_EDGE, "Content-Type" to "text/plain; charset=UTF-8",
                "Origin" to "https://mail.10086.cn", "Referer" to "https://mail.10086.cn/",
                "Accept" to "*/*", "Cookie" to sess))
        val t = r.body
        if (t.contains("S_OK") || t.contains("\"code\":\"0\"") || t.contains("\"code\":0") || t.contains("\"isSuccess\":true")) return
        throw RuntimeException("发送验证码失败: ${t.take(120)}")
    }

    private fun smsPasswordLogin(phone: String, code: String): Pair<String, String> {
        val sess = getMailSession()
        val cguid = System.currentTimeMillis()
        val password = sha1Hex(SALT + code)
        val uParam = Base64.getEncoder().encodeToString(phone.toByteArray(Charsets.UTF_8))
        val referer = "https://mail.10086.cn/default.html?&s=1&v=0&u=$uParam&m=1&ec=S035&resource=indexLogin&clientid=1003&auto=on&cguid=$cguid&mtime=45"
        val form = "UserName=${URLEncoder.encode(phone, "UTF-8")}&passOld=&auto=on&Password=$password&webIndexPagePwdLogin=1&pwdType=1&clientId=1003&authType=2"
        val r = req("https://mail.10086.cn/Login/Login.ashx", "POST", form.toByteArray(Charsets.UTF_8), mapOf(
            "User-Agent" to UA_EDGE, "Content-Type" to "application/x-www-form-urlencoded",
            "Origin" to "https://mail.10086.cn", "Referer" to referer,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Cache-Control" to "max-age=0", "Cookie" to sess), followRedirects = false)
        if (r.code != 200 && r.code != 302 && r.code != 301)
            throw RuntimeException("短信登录 HTTP ${r.code}: ${r.body.replace(Regex("\\s+"), " ").take(160)}")
        val cj = setCookies(r)
        val ec = Regex("ec=([^&]+)").find(r.location)?.groupValues?.get(1)
        if (ec != null && ec != "0" && ec != "S_OK") throw RuntimeException("登录被风控拦截(ec=$ec)")
        var sid = Regex("sid=([^&]+)").find(r.location)?.groupValues?.get(1) ?: ""
        if (sid.isEmpty()) sid = cj["Os_SSo_Sid"] ?: ""
        val rmkey = cj["RMKEY"] ?: ""
        if (sid.isEmpty()) throw RuntimeException("登录失败: 未从响应获取 sid")
        return sid to rmkey
    }

    private fun exchangeArtifact(sid: String, rmkey: String): String {
        val cguid = System.currentTimeMillis()
        val url = "https://smsrebuild1.mail.10086.cn/setting/s?func=umc%3AgetArtifact&sid=${URLEncoder.encode(sid, "UTF-8")}&cguid=$cguid"
        val r = req(url, "POST", null, mapOf(
            "Cookie" to "RMKEY=$rmkey", "Content-Type" to "text/xml; charset=utf-8", "User-Agent" to "okhttp/4.12.0"))
        val j = JSONObject(r.body)
        val art = j.optJSONObject("var")?.optString("artifact", "") ?: ""
        if (art.isEmpty()) throw RuntimeException("换 artifact 失败: code=${j.optString("code", "?")} ${j.optString("summary", r.body.take(100))}")
        return art
    }

    private fun thirdPartyLogin(phone: String, artifact: String): String {
        val bodyObj = JSONObject()
            .put("clientkey_decrypt", "l3TryM&Q+X7@dzwk)qP").put("clienttype", "886").put("cpid", "507")
            .put("dycpwd", artifact)
            .put("extInfo", JSONObject().put("ifOpenAccount", "0"))
            .put("loginMode", "0").put("msisdn", phone).put("pintype", "13")
            .put("secinfo", sha1Hex(SALT + artifact).uppercase()).put("version", "20250901")
        val iv = ByteArray(16); rnd.nextBytes(iv)
        val enc = aesCbcEnc(bodyObj.toString().toByteArray(Charsets.UTF_8), KEY1, iv)
        val payload = Base64.getEncoder().encodeToString(iv + enc)
        val r = req("https://user-njs.yun.139.com/user/thirdlogin", "POST", payload.toByteArray(Charsets.UTF_8), mapOf(
            "hcy-cool-flag" to "1", "x-huawei-channelSrc" to "10246600", "x-MM-Source" to "0",
            // 设备指纹头：服务端只要求字段结构完整，机型/分辨率不参与校验，
            // 这里用通用值，避免把开发者真实机型和屏幕参数带进公开仓库。
            "x-UserAgent" to "android|Pixel 7|android14|1.2.6|||1080x2400|10246600",
            "x-DeviceInfo" to "4|127.0.0.1|5|1.2.6|Google|Pixel 7||02-00-00-00-00-00|android 14|1080x2400|android|||",
            "Content-Type" to "text/plain;charset=UTF-8", "User-Agent" to "okhttp/3.12.2"))
        val text = r.body.trim()
        val layer1: JSONObject = if (text.startsWith("{")) try { JSONObject(text) } catch (_: Exception) { JSONObject().put("data", "") }
        else {
            val raw = try { Base64.getDecoder().decode(text) } catch (_: Exception) { ByteArray(0) }
            if (raw.size < 16) throw RuntimeException("thirdlogin 响应解析失败: ${text.take(80)}")
            val rPlain = try { aesCbcDec(raw.copyOfRange(16, raw.size), KEY1, raw.copyOfRange(0, 16)) } catch (e: Exception) { throw RuntimeException("thirdlogin 解密失败: ${e.message}") }
            try { JSONObject(String(rPlain, Charsets.UTF_8)) } catch (_: Exception) { JSONObject().put("data", "") }
        }
        val hexInner = layer1.optString("data", "")
        if (hexInner.isEmpty()) throw RuntimeException("thirdlogin 失败: ${text.take(80)}")
        val innerBytes = hexToBytes(hexInner)
        if (innerBytes.isEmpty() || innerBytes.size % 16 != 0) throw RuntimeException("thirdlogin 内层密文长度无效")
        val finalJson = String(pkcs7Unpad(aesEcbDec(innerBytes, KEY2)), Charsets.UTF_8)
        val fj = try { JSONObject(finalJson) } catch (_: Exception) { JSONObject() }
        val authToken = fj.optString("authToken", "")
        val account = fj.optString("account", phone)
        if (authToken.isEmpty()) throw RuntimeException("thirdlogin 结果缺少 authToken: ${finalJson.take(80)}")
        return "pc:$account:$authToken"
    }

    /** 短信登录主链：返回明文 authorization（"pc:手机号:令牌"，与导入解析器同格式） */
    fun fullLogin(phone: String, code: String): String {
        val (sid, rmkey) = smsPasswordLogin(phone, code)
        val artifact = exchangeArtifact(sid, rmkey)
        return thirdPartyLogin(phone, artifact)
    }
}
