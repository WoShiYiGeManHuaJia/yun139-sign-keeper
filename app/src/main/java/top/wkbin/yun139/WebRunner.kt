package top.wkbin.yun139

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 后台 WebView 网络层：用 Chrome TLS 指纹发引擎请求，绕过对 Java 网络栈的 WAF 拦截 */
@SuppressLint("StaticFieldLeak")
object WebRunner {
    private var wv: WebView? = null
    private var appCtx: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private val counter = AtomicInteger(0)
    private val latches = ConcurrentHashMap<String, CountDownLatch>()
    private val results = ConcurrentHashMap<String, String>()
    @Volatile private var currentBase: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    private val ready = CountDownLatch(1)

    fun init(ctx: Context) {
        if (appCtx != null) return
        appCtx = ctx.applicationContext
        handler.post {
            try {
                val w = WebView(appCtx!!)
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                w.webViewClient = WebViewClient()
                w.addJavascriptInterface(Bridge(), "Y139Bridge")
                w.loadDataWithBaseURL("https://yun.139.com/", "<html></html>", "text/html", "utf-8", null)
                wv = w
            } catch (_: Exception) { }
            ready.countDown()
        }
    }

    /** UI 点卡片等非 Service 场景的懒初始化（幂等）：WebRunner 原本只在 SignService 创建，
     *  进程新起时点卡片会导致 jwtViaBrowser 卡 ready.await 20s×3。 */
    fun initIfNeeded() {
        init(appCtx ?: return)
    }

