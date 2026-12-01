package top.wkbin.yun139

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 推送渠道中心（17 个渠道，移植自签到管家 v12.8 的 Push.kt）。
 *
 * 每个渠道由 [Spec] 描述：需要哪些字段、怎么填、点「怎么拿」看什么。
 * 配置存在独立 SP `yun139_push` 里，按渠道 id 分块保存，互不覆盖。
 */
object PushChannels {

    enum class Kind { URL, SECRET, TEXT, PASSWORD, CHOICE }

    data class Field(
        val key: String,
        val label: String,
        val hint: String = "",
        val kind: Kind = Kind.TEXT,
        val options: List<String> = emptyList(),
        val required: Boolean = false
    )

    data class Spec(
        val id: String,
        val name: String,
        val emoji: String,
        val fields: List<Field>,
        val tip: String
    )

    val SPECS: List<Spec> = listOf(
        Spec("ding", "钉钉", "🔔", listOf(
            Field("url", "Webhook 地址", "https://oapi.dingtalk.com/robot/send?access_token=…", Kind.URL, required = true),
            Field("secret", "加签密钥（可选）", "SEC… 钉钉安全设置选「加签」才填，选关键词则空", Kind.PASSWORD)
        ), "群设置 → 智能群助手 → 添加机器人 → 自定义 → 复制 Webhook"),
        Spec("wecom", "企业微信", "💼", listOf(
            Field("url", "Webhook 地址", "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=…", Kind.URL, required = true)
        ), "群设置 → 群机器人 → 添加 → 复制 Webhook"),
        Spec("feishu", "飞书", "🕊", listOf(
            Field("url", "Webhook 地址", "https://open.feishu.cn/open-apis/bot/v2/hook/…", Kind.URL, required = true),
            Field("secret", "签名校验密钥（可选）", "机器人开启「签名校验」才填", Kind.PASSWORD)
        ), "群设置 → 群机器人 → 添加 → 自定义机器人"),
        Spec("mail", "邮箱", "📧", listOf(
            Field("mailHost", "SMTP 服务器", "smtp.qq.com", Kind.TEXT, required = true),
            Field("mailPort", "端口", "465", Kind.TEXT),
            Field("mailUser", "发件邮箱", "you@qq.com", Kind.TEXT, required = true),
            Field("mailPass", "授权码", "不是登录密码，在邮箱设置里生成", Kind.PASSWORD, required = true),
            Field("mailTo", "收件人", "target@qq.com", Kind.TEXT, required = true)
        ), "QQ/163 邮箱需在设置里开启 SMTP 并生成「授权码」当密码；465=SSL，587=STARTTLS"),
        Spec("qmsg", "Qmsg酱", "🐧", listOf(
            Field("url", "推送 Key", "在 qmsg.zendee.cn 拿到的 key", Kind.TEXT, required = true),
            Field("qq", "接收 QQ（可选）", "留空发到默认 QQ", Kind.TEXT)
        ), "qmsg.zendee.cn 登录 QQ 后复制 key"),
        Spec("onebot", "OneBot", "🤖", listOf(
            Field("url", "接口地址", "http://127.0.0.1:3000", Kind.URL, required = true),
            Field("secret", "Access Token（可选）", "", Kind.PASSWORD),
            Field("target_type", "发送类型", "", Kind.CHOICE, listOf("private", "group")),
            Field("target_id", "QQ 号 / 群号", "", Kind.TEXT, required = true)
        ), "需要自己有 OneBot 实现（如 go-cqhttp）并开 HTTP 上报"),
        Spec("discord", "Discord", "🎮", listOf(
            Field("url", "Webhook 地址", "https://discord.com/api/webhooks/…", Kind.URL, required = true)
        ), "频道设置 → 整合 → Webhook → 新建 → 复制 URL"),
        Spec("pushplus", "PushPlus", "➕", listOf(
            Field("secret", "Token", "pushplus.plus 首页的一对一推送 token", Kind.PASSWORD, required = true)
        ), "pushplus.plus 微信扫码登录 → 发送消息 → 复制 token"),
        Spec("bark", "Bark", "🍎", listOf(
            Field("url", "服务器地址", "https://api.day.app", Kind.URL, required = true),
            Field("secret", "Device Key", "App 首页那串 key", Kind.PASSWORD, required = true)
        ), "iPhone 装 Bark App，首页复制服务器地址和 key"),
        Spec("gotify", "Gotify", "📨", listOf(
            Field("url", "服务器地址", "https://gotify.example.com", Kind.URL, required = true),
            Field("secret", "App Token", "Gotify 里建 app 后得到的 token", Kind.PASSWORD, required = true),
            Field("priority", "优先级", "5", Kind.TEXT)
        ), "自建 Gotify 服务，Apps → 新建 application"),
        Spec("ntfy", "ntfy", "📡", listOf(
            Field("url", "服务器（可选）", "留空用 https://ntfy.sh", Kind.URL),
            Field("topic", "Topic", "自己起一个不容易猜的名字", Kind.TEXT, required = true),
            Field("token", "Access Token（可选）", "", Kind.PASSWORD)
        ), "手机装 ntfy App 订阅同一个 topic 即可收到"),
        Spec("intfy", "Intfy", "🔗", listOf(
            Field("url", "Webhook 地址", "", Kind.URL, required = true)
        ), "Intfy 后台创建的推送 URL"),
        Spec("serverchan", "Server酱", "📮", listOf(
            Field("secret", "SendKey", "SCT… 或 sctp… 开头", Kind.PASSWORD, required = true)
        ), "sct.ftqq.com 微信扫码登录 → SendKey"),
        Spec("pushdeer", "PushDeer", "🦌", listOf(
            Field("url", "服务器（可选）", "留空用 https://api2.pushdeer.com", Kind.URL),
            Field("secret", "PushKey", "", Kind.PASSWORD, required = true)
        ), "PushDeer App 里复制 PushKey"),
        Spec("telegram", "Telegram", "✈️", listOf(
            Field("secret", "Bot Token", "123456:ABC…", Kind.PASSWORD, required = true),
            Field("chat_id", "Chat ID", "自己的 ID 或群 ID（-100…）", Kind.TEXT, required = true)
        ), "找 @BotFather 建 bot 拿 Token；chat_id 可问 @userinfobot"),
        Spec("websocket", "WebSocket", "🔌", listOf(
            Field("url", "ws:// 或 wss:// 地址", "ws://example.com/path", Kind.URL, required = true),
            Field("secret", "鉴权 Token（可选）", "", Kind.PASSWORD)
        ), "直接往你的 WebSocket 服务推一帧文本"),
        Spec("webhook", "自定义 Webhook", "🧩", listOf(
            Field("url", "接口地址", "https://example.com/hook", Kind.URL, required = true),
            Field("tpl", "请求体模板（可选）", "留空发 {\"title\":…,\"content\":…}", Kind.TEXT)
        ), "模板里可用 {text} 占位；留空按通用 JSON 发")
    )

