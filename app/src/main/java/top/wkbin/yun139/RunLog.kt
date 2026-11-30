package top.wkbin.yun139

import android.content.Context
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** 运行日志（APP 内实时可见 + 本地持久化，最近 100 条） */
object RunLog {
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA)
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(s: String) {
        lines.addLast("[${fmt.format(Date())}] $s")
        while (lines.size > 100) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = if (lines.isEmpty()) "（暂无日志，点「立即签到」后这里会实时显示签到情况）" else lines.joinToString("\n")

    @Synchronized
    fun clear() { lines.clear() }

    fun save(ctx: Context) {
        runCatching {
            val arr = JSONArray()
            for (l in lines) arr.put(l)
            java.io.File(ctx.filesDir, "runlog.json").writeText(arr.toString())
        }
    }

    @Synchronized
    fun load(ctx: Context) {
        runCatching {
            val f = java.io.File(ctx.filesDir, "runlog.json")
            if (!f.exists()) return
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) lines.addLast(arr.optString(i))
            while (lines.size > 100) lines.removeFirst()
        }
    }
}