    /** WebView 打开 vip auth 页（sso 票换 mc_* cookie，2026-11-03 HAR 实锤：auth 页 token 参数
     *  → authMc.js selfAuth(ticket=token) → /m4c/login/ssoLogin → 服务端种 mc_at 等 cookie）。
     *  轮询 CookieManager 出现 mc_at 即成功。 */
    fun vipCookieViaBrowser(ssoToken: String) {
        if (!ready.await(20, TimeUnit.SECONDS)) throw RuntimeException("WebRunner 初始化超时")
        val w = wv ?: throw RuntimeException("WebRunner 未初始化")
        val cm = android.webkit.CookieManager.getInstance()
        cm.setAcceptCookie(true)
        try { cm.setCookie("https://vip.yun.139.com", "mc_at=; Path=/; Max-Age=0") } catch (_: Exception) { }
        cm.flush()
        val url = "https://vip.yun.139.com/vip/auth?r=mySpace&sourceid=10011&token=" +
            java.net.URLEncoder.encode(ssoToken, "UTF-8")
        val loaded = CountDownLatch(1)
        handler.post {
            currentBase = ""
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, u: String) { loaded.countDown() }
            }
            try { w.loadUrl(url) } catch (_: Exception) { loaded.countDown() }
        }
        loaded.await(40, TimeUnit.SECONDS)
        for (i in 0 until 30) {
            Thread.sleep(500)
            val ck = try { cm.getCookie("https://vip.yun.139.com") } catch (_: Exception) { "" } ?: ""
            if (ck.contains("mc_at")) return
        }
        throw RuntimeException("auth 页未种 mc_* cookie")
    }

    fun http(url: String, method: String, body: ByteArray?, headers: Map<String, String>): Pair<Int, String> {
        if (!ready.await(20, TimeUnit.SECONDS)) throw RuntimeException("WebRunner 初始化超时")
        val w = wv ?: throw RuntimeException("WebRunner 未初始化")
        val id = "r${counter.incrementAndGet()}"
        val latch = CountDownLatch(1)
        latches[id] = latch
        val hJson = JSONObject(headers.filterKeys { it.lowercase() != "host" }).toString()
        val bodyArg = if (body != null && body.isNotEmpty()) JSONObject.quote(body.toString(Charsets.UTF_8)) else "undefined"
        val js = "(function(){fetch(" + JSONObject.quote(url) + ",{method:'" + method + "',headers:" + hJson +
            ",body:" + bodyArg + "}).then(async r=>{const t=await r.text();try{Y139Bridge.done('" + id + "',r.status,t)}catch(e){}})" +
            ".catch(e=>{try{Y139Bridge.done('" + id + "',0,'FETCH_ERR: '+e.message)}catch(e2){}})})()"
        val origin = Regex("^(https?://[^/]+)").find(url)?.groupValues?.get(1) ?: url
        handler.post {
            try {
                if (currentBase != origin) {
                    currentBase = origin
                    w.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(v: WebView, u: String) {
                            try { w.evaluateJavascript(js, null) } catch (e: Exception) { results["$id.status"] = "0"; results["$id.body"] = "JS_ERR: ${e.message}"; latch.countDown() }
                        }
                    }
                    w.loadDataWithBaseURL(origin + "/", "<html></html>", "text/html", "utf-8", null)
                } else {
                    w.evaluateJavascript(js, null)
                }
            } catch (e: Exception) { results["$id.status"] = "0"; results["$id.body"] = "JS_ERR: ${e.message}"; latch.countDown() }
        }
        latch.await(90, TimeUnit.SECONDS)
        latches.remove(id)
        val st = results.remove("$id.status")?.toIntOrNull() ?: 0
        val bd = results.remove("$id.body") ?: "TIMEOUT"
        return Pair(st, bd)
    }

    /** 生产 run.js 同款方案（2026-10-22 起 tyrzLogin.action 三主机全下线，注释实锤）：
     *  WebView 打开云朵中心 newsignin 页（token=<ssoToken>），页面 JS 自动完成换取并下发 jwtToken cookie，
     *  轮询 CookieManager 读取（生产 Playwright：等 domcontentloaded → 每 2s 查 cookie × 10 次）。
     *  副作用：jwtToken cookie 留在全局 CookieManager，后续对 m.mcloud.139.com 的 fetch 自动携带，双保险。 */
    fun jwtViaBrowser(ssoToken: String): String {
        if (!ready.await(20, TimeUnit.SECONDS)) throw RuntimeException("WebRunner 初始化超时")
        val w = wv ?: throw RuntimeException("WebRunner 未初始化")
        val cm = android.webkit.CookieManager.getInstance()
        cm.setAcceptCookie(true)
        // 先删旧 jwtToken（两个可能的 cookie 域都清），保证轮询到的是本次页面新下发的
        try { cm.setCookie("https://m.mcloud.139.com", "jwtToken=; Path=/; Max-Age=0") } catch (_: Exception) { }
        try { cm.setCookie("https://.139.com", "jwtToken=; Path=/; Max-Age=0") } catch (_: Exception) { }
        cm.flush()
        val url = "https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin&sourceid=1427&enableShare=1&token=" +
            java.net.URLEncoder.encode(ssoToken, "UTF-8") + "#/newsignin?enableShare=1"
        lastSigninUrl = url
        val loaded = CountDownLatch(1)
        handler.post {
            currentBase = "" // 让后续 http() 重新锚定 base
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, u: String) { loaded.countDown() }
            }
            try { w.loadUrl(url) } catch (_: Exception) { loaded.countDown() }
        }
        loaded.await(40, TimeUnit.SECONDS)
        var last = ""
        for (i in 0 until 40) {
            Thread.sleep(500)
            val ck = try { cm.getCookie("https://m.mcloud.139.com") } catch (_: Exception) { "" } ?: ""
            last = ck
            val m = Regex("(?:^|;\\s*)jwtToken=([^;]+)").find(ck)
            val jwt = m?.groupValues?.get(1)?.trim()
            if (!jwt.isNullOrEmpty()) return jwt
        }
        throw RuntimeException("页面未下发 jwtToken cookie(cookie=${last.take(80)})")
    }

    /** 通用 JS 执行：在当前页面上下文 eval(js) 并返回字符串结果（复用 http 的 results/latch 设施） */
    fun evaluate(js: String): String {
        if (!ready.await(20, TimeUnit.SECONDS)) return "WR_ERR: 未初始化"
        val w = wv ?: return "WR_ERR: 未初始化"
        val id = "ev" + counter.incrementAndGet()
        val latch = CountDownLatch(1)
        latches[id] = latch
        val jsWrap = "(function(){try{var r=eval(" + JSONObject.quote(js) + ");Y139Bridge.done('" + id + "',200,(r===undefined||r===null)?'':String(r))}catch(e){try{Y139Bridge.done('" + id + "',0,'JS_ERR: '+e.message)}catch(e2){}}})()"
        handler.post {
            try { w.evaluateJavascript(jsWrap, null) } catch (e: Exception) {
                results["$id.status"] = "0"; results["$id.body"] = "JS_ERR: ${e.message}"; latch.countDown()
            }
        }
        latch.await(40, TimeUnit.SECONDS)
        latches.remove(id)
        val st = results.remove("$id.status")?.toIntOrNull() ?: 0
        val bd = results.remove("$id.body") ?: "TIMEOUT"
        return if (st == 200) bd else "WR_ERR($st): $bd"
    }

    private var lastSigninUrl: String = ""

    /** 气泡点击（生产 receiveBubbles 浏览器段 1:1 复刻）：reload 云朵中心 → 多轮枚举 .AIPoints 逐个
     *  PointerEvent 点击（页面 JS 自带完整上下文发领取请求，纯 API 对 type0 一律 615）。
     *  需在 jwtViaBrowser 之后调用（cookie 与页面 URL 已就绪）。返回摘要。 */
    fun clickBubbles(jwt: String, rounds: Int = 2): String {
        if (!ready.await(20, TimeUnit.SECONDS)) return "WR_ERR: 未初始化"
        val w = wv ?: return "WR_ERR: 未初始化"
        val log = StringBuilder()
        // 凭据注入（探测逻辑.md 坑2：不带凭据进页面→只渲染次月气泡→过滤后为0→假清零）。
        // lastSigninUrl 的 ssoToken 一次性，jwtViaBrowser 已消耗；重进页面必须 CookieManager 注入 jwtToken。
        try {
            val cm = android.webkit.CookieManager.getInstance()
            val dome = "https://m.mcloud.139.com/"
            cm.setCookie(dome, "jwtToken=$jwt; Path=/")
            cm.setCookie(dome, "NATION_CODE=86; Path=/")
            cm.setCookie(dome, "platform=2; Path=/")
            cm.flush()
        } catch (_: Exception) {}
        val loaded = CountDownLatch(1)
        handler.post {
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, u: String) { loaded.countDown() }
            }
            try { w.loadUrl("https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin&sourceid=1427&enableShare=1#/newsignin?enableShare=1") } catch (_: Exception) { loaded.countDown() }
        }
        loaded.await(25, TimeUnit.SECONDS)
        try { Thread.sleep(9000) } catch (_: InterruptedException) {}  // 页面 JS 拉数据+渲染气泡
        val dens = w.resources.displayMetrics.density
        // 枚举目标坐标：①"一键领取"按钮（用户手点实测能领）②逐个 .AIPoints 气泡（下月跳过）；scrollIntoView 后取视口中心
        val enumJs = "(function(){var out=[];var cands=document.querySelectorAll('a,button,div,span');for(var i=0;i<cands.length;i++){var t=(cands[i].innerText||'').replace(/\\s/g,'');if(t==='一键领取'&&cands[i].offsetParent!==null){var r=cands[i].getBoundingClientRect();out.push({x:r.x+r.width/2,y:r.y+r.height/2,k:'key'});break}}var pts=document.querySelectorAll('.AIPoints');for(var i=0;i<pts.length;i++){var p=pts[i];if(/is-next-month/.test(p.className||''))continue;p.scrollIntoView({block:'center'});var rc=p.getBoundingClientRect();out.push({x:rc.x+rc.width/2,y:rc.y+rc.height/2,k:'pt'+i})}return JSON.stringify(out)})()"
        var tapped = 0
        for (round in 0 until rounds) {
            val infoS = evaluate(enumJs)
            var targets = org.json.JSONArray()
            try { targets = org.json.JSONArray(infoS) } catch (_: Exception) {}
            log.append("第").append(round + 1).append("轮 目标").append(targets.length()).append(" ")
            for (i in 0 until targets.length()) {
                val o = targets.optJSONObject(i) ?: continue
                val vx = (o.optDouble("x", 0.0) * dens).toFloat()
                val vy = (o.optDouble("y", 0.0) * dens).toFloat()
                if (vx <= 0f || vy <= 0f) continue
                // 真实触摸注入：MotionEvent down→up（isTrusted=true，等价用户手指；合成 PointerEvent isTrusted=false 页面不认）
                handler.post {
                    val now = android.os.SystemClock.uptimeMillis()
                    val down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, vx, vy, 0)
                    down.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    w.dispatchTouchEvent(down); down.recycle()
                    w.postDelayed({
                        val t2 = android.os.SystemClock.uptimeMillis()
                        val up = android.view.MotionEvent.obtain(now, t2, android.view.MotionEvent.ACTION_UP, vx, vy, 0)
                        up.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        w.dispatchTouchEvent(up); up.recycle()
                    }, 80)
                }
                tapped++
                try { Thread.sleep(1800) } catch (_: InterruptedException) {}  // 等页面响应（弹窗/请求发出）
            }
            try { Thread.sleep(7000) } catch (_: InterruptedException) {}  // 轮末等到账
        }
        log.append("真点").append(tapped)
        return log.toString()
    }

    class Bridge {
        @JavascriptInterface
        fun done(id: String, status: Int, body: String) {
            results["$id.status"] = status.toString()
            results["$id.body"] = body ?: ""
            latches[id]?.countDown()
        }
    }
}
