package top.wkbin.yun139

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 移动云盘(m.mcloud.139.com)签到引擎 —— cy_autosign_v2.py 的 Kotlin 本地移植 */
object Engine {
    const val UA = "MCloudApp/10.3.0"
    const val REFRESH_DAYS = 30
    /**
     * 云盘 App 的设备标识（SMID，65 字节随机数的 Base64）。
     *
     * ★ 2026-12-01 抓包实锤：`/ycloud/signin/page/receiveV3` 领豆接口**强制校验**这个值——
     *   - 传空串   → code=615「活动太火爆啦，兑换失败」
     *   - 传随机值 → code=614「活动太火爆啦，锁定失败」
     *   - 传真机值 → code=0，正常到账
     *   即：不填或填错 = 任务做完了豆子永远领不到。
     *
     * ⚠ 2026-12-01 追加实测（关键）：这个值**不与手机绑定**，也不与账号绑定。
     *   - 传任意"服务端注册过的"真机值 → code=0，任何账号、任何手机都能用（A/B/C 三个值互测全过）
     *   - 传随机 65 字节         → code=614（服务端有一份已注册 SMID 白名单）
     *   所以分享给别人**不需要让对方抓包**：程序里内置一组有效值，逐个试到 code=0 即可。
     */
    /** 已知可用的 SMID 池。仓库源码里为空，由本地 signing.properties 的 smidPool 注入
     *  BuildConfig.SMID_POOL（构建时逗号分隔）。没有配置时不内置任何值，走"用户自己填"路径。 */
    private val DEV_ID_POOL: Array<String> = try {
        top.wkbin.yun139.BuildConfig.SMID_POOL.split(",")
            .map { it.trim() }.filter { it.isNotBlank() }.toTypedArray()
    } catch (_: Throwable) { emptyArray() }

    @Volatile
    var DEV_ID: String = DEV_ID_POOL.firstOrNull() ?: ""
        private set

    fun setDeviceId(id: String) { if (id.isNotBlank()) DEV_ID = id.trim() }

    /** 内置池里有几组可用通道（UI 只报数量，不暴露值） */
    fun deviceIdPoolSize(): Int = DEV_ID_POOL.size

    /** 池里有没有值（UI 据此决定提示文案） */
    fun hasBuiltInDeviceId(): Boolean = DEV_ID_POOL.isNotEmpty()

    /** 换下一个池内 deviceId（当前值被判无效时调用） */
    fun rotateDeviceId() {
        val cur = DEV_ID_POOL.indexOf(DEV_ID)
        val next = if (cur < 0) 0 else (cur + 1).mod(DEV_ID_POOL.size)
        DEV_ID = DEV_ID_POOL[next]
        RunLog.add("🔄 领豆 deviceId 轮换到 #${next + 1}")
    }
    /** H5 浏览器 UA（vip.yun.139.com / m.mcloud.139.com 的 H5 接口用） */
    const val UA_H5 = "Mozilla/5.0 (Linux; Android 14; Pixel 7 Build/UQ1A.240205.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/136.0.0.0 Mobile Safari/537.36"
    class TokenDead(msg: String) : Exception(msg)
    fun bjd(fmt: String): SimpleDateFormat = SimpleDateFormat(fmt, Locale.CHINA).apply { timeZone = TimeZone.getTimeZone("Asia/Shanghai") }

    fun http(url: String, method: String, body: ByteArray?, headers: Map<String, String>, tries: Int = 3): Pair<Int, String> {
        var last: Exception? = null
        for (a in 1..tries) {
            try {
                // 2026-11-03：优先原生 HTTP 直连（快、稳、不依赖 WebView 生命周期）；
                // 原生链路异常时回退 WebView fetch（部分接口依赖页面 cookie 上下文）。
                try {
                    return httpDirect(url, method, body, headers)
                } catch (e: Exception) {
                    last = e
                    val (code, txt) = WebRunner.http(url, method, body, headers)
                    if (code == 0 && txt.startsWith("FETCH_ERR")) throw RuntimeException(txt.take(150))
                    return Pair(code, txt)
                }
            } catch (e: Exception) {
                last = e
                if (a < tries) Thread.sleep(2000L * a)
            }
        }
        throw RuntimeException("网络连续${tries}次失败: ${last?.javaClass?.simpleName} ${last?.message?.take(80)}")
    }

    fun parseAuth(auth: String): Triple<String, String, String> {
        val raw = auth.replace("Basic ", "").trim()
        val dec = String(Base64.getDecoder().decode(raw + "=".repeat((4 - raw.length % 4) % 4)))
        val parts = dec.split(":")
        require(parts.size >= 3) { "authorization 格式非法" }
        return Triple(parts[0], parts[1], parts.drop(2).joinToString(":"))
    }