    fun specOf(id: String): Spec? = SPECS.firstOrNull { it.id == id }

    // ───────── 配置读写 ─────────
    private const val SP = "yun139_push"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun channel(ctx: Context): String = sp(ctx).getString("channel", "ding") ?: "ding"

    fun setChannel(ctx: Context, id: String) {
        sp(ctx).edit().putString("channel", id).apply()
    }

    fun field(ctx: Context, id: String, key: String): String =
        sp(ctx).getString("$id.$key", "") ?: ""

    fun saveField(ctx: Context, id: String, key: String, value: String) {
        sp(ctx).edit().putString("$id.$key", value.trim()).apply()
    }

    /** 该渠道是否已配置齐全（必填项非空） */
    fun configured(ctx: Context, id: String): Boolean {
        val s = specOf(id) ?: return false
        return s.fields.filter { it.required }.all { field(ctx, id, it.key).isNotBlank() }
    }

    /** 已配置的渠道名列表（用于状态展示） */
    fun configuredNames(ctx: Context): List<String> =
        SPECS.filter { configured(ctx, it.id) }.map { it.name }

    // ───────── 发送 ─────────
    fun send(ctx: Context, text: String): String {
        val id = channel(ctx)
        if (id.isBlank()) throw Exception("未选择推送渠道")
        val s = specOf(id) ?: throw Exception("未知渠道")
        if (!configured(ctx, id)) throw Exception("${s.name} 配置不完整")
        fun f(k: String) = field(ctx, id, k)

        return when (id) {
            "ding" -> sendDing(f("url"), f("secret"), text)
            "wecom" -> sendWecom(f("url"), text)
            "feishu" -> sendFeishu(f("url"), f("secret"), text)
            "mail" -> Push.Smtp.send(
                f("mailHost").trim(),
                f("mailPort").trim().toIntOrNull() ?: 465,
                f("mailUser").trim(), f("mailPass").trim(), f("mailTo").trim(),
                "移动云盘签到管家战报", text
            )
            "qmsg" -> {
                val qq = f("qq")
                val url = "https://qmsg.zendee.cn/send/${f("url")}" + if (qq.isNotBlank()) "?qq=$qq" else ""
                raw(url, "{\"msg\":${quote(text)}}", null)
            }
            "onebot" -> {
                val base = f("url").trimEnd('/')
                val type = f("target_type").ifBlank { "private" }
                val path = if (type == "group") "/send_group_msg" else "/send_private_msg"
                val idKey = if (type == "group") "group_id" else "user_id"
                val body = "{\"$idKey\":${f("target_id")},\"message\":${quote(text)}}"
                raw(base + path, body, f("secret").ifBlank { null }?.let { "Bearer $it" })
            }
            "discord" -> raw(f("url"), "{\"content\":${quote(text)}}", null)
            "pushplus" -> raw("https://www.pushplus.plus/send",
                "{\"token\":${quote(f("secret"))},\"title\":\"云盘签到管家\",\"content\":${quote(text)},\"template\":\"txt\"}", null)
            "bark" -> raw(f("url").trimEnd('/') + "/" + f("secret"),
                "{\"title\":\"云盘签到管家\",\"body\":${quote(text)},\"group\":\"云盘签到\"}", null)
            "gotify" -> raw(f("url").trimEnd('/') + "/message?token=" + f("secret"),
                "{\"title\":\"云盘签到管家\",\"message\":${quote(text)},\"priority\":${f("priority").ifBlank { "5" }}}", null)
            "ntfy" -> {
                val base = f("url").ifBlank { "https://ntfy.sh" }.trimEnd('/')
                val conn = URL("$base/${f("topic")}").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000; conn.readTimeout = 15000
                conn.setRequestProperty("Title", "云盘签到管家")
                if (f("token").isNotBlank()) conn.setRequestProperty("Authorization", "Bearer " + f("token"))
                conn.doOutput = true
                conn.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                conn.disconnect()
                if (code in 200..299) "ntfy 已送达（HTTP $code）" else throw Exception("ntfy HTTP $code")
            }
            "intfy" -> raw(f("url"), "{\"title\":\"云盘签到管家\",\"content\":${quote(text)}}", null)
            "serverchan" -> {
                val k = f("secret")
                val url = if (k.startsWith("sctp")) "https://$k.push.ft07.com/send" else "https://sctapi.ftqq.com/$k.send"
                raw(url, "title=${enc("云盘签到管家")}&desp=${enc(text)}", null, form = true)
            }
            "pushdeer" -> raw(f("url").ifBlank { "https://api2.pushdeer.com" }.trimEnd('/') + "/message/push",
                "{\"pushkey\":${quote(f("secret"))},\"text\":${quote("云盘签到管家")},\"desp\":${quote(text)},\"type\":\"text\"}", null)
            "telegram" -> raw("https://api.telegram.org/bot${f("secret")}/sendMessage",
                "{\"chat_id\":${quote(f("chat_id"))},\"text\":${quote(text)},\"disable_web_page_preview\":true}", null)
            "websocket" -> sendWs(f("url"), f("secret"), text)
            "webhook" -> {
                val tpl = f("tpl")
                val body = if (tpl.isBlank()) "{\"title\":\"云盘签到管家\",\"content\":${quote(text)}}"
                           else tpl.replace("{text}", text.replace("\"", "\\\"").replace("\n", "\\n"))
                raw(f("url"), body, null)
            }
            else -> throw Exception("未知渠道")
        }
    }

