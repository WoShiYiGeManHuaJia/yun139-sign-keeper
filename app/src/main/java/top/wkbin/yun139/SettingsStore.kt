package top.wkbin.yun139

import android.content.Context
import org.json.JSONObject

/** 全局设置：定时签到时间 + 第三方推送配置（钉钉/企业微信/邮箱） */
object SettingsStore {
    data class Cfg(
        var signHour: Int = 9,
        var signMinute: Int = 0,
        var signTimes: MutableList<String> = mutableListOf("09:00", "21:00"),  // 每日签到时间点（HH:mm），最少 2 个
        var pushChannel: String = "",          // "" | ding | wecom | mail
        var dingUrl: String = "",
        var dingSecret: String = "",
        var feishuUrl: String = "",
        var feishuSecret: String = "",
        var wecomUrl: String = "",
        var mailHost: String = "",
        var mailPort: String = "465",
        var mailUser: String = "",
        var mailPass: String = "",
        var mailTo: String = ""
    )

    private fun file(ctx: Context) = java.io.File(ctx.filesDir, "settings.json")

    @Synchronized
    fun load(ctx: Context): Cfg {
        val c = Cfg()
        return try {
            val f = file(ctx)
            if (!f.exists()) return c
            val j = JSONObject(f.readText())
            c.signHour = j.optInt("signHour", 9)
            c.signMinute = j.optInt("signMinute", 0)
            // 兼容旧配置：无 signTimes 时从 signHour/signMinute 迁移 + 补默认第二个时间点
            val times = mutableListOf<String>()
            val arr = j.optJSONArray("signTimes")
            if (arr != null) for (i in 0 until arr.length()) times.add(arr.optString(i))
            if (times.isEmpty()) {
                times.add("%02d:%02d".format(c.signHour, c.signMinute))
                if (times[0] != "21:00") times.add("21:00")
            }
            if (times.size < 2) times.add("21:00")   // 保底最少两次
            c.signTimes = times
            c.pushChannel = j.optString("pushChannel", "")
            c.dingUrl = j.optString("dingUrl", "")
            c.dingSecret = j.optString("dingSecret", "")
            c.feishuUrl = j.optString("feishuUrl", "")
            c.feishuSecret = j.optString("feishuSecret", "")
            c.wecomUrl = j.optString("wecomUrl", "")
            c.mailHost = j.optString("mailHost", "")
            c.mailPort = j.optString("mailPort", "465")
            c.mailUser = j.optString("mailUser", "")
            c.mailPass = j.optString("mailPass", "")
            c.mailTo = j.optString("mailTo", "")
            c
        } catch (_: Exception) { c }
    }

    @Synchronized
    fun save(ctx: Context, c: Cfg) {
        val j = JSONObject()
            .put("signHour", c.signHour).put("signMinute", c.signMinute)
            .put("signTimes", org.json.JSONArray(c.signTimes))
            .put("pushChannel", c.pushChannel)
            .put("dingUrl", c.dingUrl).put("dingSecret", c.dingSecret)
            .put("feishuUrl", c.feishuUrl).put("feishuSecret", c.feishuSecret).put("wecomUrl", c.wecomUrl)
            .put("mailHost", c.mailHost).put("mailPort", c.mailPort)
            .put("mailUser", c.mailUser).put("mailPass", c.mailPass)
            .put("mailTo", c.mailTo)
        file(ctx).writeText(j.toString())
    }
}
