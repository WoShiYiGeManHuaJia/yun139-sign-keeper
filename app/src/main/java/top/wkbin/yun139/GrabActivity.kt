package top.wkbin.yun139

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 抓令牌工具页（assets/grab.html，用户提供原样内置）。
 *
 * 页面自带三个能力：
 * 1. 「复制抓令牌书签」——生成 javascript: 书签，在系统浏览器登录云盘后点书签抓令牌；
 * 2. 「打开云盘」——http(s) 外链一律交给系统浏览器（书签只有在真浏览器里才有书签栏可用）；
 * 3. 「解析并复制」——粘贴 yun.139.com 的 Cookie 文本，解析出令牌并复制，随后回 App 令牌页导入。
 *
 * 本 Activity 只做容器：file:// 资产页内部消化，其余 URL 全部外抛系统浏览器。
 */
class GrabActivity : Activity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(TextView(this).apply {
            textSize = 12f; setTextColor(Color.parseColor("#1B2A41"))
            setPadding(24, 20, 24, 20)
            text = "抓令牌工具页：①「复制抓令牌书签」→ 在系统浏览器打开云盘登录后点书签；②「打开云盘」自动跳系统浏览器；③或直接粘贴 Cookie 解析令牌，复制后回「令牌导入」页粘贴导入。"
        })
        val wv = WebView(this)
        root.addView(wv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, url: String): Boolean {
                // 工具页自身（file://android_asset）内部消化；http(s)（"打开云盘"）等外链交给系统浏览器
                if (url.startsWith("file://")) return false
                openInBrowser(url)
                return true
            }
        }
        wv.loadUrl("file:///android_asset/grab.html")
    }

    /** 打开 http(s) 外链：必须显式挑一个真浏览器——yun.139.com 被云盘 APP 用 App Links 注册，
     *  裸 ACTION_VIEW 会被它抢走；Android 11+ 查询浏览器依赖 Manifest <queries> 的 https VIEW 声明 */
    private fun openInBrowser(url: String) {
        val pm = packageManager
        val handlers = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://yun.139.com/")), 0)
        }.getOrNull().orEmpty().map { it.activityInfo.packageName }.filter { it != packageName }
        val browserLike = listOf("browser", "chrome", "firefox", "edge", "quark", "via", "ucmobile", "opera", "brave", "explorer", "internet")
        val isCloudApp = { p: String -> p.contains("mcloud", true) || p.contains("cmcc", true) || p.contains("chinamobile", true) }
        val pick = handlers.sortedByDescending { p -> if (browserLike.any { p.contains(it, true) }) 1 else 0 }
            .firstOrNull { !isCloudApp(it) } ?: handlers.firstOrNull()
        runCatching {
            if (pick != null) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pick).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