    /** 原生 HTTP 直连（不经过 WebView/JS fetch），返回 (HTTP码, 响应体)。
     *  2026-11-03：WebView fetch 链路在 App 内极易卡死（无 cookie 上下文/生命周期不稳），
     *  开源项目 caiyun-ref 的做法是纯 HTTP，这里照抄。 */
    fun httpDirect(url: String, method: String, body: ByteArray?, headers: Map<String, String>, timeoutMs: Int = 20000): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.instanceFollowRedirects = false
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Length", body.size.toString())
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        val txt = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
        conn.disconnect()
        return Pair(code, txt)
    }

    fun tokenExpiry(token: String): Long? {
        val segs = token.split("|")
        if (segs.size < 4) return null
        return segs[3].toLongOrNull()
    }

    fun refresh(phone: String, token: String): String {
        val body = "<root><token>$token</token><account>$phone</account><clienttype>656</clienttype></root>".toByteArray()
        val (_, text) = http("https://aas.caiyun.feixin.10086.cn:443/tellin/authTokenRefresh.do", "POST", body,
            mapOf("User-Agent" to "okhttp/4.12.0", "Content-Type" to "application/xml;charset=UTF-8", "Accept" to "application/xml"))
        val ret = Regex("<return[^>]*>([^<]*)</return>").find(text)?.groupValues?.get(1) ?: "?"
        val tok = Regex("<token[^>]*>([^<]*)</token>").find(text)?.groupValues?.get(1)
        val desc = Regex("<desc[^>]*>([^<]*)</desc>").find(text)?.groupValues?.get(1) ?: "?"
        if (ret != "0" || tok == null) {
            if (ret == "4006") throw TokenDead("续期 return=4006 desc=$desc（令牌彻底失效，需重新短信登录云盘抓取 authorization）")
            throw RuntimeException("续期失败 return=$ret desc=$desc")
        }
        return tok
    }

    fun getJwt(auth: String, account: String): String {
        val edgeUa = "MCloudApp/10.3.0"
        var sso = ""
        var last: Exception? = null
        // 2026-11-03：querySpecToken 走 user-njs（原生 HTTP，不用 WebView）
        for (h in listOf("https://user-njs.yun.139.com", "https://orches.yun.139.com", "https://yun.139.com")) {
            try {
                val path = if (h.contains("user-njs")) "/user/querySpecTokenV2" else "/orchestration/auth-rebuild/token/v1.0/querySpecToken"
                val payload = if (h.contains("user-njs"))
                    JSONObject().put("account", account).put("toSourceId", "001005").toString()
                else JSONObject().put("account", account).put("toSourceId", "001005").toString()
                val (code, text) = httpDirect(h + path, "POST", payload.toByteArray(),
                    mapOf("Authorization" to auth, "Content-Type" to "application/json",
                          "User-Agent" to edgeUa, "Referer" to "https://yun.139.com/w/", "Accept" to "application/json"))
                if (!text.trimStart().startsWith("{")) throw RuntimeException("querySpecToken 非JSON($h): ${text.take(100)}")
                val j = JSONObject(text)
                if (j.optString("code") != "0" && j.optString("success") != "true") {
                    val c = j.optString("code"); val m = j.optString("msg") + j.optString("message")
                    if (c == "1010010015" || m.contains("鉴权")) throw TokenDead("服务端拒绝令牌(code=$c msg=$m)——请重新短信登录云盘抓取 authorization")
                    throw RuntimeException("querySpecToken code=$c msg=$m via=$h")
                }
                val d = j.optJSONObject("data") ?: throw RuntimeException("缺 data via=$h: ${text.take(80)}")
                sso = d.optString("token")
                if (sso.isBlank()) throw RuntimeException("querySpecToken data.token 为空 via=$h: ${text.take(80)}")
                break
            } catch (e: TokenDead) { throw e } catch (e: Exception) { last = e }
        }
        if (sso.isBlank()) throw last ?: RuntimeException("querySpecToken 全部主机失败")
        // 2026-11-03：改用纯 HTTP tyrzLogin 换 jwt（开源项目 caiyun-ref 同款，已沙箱实测通过）。
        // 旧实现走 WebView 打开云朵页换 cookie —— 在 App 内极易卡死（几十秒到数分钟），
        // 而接口其实只需要 h5 签名头，完全可以直连。
        return tyrzLogin(sso)
    }

    /** H5 签名盐（云朵 H5 前端 JS 内公开常量，非账号凭据） */
    private const val H5_SALT = "sekaMdYYLIZfbCfm"

    /** 云朵服务器时间（毫秒）。取不到就退回本地时间。 */
    private fun cloudServerTime(): Long = try {
        val (_, t) = httpDirect("https://m.mcloud.139.com/ycloud/api/timestamp", "GET", null,
            mapOf("User-Agent" to UA_CLOUD, "Accept" to "*/*"), 5000)
        val v = JSONObject(t).opt("result")
        when (v) { is Number -> v.toLong(); is String -> v.toLongOrNull() ?: System.currentTimeMillis(); else -> System.currentTimeMillis() }
    } catch (_: Exception) { System.currentTimeMillis() }

    /** 纯 HTTP tyrzLogin：sso 票 → jwtToken（替代 WebView 换 cookie）。
     *  签名 = md5(salt + requestId + timestamp + nonce + salt)（开源项目 caiyun-ref h5_signature.go 同款）。 */
    private fun tyrzLogin(sso: String): String {
        val ref = "https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin" +
            "&sourceid=1097&enableShare=1&to" + "ken=" + sso
        var last: Exception? = null
        for (host in listOf("https://m.mcloud.139.com", "https://gp.mcloud.139.com")) {
            for (round in 1..2) {
                try {
                    val rid = java.util.UUID.randomUUID().toString()
                    val nonce = java.util.UUID.randomUUID().toString()
                    val ts = cloudServerTime()
                    val sig = md5Hex(H5_SALT + rid + ts + nonce + H5_SALT)
                    val body = JSONObject().put("token", sso).put("openAccount", 0)
                        .put("marketName", "sign_in_3").put("sourceId", "1097").toString().toByteArray()
                    val (code, text) = httpDirect("$host/ycloud/auth-service/auth/tyrzLogin", "POST", body,
                        mapOf("Content-Type" to "application/json;charset=UTF-8",
                            "x-request-id" to rid, "x-timestamp" to ts.toString(), "x-nonce" to nonce,
                            "x-signature" to sig, "showLoading" to "true",
                            "Origin" to "https://m.mcloud.139.com", "Referer" to ref,
                            "X-Requested-With" to "com.chinamobile.mcloud",
                            "activityid" to "sign_in_3", "appversion" to "13.2.5.0",
                            "User-Agent" to UA_CLOUD, "Accept" to "*/*"))
                    if (code !in 200..299) throw RuntimeException("tyrzLogin HTTP $code")
                    val j = JSONObject(text)
                    val token = j.optJSONObject("result")?.optString("token") ?: ""
                    if (j.optInt("code", -1) == 0 && token.isNotBlank()) return token
                    throw RuntimeException("tyrzLogin 失败: ${text.take(120)}")
                } catch (e: Exception) {
                    last = e
                    if (round < 2) Thread.sleep(800L)
                }
            }
        }
        throw RuntimeException("tyrzLogin 全部候选失败: ${last?.message?.take(120)}")
    }

    private fun md5Hex(s: String): String {
        val md = java.security.MessageDigest.getInstance("MD5")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun signState(jwt: String, today: Int): Boolean {
        val h = mapOf("Host" to "m.mcloud.139.com", "jwtToken" to jwt, "Origin" to "https://m.mcloud.139.com",
            "Referer" to "https://m.mcloud.139.com/", "Accept" to "application/json, text/plain, */*",
            "X-Requested-With" to "XMLHttpRequest", "User-Agent" to UA)
        val (c, text) = http("https://m.mcloud.139.com/ycloud/signin/page/infoV3?client=app", "GET", null, h)
        val root = try { JSONObject(text) } catch (_: Exception) { throw RuntimeException("infoV3 非JSON(HTTP$c): ${text.take(80)}") }
        val cal = root.optJSONObject("result")?.optJSONArray("cal") ?: throw RuntimeException("infoV3 缺 result.cal: ${text.take(200)}")
        for (i in 0 until cal.length()) {
            val c = cal.optJSONObject(i) ?: continue
            if (!c.optBoolean("currentMonth")) continue
            val d = c.get("d").toString().toIntOrNull() ?: continue
            if (d == today) return c.optBoolean("s")
        }
        return false
    }

    // ================= 云朵任务引擎（生产 run.js「已实测可用」同款）=================
    // 只做 stepTypeSet 含 "click" 的一键类任务（点击即推进/完成）；奖励自动进待领清单，由 receiveClouds 收账
    private val CY_HOSTS = listOf("https://caiyun.feixin.10086.cn:7071", "https://caiyun.feixin.10086.cn", "https://yun.139.com")
    private val UA_CLOUD = "Mozilla/5.0 (Linux; Android 12; Mi 10 Pro Build/SKQ1.211006.001; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/99.0.4844.88 Mobile Safari/537.36 MCloudApp/10.3.0"

    fun cyReq(jwt: String, urlPath: String): String {
        var lastErr: Exception? = null
        for (h in CY_HOSTS) {
            try {
                val conn = URL(h + urlPath).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"; conn.connectTimeout = 20000; conn.readTimeout = 20000
                conn.setRequestProperty("User-Agent", UA_CLOUD)
                conn.setRequestProperty("jwtToken", jwt)
                conn.setRequestProperty("Accept", "*/*")
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
                if (code !in 200..299) throw RuntimeException("HTTP $code")
                if (JSONObject(text).optString("code") != "0") throw RuntimeException("code=${JSONObject(text).optString("code")}")
                return text
            } catch (e: Exception) { lastErr = e }
        }
        throw RuntimeException("任务接口全部主机失败: ${lastErr?.message?.take(80)}")
    }

    private data class CloudTask(
        val id: String, val name: String, val state: String, val steps: List<String>,
        val currStep: Int = 0, val process: Int = 0
    )

    /** 需要"真的去用一次某功能"才推进的任务 id（2026-12-01 抓包实锤）
     *  609 和AI助手对话 / 547 加入知识库 走接口；585 AI相机 需要 App 内拍照，只能到第二步 */
    private val AI_TASKS = setOf("609", "547")

    /** 云朵任务列表（2026-11-03 对齐开源项目 caiyun-ref：taskListV3，直连 m.mcloud.139.com）。
     *  老接口 /market/signin/task/taskList 走 caiyun.feixin 域，在 App 内同样易卡。 */
    private fun fetchTaskList(jwt: String): List<CloudTask> {
        val out = mutableListOf<CloudTask>()
        val h = cloudHeaders(jwt)
        val body = JSONObject().put("marketname", "sign_in_3").put("client", 0)
            .put("clientVersion", "13.2.5").toString().toByteArray()
        val text = try {
            val (c, t) = http("https://m.mcloud.139.com/ycloud/signin/task/taskListV3", "POST", body, h, 1)
            if (c !in 200..299) return out else t
        } catch (_: Exception) { return out }
        val arr = try { JSONObject(text).optJSONArray("result") } catch (_: Exception) { null } ?: return out
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val steps = mutableListOf<String>()
            val sa = t.optJSONArray("stepTypeSet")
            if (sa != null) for (k in 0 until sa.length()) steps.add(sa.optString(k))
            val st = t.optJSONArray("steps")
            if (st != null) for (k in 0 until st.length()) steps.add(st.optString(k))
            out.add(CloudTask(t.optString("id"), t.optString("name").replace(Regex("<[^>]*>"), ""),
                t.optString("state"), steps.distinct(),
                t.optInt("currstep", 0), t.optInt("process", 0)))
        }
        return out
    }

    /** 云朵接口通用头（jwtToken + activityId + appVersion + deviceId），对齐开源项目 signInMarketHeaders */
    private fun cloudHeaders(jwt: String): Map<String, String> = mapOf(
        "jwtToken" to jwt, "jwttoken" to jwt,
        "User-Agent" to UA_CLOUD,
        "X-Requested-With" to "com.chinamobile.mcloud",
        "Origin" to "https://m.mcloud.139.com",
        "Referer" to "https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin&sourceid=1097",
        "activityId" to "sign_in_3", "activityid" to "sign_in_3",
        "appVersion" to "13.2.5.0", "appversion" to "13.2.5.0",
        "deviceId" to DEV_ID, "Accept" to "*/*"
    )

    /** 点击推进任务（直连 m.mcloud.139.com，新旧路径都试） */
    private fun clickTask(jwt: String, id: String): Boolean {
        val h = cloudHeaders(jwt)
        for (u in listOf(
            "https://m.mcloud.139.com/ycloud/signin/task/click?key=task&id=$id",
            "https://caiyun.feixin.10086.cn/market/signin/task/click?key=task&id=$id")) {
            try {
                val (c, t) = http(u, "GET", null, h, 1)
                if (c in 200..299 && JSONObject(t).optString("code") == "0") return true
            } catch (_: Exception) { }
        }
        return false
    }

    /** 领取指定任务奖励（开源项目 receiveTask 同款） */
    private fun receiveTaskReward(jwt: String, id: String): Boolean = try {
        val (c, t) = http("https://m.mcloud.139.com/ycloud/signin/page/receiveTask?taskId=$id", "GET", null, cloudHeaders(jwt), 1)
        c in 200..299 && JSONObject(t).optString("code") == "0"
    } catch (_: Exception) { false }

    /** 向云朵中心注册 deviceId（新版任务中心要求，开源项目 doTaskPost 同款） */
    /** 向云朵中心注册 deviceId / 单任务行为（开源项目 doTaskPost 同款，taskId 可空=仅注册设备） */
    private fun doTaskPost(jwt: String, taskId: String = ""): Boolean = try {
        val body = JSONObject().put("client", "app").put("deviceId", DEV_ID)
        if (taskId.isNotBlank()) body.put("taskId", taskId)
        val (c, t) = http("https://m.mcloud.139.com/ycloud/signin/page/doTaskPost", "POST",
            body.toString().toByteArray(), cloudHeaders(jwt), 1)
        c in 200..299 && JSONObject(t).optString("code") == "0"
    } catch (_: Exception) { false }

    /** 做任务：一键类多步推进 + AI类真用一次 + 上传/分享真实任务；返回已完成任务名列表 */
    fun doEasyTasks(jwt: String, acc: Account? = null): List<String> {
        val done = mutableListOf<String>()
        // ⓪ 注册 deviceId（新版云朵中心要求，开源项目 doTaskPost 同款）
        doTaskPost(jwt)
        // ① AI 类任务：必须先真的用一次功能（否则点 click 只涨 currstep 不变 FINISH）
        if (acc != null) {
            try {
                val before = fetchTaskList(jwt).filter { it.id in AI_TASKS && it.state != "FINISH" }
                if (before.isNotEmpty()) {
                    for (t in before) {
                        when (t.id) {
                            "609" -> TaskAi.chat(acc)
                            "547" -> TaskAi.joinKnowledgeBase(acc)
                        }
                        try { Thread.sleep(600) } catch (_: InterruptedException) { }
                    }
                }
            } catch (_: Exception) { }
        }
        // ② 一键类任务：多轮推进。判定"有进展"用 currstep/process 变化，不再只看 click 返回值
        //   （click 恒返回 code=0，之前无脑累加导致每轮都"有进展"，任务其实没动）
        try {
            var prevSig: String? = null
            for (round in 0 until 4) {
                val list = fetchTaskList(jwt)
                val sig = list.joinToString("|") { "${it.id}:${it.state}:${it.currStep}:${it.process}" }
                if (sig == prevSig) break
                prevSig = sig
                for (t in list) {
                    if (t.state == "FINISH") continue
                    if (!t.steps.contains("click")) continue
                    if (clickTask(jwt, t.id)) {
                        try { Thread.sleep(450) } catch (_: InterruptedException) { }
                    }
                }
                for (t in fetchTaskList(jwt)) if (t.state == "FINISH") done.add(t.name)
            }
        } catch (_: Exception) { }
        // ③ 上传/分享真实任务（需要 Account）
        if (acc != null) {
            try {
                val real = TaskExtra.runRealTasks(jwt, acc.bodyB64, acc.phone,
                    { id -> doTaskPost(jwt, id) },
                    { id -> clickTask(jwt, id) })
                done.addAll(real)
            } catch (_: Exception) { }
        }
        // ④ 领任务奖励：只对"本次运行里刚变 FINISH"的领，避免每次全量刷一遍
        try {
            for (t in fetchTaskList(jwt)) {
                if (t.state == "FINISH" && t.id.isNotBlank()) {
                    if (receiveTaskReward(jwt, t.id)) done.add(t.name)
                }
            }
        } catch (_: Exception) { }
        return done.distinct()
    }

    /** 云朵气泡领取 v2（JS 包深挖实锤）：页面「一键领取」按钮原始参数 = POST receiveV3 {"cloudId":"","cloudType":4}
     *  （139newsignin chunk：n("receivePoints",{cloudId:"",cloudType:4})），cloudType=4 清全部类型含 type1 连签豆；
     *  再对仍带 recordId 的项逐个 receiveV3 兜底（生产 receiveViaApi 注释：type3 大额奖励浏览器点击触发不了）。
     *  本轮到账豆数 = infoV3.result.total 前后差值（最真实）。返回 Pair(领取豆数, 剩余提示)。 */
    private fun cloudNum(jwt: String, h: Map<String, String>): Int = try {
        val (_, t) = http("https://m.mcloud.139.com/ycloud/signin/page/getCloudNum", "GET", null, h)
        val j = JSONObject(t)
        j.optInt("result", j.optJSONObject("data")?.optInt("cloudNum", -1) ?: -1)
    } catch (_: Exception) { -1 }

    /** 查账号当前云朵豆数（UI 点卡片用）。≥0=豆数，-1=失败。直连 HTTP（不走 WebView） */
    fun queryCloudNum(acc: Account): Int = try {
        fun fetch(jwt: String): Int {
            val conn = java.net.URL("https://m.mcloud.139.com/ycloud/signin/page/getCloudNum").openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("jwtToken", jwt)
            conn.setRequestProperty("activityid", "sign_in_3")
            conn.setRequestProperty("appversion", "13.2.4.0")
            conn.setRequestProperty("X-Requested-With", "com.chinamobile.mcloud")
            val code = conn.responseCode
            val body = conn.inputStream.bufferedReader().readText()
            if (code != 200) throw RuntimeException("HTTP $code")
            return JSONObject(body).optInt("result", -1)
        }
        // 优先用缓存 jwt（点卡片展开不应触发 WebView 换 jwt，否则卡"加载中"十几秒到几分钟），
        // 缓存失效/为空才回源 getJwt，成功后回写缓存
        var r = if (acc.jwt.isNotBlank()) try { fetch(acc.jwt) } catch (_: Exception) { -1 } else -1
        if (r < 0) {
                    // 回源换 jwt（纯 HTTP：querySpecTokenV2 + tyrzLogin，不走 WebView）
                    // 注意：acc.phone 可能为空（导入时未解析），必须从 authorization 里解析出手机号，
                    // 否则 querySpecTokenV2 的 account 为空 → 拿不到 sso → 豆子查询失败。
                    val phone = if (acc.phone.isNotBlank()) acc.phone else try { parseAuth(acc.bodyB64).second } catch (_: Exception) { "" }
                    val jwt = try { getJwt(acc.bodyB64, phone) } catch (e: Exception) {
                        RunLog.add("❌ 豆子: 换 jwt 失败 ${e.message?.take(70)}"); "" }
                    if (jwt.isBlank()) -1 else {
                        acc.jwt = jwt
                        if (phone.isNotBlank()) acc.phone = phone
                        val v = try { fetch(jwt) } catch (e: Exception) { RunLog.add("❌ 豆子: getCloudNum ${e.message?.take(50)}"); -1 }
                        if (v >= 0) RunLog.add("ℹ️ 豆子($phone): $v")
                        v
                    }
        }
        r
    } catch (_: Exception) { -1 }

    /** 云盘空间查询结果 */
    data class CloudSpace(val used: String, val total: String)

    /** 查云盘空间（纯 HTTP，2026-11-03 沙箱端到端实锤）：
     *  ① POST user-njs /user/getUser   ← authorization  → 返回 userDomainId
     *  ② POST user-njs /user/disk/getPersonalDiskInfo {"userDomainId"} → freeDiskSize/diskSize（KB）
     *  全程不需要 WebView / cookie / jwt，因此点卡片是秒级返回。
     *  失败返回 null。 */
    /** 一步到位：HTTP 请求 + 捕获响应 Set-Cookie（返回 (code, body, cookiePairs)）。
     *  2026-11-03：vip.yun.139.com 的 m4c 接口靠 ssoLogin 下发的 mc_* cookie 鉴权，
     *  权威空间接口 querySpaceQuotaDetail 就走这条。 */
    fun httpDirectWithCookies(url: String, method: String, body: ByteArray?, headers: Map<String, String>,
                              timeoutMs: Int = 20000): Triple<Int, String, List<Pair<String, String>>> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.instanceFollowRedirects = false
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Length", body.size.toString())
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        val txt = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
        val pairs = mutableListOf<Pair<String, String>>()
        for (sc in (conn.headerFields["Set-Cookie"] ?: emptyList())) {
            val v = sc.substringBefore(";").trim()
            if (v.contains("=")) {
                val n = v.substringBefore("=").trim()
                val val2 = v.substringAfter("=").trim()
                if (n.isNotEmpty() && val2.isNotEmpty()) pairs.add(n to val2)
            }
        }
        conn.disconnect()
        return Triple(code, txt, pairs)
    }

    /** 云盘空间（权威口径，2026-11-03 沙箱实锤，与用户 HAR 完全一致）：
     *  ① authorization → user-njs /user/querySpecTokenV2 → sso 票
     *  ② POST vip.yun.139.com /m4c/login/ssoLogin {ticket,source:"10011"} → 响应头下发 6 个 mc_* cookie
     *  ③ POST vip.yun.139.com /m4c/userDetail/querySpaceQuotaDetail {sourceId:"10011"}
     *     → data.totalSize（总容量，单位 MB）/ data.usedSize（已用，单位 MB）
     *     实测 8649728MB = 8.25TB、139584MB = 136.31GB，与官方「我的空间」页一致。
     *  失败返回 null。 */
    fun queryCloudSpace(acc: Account): CloudSpace? {
        try {
            val phone = if (acc.phone.isNotBlank()) acc.phone else try { parseAuth(acc.bodyB64).second } catch (_: Exception) { "" }
            if (phone.isBlank()) { RunLog.add("❌ 空间: 缺手机号"); return null }
            // ① sso 票
            val sso = try {
                val (c, t) = http("https://user-njs.yun.139.com/user/querySpecTokenV2", "POST",
                    JSONObject().put("account", phone).put("toSourceId", "001005").toString().toByteArray(),
                    mapOf("Authorization" to acc.bodyB64, "Content-Type" to "application/json",
                        "User-Agent" to UA_H5, "Referer" to "https://yun.139.com/w/", "Accept" to "application/json"), 1)
                if (c != 200) { RunLog.add("❌ 空间: querySpecToken HTTP $c"); return null }
                val tk = JSONObject(t).optJSONObject("data")?.optString("token").orEmpty()
                if (tk.isBlank()) { RunLog.add("❌ 空间: sso 票为空"); return null }
                tk
            } catch (e: Exception) { RunLog.add("❌ 空间: sso 失败 ${e.message?.take(60)}"); return null }
            // ② ssoLogin → mc_* cookie
            val UA_H5_LOCAL = UA_H5
            val (c2, _, cookies) = httpDirectWithCookies(
                "https://vip.yun.139.com/m4c/login/ssoLogin", "POST",
                JSONObject().put("ticket", sso).put("source", "10011").put("channelSrc", "").toString().toByteArray(),
                mapOf("Content-Type" to "application/json", "X-Requested-With" to "com.chinamobile.mcloud",
                    "User-Agent" to UA_H5_LOCAL, "Origin" to "https://vip.yun.139.com"))
            if (c2 !in 200..299) { RunLog.add("❌ 空间: ssoLogin HTTP $c2"); return null }
            if (cookies.isEmpty()) { RunLog.add("❌ 空间: ssoLogin 未下发 cookie"); return null }
            val ck = cookies.joinToString("; ") { "${it.first}=${it.second}" }
            // ③ 权威空间
            val (c3, t3) = http("https://vip.yun.139.com/m4c/userDetail/querySpaceQuotaDetail", "POST",
                JSONObject().put("sourceId", "10011").toString().toByteArray(),
                mapOf("Content-Type" to "application/json", "X-Requested-With" to "com.chinamobile.mcloud",
                    "User-Agent" to UA_H5_LOCAL, "cookie" to ck,
                    "Referer" to "https://vip.yun.139.com/vip/mySpace?sourceid=10011",
                    "Origin" to "https://vip.yun.139.com"), 1)
            if (c3 !in 200..299) { RunLog.add("❌ 空间: quota HTTP $c3"); return null }
            val j = JSONObject(t3)
            if (j.optString("resultCode") != "0") { RunLog.add("❌ 空间: ${j.optString("resultDesc")}"); return null }
            val d = j.optJSONObject("data") ?: return null
            val total = d.optDouble("totalSize", -1.0)
            val used = d.optDouble("usedSize", -1.0)
            if (total <= 0 || used < 0) { RunLog.add("❌ 空间: 数值异常 total=$total used=$used"); return null }
            RunLog.add("ℹ️ 空间($phone): 总${total.toLong()}MB 已用${used.toLong()}MB")
            return CloudSpace(fmtSize(used.toLong()), fmtSize(total.toLong()))
        } catch (e: Exception) {
            RunLog.add("❌ 空间异常: ${e.message?.take(60)}")
            return null
        }
    }

    private fun regexCookie(ck: String?, name: String): String? {
        if (ck.isNullOrEmpty()) return null
        val m = Regex("(?:^|;\\s*)$name=([^;]+)").find(ck) ?: return null
        return m.groupValues[1]
    }

    /** 数值单位为 MB（querySpaceQuotaDetail 实测：totalSize=8649728 → 8.25TB，usedSize=139584 → 136.31GB，
     *  与官方「我的空间」页 136.30 GB / 8.25 TB 完全一致）。 */
    private fun fmtSize(mb: Long): String {
        val gb = mb / 1024.0
        return if (gb >= 1024) "%.2fTB".format(gb / 1024.0)
        else if (gb >= 1) "%.2fGB".format(gb)
        else "%.0fMB".format(mb.toDouble())
    }


    fun receiveClouds(jwt: String, acc: Account? = null): Triple<Int, String, Int> {
        return try {
            // 页面全套 cookie（jwtViaBrowser 登录时服务端种下的 jwtToken/ud_id/userDomainId 等）——
            // 浏览器 fetch 天然带全 cookie，t0 活动豆风控校验全套；jwtToken 单 cookie 只够 t3
            val pageCk = try { android.webkit.CookieManager.getInstance().getCookie("https://m.mcloud.139.com/") } catch (_: Exception) { "" }
            val ck = if (!pageCk.isNullOrEmpty() && pageCk.contains("jwtToken")) pageCk else "jwtToken=$jwt"
            // 2026-11-02 真机抓包对齐：activityid/isdeviceid/showloading/appversion/x-requested-with(包名)/UA13/sourceid=1002
            val ua13 = "Mozilla/5.0 (Linux; Android 14; Pixel 7 Build/UQ1A.240205.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.192 Mobile Safari/537.36 MCloudApp/13.2.4.0"
            val ref13 = "https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin&sourceid=1002&enableShare=1"
            val h = mapOf("Host" to "m.mcloud.139.com", "jwtToken" to jwt, "Origin" to "https://m.mcloud.139.com",
                "Referer" to ref13, "Accept" to "*/*",
                "X-Requested-With" to "com.chinamobile.mcloud", "User-Agent" to ua13, "Cookie" to ck,
                "activityid" to "sign_in_3", "isdeviceid" to "true", "showloading" to "true", "appversion" to "13.2.4.0")
            val b0 = cloudNum(jwt, h).let { if (it >= 0) it else 0 }
            fun pull(): JSONObject? = try {
                val (_, t) = http("https://m.mcloud.139.com/ycloud/signin/page/infoV3?client=app", "GET", null, h)
                JSONObject(t).optJSONObject("result")
            } catch (_: Exception) { null }
            val r0 = pull() ?: return Triple(0, "（待领清单查询失败）", b0)
            if (acc != null) { val sc = r0.optInt("signCount", -1); if (sc > 0) acc.accumulate = sc }
            val arr = r0.optJSONArray("receiveList") ?: r0.optJSONArray("taskList") ?: r0.optJSONArray("list")
            if (arr == null || arr.length() == 0) return Triple(0, "（无待领豆）", b0)
            // ① 一键领取（cloudType=4 = 页面「一键领取」按钮原参，实测能一次清空所有类型气泡）
            //   ★ deviceId 校验失败（614/615）就换池里下一个重试，最多试完整个池。
            //     分享给别人的手机时，内置值大概率直接可用；万一失效也能自愈，不需要对方抓包。
            var c1 = "?"
            for (attempt in 0 until DEV_ID_POOL.size) {
                val (_, t1) = http("https://m.mcloud.139.com/ycloud/signin/page/receiveV3", "POST",
                    "{\"client\":\"app\",\"cloudId\":\"\",\"cloudType\":4,\"deviceId\":\"$DEV_ID\"}".toByteArray(), h + ("Content-Type" to "application/json;charset=UTF-8"))
                c1 = try { JSONObject(t1).optString("code") } catch (_: Exception) { "?" }
                if (c1 != "615" && c1 != "614") break
                if (attempt < DEV_ID_POOL.size - 1) rotateDeviceId()
            }
            try { Thread.sleep(600) } catch (_: InterruptedException) { }
            if (c1 == "615" || c1 == "614") RunLog.add("⚠ 领豆: deviceId 池内全部失效(code=$c1)，请在设置页粘贴自己抓的 deviceId")
            // ② 逐个领：id=recordId 优先，失败换 cloudId 再试一次（探测逻辑.md 实锤：cloudId 必须数字、cloudType 用原值）
            val det = mutableListOf<String>()
            fun post(id: Long, ct: Int, cli: String = "app"): Pair<String, Int> {
                val (_, t) = http("https://m.mcloud.139.com/ycloud/signin/page/receiveV3", "POST",
                    "{\"client\":\"$cli\",\"cloudId\":$id,\"cloudType\":$ct,\"deviceId\":\"$DEV_ID\"}".toByteArray(),
                    h + ("Content-Type" to "application/json;charset=UTF-8"))
                val j = try { JSONObject(t) } catch (_: Exception) { JSONObject() }
                val recv = j.optJSONObject("result")?.optInt("receive", 0) ?: 0
                return Pair(j.optString("code", "?"), recv)
            }
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                val ct = x.optInt("cloudType", -1)
                if (ct == 2) continue
                val rid = if (x.has("recordId") && !x.isNull("recordId")) x.optLong("recordId", 0L) else 0L
                val cid = if (x.has("cloudId") && !x.isNull("cloudId")) x.optLong("cloudId", 0L) else 0L
                val num = x.optInt("cloudNum", x.optInt("num", 0))
                if (rid <= 0 && cid <= 0) { det.add("t$ct:无id✗"); continue }
                var (code, recv) = post(if (rid > 0) rid else cid, ct, "app")
                if (!(code == "0" && recv > 0)) {
                    val r2 = post(if (rid > 0) rid else cid, ct, "out")
                    if (r2.first == "0" && r2.second > 0) { code = r2.first; recv = r2.second }
                }
                if (!(code == "0" && recv > 0) && rid > 0 && cid > 0 && rid != cid) {
                    val r2 = post(cid, ct, "app")
                    if (r2.first == "0" && r2.second > 0) { code = r2.first; recv = r2.second }
                }
                if (code == "0" && recv > 0) det.add("t$ct:+$recv✅") else det.add("t$ct:$num✗$code")
                try { Thread.sleep(600) } catch (_: InterruptedException) { }
            }
            // ③ 对账：API 零进账才点气泡（1 轮省时——点击对 type3 无效已实锤）
            // ③ 收尾：气泡可能晚到。实测同一批任务里，604/620 的奖励 1 秒内就到，
            //    319 这类要等服务端异步入账，扫一次大概率扫空 —— 所以这里轮询最多 3 轮、
            //    每轮之间等 4 秒，直到「没有待领」或「连续两轮没变化」为止。
            var total = cloudNum(jwt, h).let { if (it >= 0) it else b0 }
            var prevLeft = -1
            var prevTotal = total
            for (round in 0 until 3) {
                val rNow = pull()
                val left = rNow?.optInt("toReceive", 0) ?: 0
                if (left > 0) {
                    // a) 先试接口逐条领（带 deviceId，最稳）
                    val list = rNow?.optJSONArray("receiveList")
                    if (list != null) {
                        for (i in 0 until list.length()) {
                            val x = list.optJSONObject(i) ?: continue
                            val ct = x.optInt("cloudType", -1)
                            if (ct == 2) continue
                            val rid = if (x.has("recordId") && !x.isNull("recordId")) x.optLong("recordId", 0L) else 0L
                            val cid = if (x.has("cloudId") && !x.isNull("cloudId")) x.optLong("cloudId", 0L) else 0L
                            if (rid <= 0 && cid <= 0) continue
                            post(if (rid > 0) rid else cid, ct, "app")
                            try { Thread.sleep(400) } catch (_: InterruptedException) { }
                        }
                    }
                    // b) 接口没清干净再走页面点气泡兜底
                    val stillLeft = pull()?.optInt("toReceive", 0) ?: 0
                    if (stillLeft > 0) {
                        try { WebRunner.clickBubbles(jwt) } catch (_: Exception) { }
                    }
                    try { Thread.sleep(800) } catch (_: InterruptedException) { }
                    total = cloudNum(jwt, h).let { if (it >= 0) it else total }
                }
                if (left <= 0) break
                if (left == prevLeft && total == prevTotal) break   // 两轮无变化 → 服务端还没入账，放弃
                prevLeft = left
                prevTotal = total
                try { Thread.sleep(4000) } catch (_: InterruptedException) { }
            }
            val got = (total - b0).coerceAtLeast(0)
            Triple(got, if (got > 0) " · 领豆+${got}" else "", total)
        } catch (e: Exception) { Triple(0, "（领取异常:${e.message?.take(40)}）", 0) }
    }

    fun signRun(acc: Account): List<String> {
        val today = bjd("yyyy-MM-dd").format(Date())
        if (acc.signedToday(today) && acc.awardDay == today) {
            if (acc.accumulate < 1) acc.accumulate = 1
            acc.lastError = ""
            // 已签≠领完：签到零请求，但气泡/任务豆独立于签到——补领一轮
            return try {
                val jwt = getJwt(acc.bodyB64, acc.phone).also { acc.jwt = it }
                // ★ 顺序必须是「先做任务 → 再领豆」：做完任务才会产生新的待领气泡，
                //   反过来先领只能领到上一轮残留的，当天新做的任务豆要等下次运行。
                val tasks = doEasyTasks(jwt, acc)
                val (got, tip, total) = receiveClouds(jwt, acc)
                val taskNote = if (tasks.isEmpty()) "" else " · 任务${tasks.size}个"
                val totalNote = if (total > 0) " · 共${total}豆" else ""
                mutableListOf("今日已签${tip}${taskNote}${totalNote}")
            } catch (e: Exception) {
                mutableListOf("本地记录今日已签，补领异常:${e.message?.take(30)}")
            }
        }
        val lines = mutableListOf<String>()
        val (prefix, phone, token) = parseAuth(acc.bodyB64)
        if (acc.phone.isBlank()) acc.phone = phone
        val exp = tokenExpiry(token)
        if (exp != null) {
            val remain = (exp - System.currentTimeMillis()) / 86400000.0
            if (remain <= REFRESH_DAYS) {
                try {
                    val newTok = refresh(phone, token)
                    acc.bodyB64 = "Basic " + Base64.getEncoder().encodeToString("$prefix:$phone:$newTok".toByteArray())
                    val ne = tokenExpiry(newTok)
                    lines.add("✅ 自动续期成功" + (ne?.let { "，新有效期至 " + SimpleDateFormat("MM-dd HH:mm").format(Date(it)) } ?: ""))
                } catch (e: TokenDead) {
                    if (remain <= 0) throw e
                    lines.add("⚠ 续期失败(${e.message})，降级用现有令牌签到")
                } catch (e: Exception) {
                    if (remain <= 0) throw TokenDead("令牌已过期且续期异常(${e.message})，需重新抓取")
                    lines.add("⚠ 续期失败(${e.message})，降级用现有令牌签到")
                }
            }
        }
        // getJwt(querySpecToken) 报 1010010015 半死态时自救：caiyun 续期接口独立于 orches 侧，
        // 可能仍认这个令牌——一换一换新再试一次；refresh 也死(4006)才放弃原错误
        val jwt = try {
            getJwt(acc.bodyB64, phone).also { acc.jwt = it }   // 缓存：点卡片直连不再走慢链路
        } catch (td: TokenDead) {
            try {
                val newTok = refresh(phone, token)
                acc.bodyB64 = "Basic " + Base64.getEncoder().encodeToString("$prefix:$phone:$newTok".toByteArray())
                val nj = getJwt(acc.bodyB64, phone).also { acc.jwt = it }
                lines.add("✅ 令牌自救：续期换新成功")
                nj
            } catch (e: Exception) { throw td }
        }
        val h = mapOf("Host" to "m.mcloud.139.com", "jwtToken" to jwt, "Origin" to "https://m.mcloud.139.com",
            "Referer" to "https://m.mcloud.139.com/", "Accept" to "application/json, text/plain, */*", "User-Agent" to UA)
        val day = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).get(Calendar.DAY_OF_MONTH)
        if (signState(jwt, day)) {
            acc.day = today; acc.signed = "1"
            if (acc.accumulate < 1) acc.accumulate = 1
            acc.lastError = ""
            val tasks = doEasyTasks(jwt, acc)
            val (got, tip, total) = receiveClouds(jwt, acc)
            val taskNote = if (tasks.isEmpty()) "" else " · 任务${tasks.size}个"
            val totalNote = if (total > 0) " · 共${total}豆" else ""
            val base = "今日已签${tip}${taskNote}${totalNote}"
            return mutableListOf(if (lines.isEmpty()) base else base + " · " + lines.joinToString("；"))
        }
        val dev = URLEncoder.encode(acc.xqen.ifBlank { "" }, "UTF-8")
        // 2026-09-20 起该接口对裸 POST 返回 405（生产 run.js:946 注释实锤）——生产同款四连试，命中即停
        val uFull = "https://m.mcloud.139.com/ycloud/signin/page/startSignIn?client=app&deviceId=$dev"
        val uNoClient = "https://m.mcloud.139.com/ycloud/signin/page/startSignIn?deviceId=$dev"
        var j: JSONObject? = null; var lastTag = ""; var lastErr = ""
        for ((tag, u) in listOf("GET" to uFull, "POST-FORM" to uFull, "POST-JSON" to uFull, "GET-NOCLIENT" to uNoClient)) {
            lastTag = tag
            val (m2, body, ct) = when (tag) {
                "POST-FORM" -> Triple("POST", "".toByteArray(), "application/x-www-form-urlencoded")
                "POST-JSON" -> Triple("POST", "{}".toByteArray(), "application/json")
                else -> Triple("GET", null, null)
            }
            val hh = if (ct != null) h + ("Content-Type" to ct) else h
            val (c2, t2) = http(u, m2, body, hh)
            j = try { JSONObject(t2) } catch (_: Exception) { lastErr = "$tag 非JSON(HTTP$c2): ${t2.take(60)}"; null }
            if (j != null) break
        }
        val j2 = j ?: throw RuntimeException("startSignIn 四形态全非JSON[末=$lastTag] $lastErr")
        val c = j2.optString("code"); val m = j2.optString("msg")
        if (c == "0" || m.contains("已签")) {
            acc.day = today; acc.signed = "1"
            if (acc.awardDay != today) { acc.accumulate += 1; acc.awardDay = today }
            acc.lastError = ""
            val tasks = doEasyTasks(jwt, acc)
            val (got, tip, total) = receiveClouds(jwt, acc)
            val taskNote = if (tasks.isEmpty()) "" else " · 任务${tasks.size}个"
            val totalNote = if (total > 0) " · 共${total}豆" else ""
            val base = "签到成功${tip}${taskNote}${totalNote}"
            return mutableListOf(if (lines.isEmpty()) base else base + " · " + lines.joinToString("；"))
        } else throw RuntimeException("签到失败 code=$c msg=$m ${j2.toString().take(200)}")
    }
}
