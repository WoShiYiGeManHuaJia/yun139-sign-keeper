package top.wkbin.yun139

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 公告：远程优先（yun139-announce 仓库，独立于签到文件——删签到仓库不影响）+ assets 内置兜底。
 * 远程拉不到（无网/仓库删除/未建）时自动回退内置公告，永不断档。
 */
object Announce {

    // 按国内可达性排序：fastly.jsdelivr > cdn.jsdelivr > raw.githubusercontent
    private val URLS = arrayOf(
        "https://fastly.jsdelivr.net/gh/WoShiYiGeManHuaJia/yun139-announce@main/announcement.json",
        "https://cdn.jsdelivr.net/gh/WoShiYiGeManHuaJia/yun139-announce@main/announcement.json",
        "https://raw.githubusercontent.com/WoShiYiGeManHuaJia/yun139-announce/main/announcement.json"
    )

    fun cached(ctx: Context): String =
        ctx.getSharedPreferences("announce", Context.MODE_PRIVATE).getString("last", "") ?: ""

    fun shouldShow(ctx: Context): Boolean {
        val sp = ctx.getSharedPreferences("announce", Context.MODE_PRIVATE)
        return (sp.getString("last", "") ?: "").isNotBlank() &&
            sp.getString("dismissed", "") != sp.getString("ver", "")
    }

    fun dismiss(ctx: Context) {
        val sp = ctx.getSharedPreferences("announce", Context.MODE_PRIVATE)
        sp.edit().putString("dismissed", sp.getString("ver", "")).apply()
    }

    private fun httpGet(u: String): String = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "yun139-app")
        c.setRequestProperty("Cache-Control", "no-cache")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else ""
    } catch (_: Exception) { "" }

    private fun assetsFallback(ctx: Context): String = try {
        ctx.assets.open("announcement.json").bufferedReader().use { it.readText() }
    } catch (_: Exception) { "" }

    /** 全源拉取，选版本号最高的——CDN 节点缓存不同步时以最新为准 */
    private fun fetchBest(ctx: Context): String {
        var best = ""
        var bestVer = -1
        for (u in URLS) {
            val t = httpGet(u).trim()
            if (t.isBlank()) continue
            try {
                val v = JSONObject(t).optString("version", "0").toIntOrNull() ?: 0
                if (v > bestVer) { bestVer = v; best = t }
            } catch (_: Exception) { }
        }
        return best
    }

    /** 远程选最高版本 → 失败回退 assets 内置 → 统一解析写缓存 */
    fun fetch(ctx: Context, onResult: () -> Unit) {
        Thread {
            var text = fetchBest(ctx)
            if (text.isBlank()) text = assetsFallback(ctx)
            if (text.isNotBlank()) runCatching {
                val j = JSONObject(text)
                val ver = j.optString("version", "0")
                val title = j.optString("title", "公告")
                val body = j.optString("body", "")
                val upd = j.optString("updated", "")
                if (body.isNotBlank()) {
                    val content = "📢 $title\n$body" + (if (upd.isNotBlank()) "\n—— $upd" else "")
                    val oldVer = ctx.getSharedPreferences("announce", Context.MODE_PRIVATE).getString("ver", "0") ?: "0"
                    val isNewer = try { ver.toInt() > oldVer.toInt() } catch (_: Exception) { true }
                    if (isNewer || oldVer == "0") {   // 版本号升级才覆盖缓存+重置已读态
                        ctx.getSharedPreferences("announce", Context.MODE_PRIVATE).edit()
                            .putString("last", content).putString("ver", ver)
                            .remove("dismissed").apply()
                    }
                }
            }
            Handler(Looper.getMainLooper()).post { onResult() }
        }.start()
    }
}