    // ── 各渠道实现 ──
    private fun sendDing(url: String, secret: String, text: String): String {
        var u = url
        if (secret.isNotBlank()) {
            val ts = System.currentTimeMillis().toString()
            val sign = b64(hmac("$ts\n$secret", secret))
            val sep = if ("?" in u) "&" else "?"
            u += sep + "timestamp=$ts&sign=" + URLEncoder.encode(sign, "UTF-8")
        }
        val r = raw(u, "{\"msgtype\":\"text\",\"text\":{\"content\":${quote(text)}}}", null)
        if (!r.contains("\"errcode\":0")) throw Exception("钉钉被拒: $r")
        return "钉钉已送达"
    }

    private fun sendWecom(url: String, text: String): String {
        val r = raw(url, "{\"msgtype\":\"text\",\"text\":{\"content\":${quote(text)}}}", null)
        if (!r.contains("\"errcode\":0")) throw Exception("企微被拒: $r")
        return "企业微信已送达"
    }

    private fun sendFeishu(url: String, secret: String, text: String): String {
        var body = "{\"msg_type\":\"text\",\"content\":{\"text\":${quote(text)}}}"
        if (secret.isNotBlank()) {
            val ts = (System.currentTimeMillis() / 1000).toString()
            val sign = b64(hmac("$ts\n$secret", secret))
            body = "{\"timestamp\":\"$ts\",\"sign\":\"$sign\",\"msg_type\":\"text\",\"content\":{\"text\":${quote(text)}}}"
        }
        val r = raw(url, body, null)
        if (!r.contains("\"code\":0") && !r.contains("\"StatusCode\":0")) throw Exception("飞书被拒: $r")
        return "飞书已送达"
    }

