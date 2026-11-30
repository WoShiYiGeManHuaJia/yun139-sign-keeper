package top.wkbin.yun139

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** 第三方推送：钉钉/企业微信 webhook + 最小 SMTP 邮件客户端（SSL/STARTTLS 免依赖） */
object Push {

    fun jsonEsc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\r", "").replace("\n", "\\n")

    private fun postJson(url: String, json: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.connectTimeout = 10000; conn.readTimeout = 15000
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.doOutput = true
        conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream ?: conn.inputStream)
            .use { readAll(it) }.toString(Charsets.UTF_8)
        if (code !in 200..299) throw Exception("HTTP $code：${body.take(120)}")
        return "HTTP $code · $body".take(160)
    }

    private fun readAll(ins: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
        while (true) { val r = ins.read(buf); if (r < 0) break; out.write(buf, 0, r) }
        return out.toByteArray()
    }

    /** 发送（按配置通道）。返回成功描述或抛异常（消息=失败原因） */
    fun send(cfg: SettingsStore.Cfg, text: String): String = when (cfg.pushChannel) {
        "ding" -> {
            if (cfg.dingUrl.isBlank()) throw Exception("钉钉 webhook 未填写")
            var u = cfg.dingUrl
            if (cfg.dingSecret.isNotBlank()) {
                val tsms = System.currentTimeMillis().toString()
                val mac = javax.crypto.Mac.getInstance("HmacSHA256")
                mac.init(javax.crypto.spec.SecretKeySpec(cfg.dingSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
                val sign = android.util.Base64.encodeToString(
                    mac.doFinal((tsms + "\n" + cfg.dingSecret).toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
                val sep = if ("?" in u) "&" else "?"
                u = u + sep + "timestamp=" + tsms + "&sign=" + java.net.URLEncoder.encode(sign, "UTF-8")
            }
            postJson(u, "{\"msgtype\":\"text\",\"text\":{\"content\":\"" + jsonEsc(text) + "\"}}")
        }
        "feishu" -> {
            if (cfg.feishuUrl.isBlank()) throw Exception("飞书 webhook 未填写")
            var payload = "{\"msg_type\":\"text\",\"content\":{\"text\":\"" + jsonEsc(text) + "\"}}"
            if (cfg.feishuSecret.isNotBlank()) {
                val tsSec = (System.currentTimeMillis() / 1000).toString()
                val mac = javax.crypto.Mac.getInstance("HmacSHA256")
                mac.init(javax.crypto.spec.SecretKeySpec(cfg.feishuSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
                val sign = android.util.Base64.encodeToString(
                    mac.doFinal((tsSec + "\n" + cfg.feishuSecret).toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
                payload = "{\"timestamp\":\"$tsSec\",\"sign\":\"$sign\",\"msg_type\":\"text\",\"content\":{\"text\":\"" + jsonEsc(text) + "\"}}"
            }
            postJson(cfg.feishuUrl, payload)
        }
        "wecom" -> {
            if (cfg.wecomUrl.isBlank()) throw Exception("企业微信 webhook 未填写")
            postJson(cfg.wecomUrl, "{\"msgtype\":\"text\",\"text\":{\"content\":\"" + jsonEsc(text) + "\"}}")
        }
        "mail" -> {
            if (cfg.mailHost.isBlank() || cfg.mailUser.isBlank() || cfg.mailPass.isBlank() || cfg.mailTo.isBlank())
                throw Exception("邮箱配置不完整（服务器/账号/授权码/收件人）")
            Smtp.send(cfg.mailHost.trim(), cfg.mailPort.trim().toIntOrNull() ?: 465,
                cfg.mailUser.trim(), cfg.mailPass.trim(), cfg.mailTo.trim(),
                "移动签到管家战报", text)
        }
        else -> throw Exception("未选择推送通道")
    }

    fun test(cfg: SettingsStore.Cfg): String = send(cfg,
        "移动签到管家 · 测试消息\n\n推送通道连通 ✓\n" +
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
            .apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai") }
            .format(java.util.Date()))

    /** 签到轮结束后推送战报（未配置则静默跳过；失败写 RunLog 可见） */
    fun maybePushSummary(ctx: Context, text: String) {
        val cfg = SettingsStore.load(ctx)
        if (cfg.pushChannel.isBlank()) {
            RunLog.add("📮 未配置推送通道（到「结果推送」页设置钉钉）")
            RunLog.save(ctx)
            return
        }
        Thread {
            try {
                val r = send(cfg, "【签到战报】\n$text")
                RunLog.add("📮 战报已推送（$r）")
            } catch (e: Exception) {
                RunLog.add("📮 推送失败：${e.message?.take(80)}")
            }
            RunLog.save(ctx)
        }.start()
    }

    /** 最小 SMTP 客户端：465 隐式 SSL / 其他端口 STARTTLS，AUTH LOGIN */
    object Smtp {
        private var sock: Socket? = null
        private var ins: BufferedReader? = null
        private var outs: java.io.OutputStream? = null

        private fun rd(): String {
            val sb = StringBuilder()
            while (true) {
                val line = ins?.readLine() ?: throw Exception("连接中断")
                sb.append(line).append("\n")
                if (line.length < 4 || line[3] != '-') break
            }
            val s = sb.toString()
            val code = s.take(3).toIntOrNull() ?: throw Exception("异常响应: $s")
            if (code >= 500) throw Exception("SMTP $s".take(160))
            return s
        }

        private fun cmd(s: String): String {
            outs?.write((s + "\r\n").toByteArray(Charsets.UTF_8)); outs?.flush()
            return rd()
        }

        fun send(host: String, port: Int, user: String, pass: String, to: String, subject: String, body: String): String {
            var cur: Socket? = null
            try {
                cur = (if (port == 465) SSLSocketFactory.getDefault().createSocket(host, port)
                else Socket(host, port))
                cur.soTimeout = 20000
                sock = cur
                ins = BufferedReader(InputStreamReader(cur.getInputStream(), Charsets.UTF_8))
                outs = cur.getOutputStream()
                rd() // 220
                cmd("EHLO yun139")
                if (port != 465) {
                    cmd("STARTTLS")
                    val m = javax.net.ssl.SSLSocketFactory::class.java.getMethod("createSocket",
                        Socket::class.java, String::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                    val ssl = m.invoke(javax.net.ssl.SSLSocketFactory.getDefault(), cur!!, host, port, false) as SSLSocket
                    sock = ssl
                    ins = BufferedReader(InputStreamReader(ssl.getInputStream(), Charsets.UTF_8))
                    outs = ssl.getOutputStream()
                    cmd("EHLO yun139")
                }
                val b64 = { s: String -> android.util.Base64.encodeToString(s.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP) }
                cmd("AUTH LOGIN"); cmd(b64(user)); cmd(b64(pass))
                cmd("MAIL FROM:<$user>")
                cmd("RCPT TO:<$to>")
                cmd("DATA")
                val sub = "=?UTF-8?B?" + b64(subject) + "?="
                val safe = body.replace("\r\n", "\n").replace("\n.", "\n..")
                outs?.write(("Subject: $sub\r\nFrom: <$user>\r\nTo: <$to>\r\nMIME-Version: 1.0\r\n" +
                    "Content-Type: text/plain; charset=UTF-8\r\n\r\n$safe\r\n.\r\n").toByteArray(Charsets.UTF_8))
                outs?.flush()
                rd()
                cmd("QUIT")
                return "✅ 邮件已发送至 $to"
            } finally {
                runCatching { sock?.close() }
                sock = null; ins = null; outs = null
            }
        }
    }
}