    /** WebSocket：HTTP Upgrade 手搓一帧文本（客户端帧需掩码） */
    private fun sendWs(url: String, token: String, text: String): String = try {
        val u = URL(url)
        val port = if (u.port > 0) u.port else if (u.protocol == "wss") 443 else 80
        val sock = if (u.protocol == "wss") javax.net.ssl.SSLSocketFactory.getDefault().createSocket(u.host, port)
                   else java.net.Socket(u.host, port)
        sock.soTimeout = 12000
        val key = b64(ByteArray(16) { (Math.random() * 256).toInt().toByte() })
        val path = if (u.path.isNullOrEmpty()) "/" else u.path
        val req = "GET $path HTTP/1.1\r\nHost: ${u.host}:$port\r\nUpgrade: websocket\r\n" +
            "Connection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n" +
            (if (token.isNotBlank()) "Authorization: Bearer $token\r\n" else "") + "\r\n"
        sock.getOutputStream().write(req.toByteArray()); sock.getOutputStream().flush()
        val status = sock.getInputStream().bufferedReader().readLine() ?: ""
        if (!status.contains("101")) { sock.close(); throw Exception("WS 握手失败: $status") }
        val payload = text.toByteArray(Charsets.UTF_8)
        val mask = ByteArray(4) { (Math.random() * 256).toInt().toByte() }
        val out = java.io.ByteArrayOutputStream()
        out.write(0x81)
        if (payload.size < 126) out.write(0x80 or payload.size)
        else if (payload.size < 65536) { out.write(0x80 or 126); out.write(payload.size shr 8); out.write(payload.size and 0xFF) }
        else { out.write(0x80 or 127); for (i in 7 downTo 0) out.write(((payload.size.toLong() shr (8 * i)) and 0xFF).toInt()) }
        out.write(mask)
        for (i in payload.indices) out.write((payload[i].toInt() xor mask[i % 4].toInt()) and 0xFF)
        sock.getOutputStream().write(out.toByteArray()); sock.getOutputStream().flush()
        Thread.sleep(200); sock.close()
        "WebSocket 已发送"
    } catch (e: Exception) { throw Exception("WS 失败: ${e.message?.take(50)}") }

    // ── 工具 ──
    private fun quote(s: String) = JSONObject.quote(s)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)

    private fun hmac(data: String, key: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun raw(url: String, body: String, auth: String?, form: Boolean = false): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000; conn.readTimeout = 15000
        conn.setRequestProperty("Content-Type",
            if (form) "application/x-www-form-urlencoded; charset=utf-8" else "application/json; charset=utf-8")
        if (auth != null) conn.setRequestProperty("Authorization", auth)
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val t = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText() ?: ""
        conn.disconnect()
        if (code !in 200..299) throw Exception("HTTP $code：${t.take(100)}")
        return "HTTP $code · ${t.take(100)}"
    }

    /** 测试推送 */
    fun test(ctx: Context): String = send(ctx,
        "移动云盘签到管家 · 测试消息\n\n推送通道连通 ✓\n" +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
                .apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai") }
                .format(java.util.Date()))
}
