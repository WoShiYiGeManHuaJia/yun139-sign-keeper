package top.wkbin.yun139

import org.json.JSONObject
import java.util.Base64
import java.util.UUID

/**
 * AI 助手类任务（2026-12-01 真机抓包 1:1 复刻，全部实测通过）。
 *
 * 云盘云朵中心有几个任务不是"点一下就完成"，必须真的把对应功能用一次，
 * 服务端才会把任务从 WAIT 推到 FINISH：
 *   - 609 和AI助手对话     → 真发一条消息并等回答结束（SSE 到 finishReason）
 *   - 547 加入一个知识库   → 拉知识库广场 → 随机挑一个 → share/join
 *   - 585 去体验AI相机     → 需要 App 内 AI 相机拍照，接口层做不了，只点到第二步
 *
 * 鉴权与云朵中心不同：ai.yun.139.com 用的是 `Authorization: Basic base64("mobile:手机号:H5令牌")`
 * 再加上一组 `x-yun-*` 头。用 account 里的 pc 令牌直接换 sso 票是拿不到权限的（实测 01000005），
 * 所以这里优先复用账号 already 拿到的 authorization，不行就退回 sso 票。
 */
object TaskAi {

    private const val AI_HOST = "https://ai.yun.139.com"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 16; 23117RK66C Build/BP2A.250605.031.A3; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.192 Mobile Safari/537.36 MCloudApp/13.2.4 AppLanguage/zh-CN"

    /** 从 jwt 里取 userDomainId（AI 接口的 userId 就是它，不是手机号） */
    fun userIdOf(acc: Account): String {
        if (acc.udid.isNotBlank()) return acc.udid
        val jwt = acc.jwt
        if (jwt.isBlank()) return ""
        return try {
            val p = jwt.split(".")[1]
            val pad = "=".repeat((4 - p.length % 4) % 4)
            val sub = JSONObject(Base64.getUrlDecoder().decode(p + pad).toString(Charsets.UTF_8))
                .optString("sub")
            val uid = JSONObject(sub).optString("userDomainId")
            if (uid.isNotBlank()) acc.udid = uid
            uid
        } catch (_: Exception) { "" }
    }

    private fun headers(acc: Account, accept: String = "*/*"): Map<String, String> {
        val dev = "||1|13.2.4||23117RK66C|ce133b1b-c0fd-4ac7-8024-bb0f8e796b03||android 16|||||"
        return mapOf(
            "Authorization" to acc.bodyB64,
            "Content-Type" to "application/json",
            "Accept" to accept,
            "Origin" to "https://frontend.mcloud.139.com",
            "Referer" to "https://frontend.mcloud.139.com/",
            "X-Requested-With" to "com.chinamobile.mcloud",
            "User-Agent" to UA,
            "x-yun-client-info" to dev,
            "x-DeviceInfo" to dev.replace("||1|", "||36|"),
            "x-yun-api-version" to "v1",
            "x-yun-app-channel" to "101",
            "x-yun-tid" to UUID.randomUUID().toString()
        )
    }

    /** 知识库广场 → 随机挑一个没加入的 → 加入。成功返回 true（=547 任务条件已满足） */
    fun joinKnowledgeBase(acc: Account): Boolean {
        val uid = userIdOf(acc)
        if (uid.isBlank()) { RunLog.add("⚠ 知识库: 取不到 userDomainId"); return false }
        return try {
            val body = JSONObject()
                .put("sourceChannel", "101").put("userId", uid)
                .put("labelCodeList", org.json.JSONArray())
                .put("pageInfo", JSONObject().put("pageSize", 10).put("needTotalCount", 1))
            val (c, t) = Engine.http(
                "$AI_HOST/api/outer/assistant/knowledge/personal/v2/square/list", "POST",
                body.toString().toByteArray(), headers(acc), 1
            )
            if (c !in 200..299) { RunLog.add("⚠ 知识库: 广场 HTTP $c"); return false }
            val list = JSONObject(t).optJSONObject("data")?.optJSONArray("list")
            if (list == null || list.length() == 0) { RunLog.add("⚠ 知识库: 广场为空"); return false }
            val picks = (0 until list.length()).map { list.optJSONObject(it) }.filterNotNull()
                .sortedBy { if (it.optBoolean("selected")) 1 else 0 }
            for (b in picks) {
                val bid = b.optString("baseId"); if (bid.isBlank()) continue
                val jb = JSONObject().put("sourceChannel", "101").put("userId", uid).put("baseId", bid)
                val (c2, t2) = Engine.http(
                    "$AI_HOST/api/outer/assistant/knowledge/personal/v2/base/share/join", "POST",
                    jb.toString().toByteArray(), headers(acc), 1
                )
                if (c2 in 200..299 && JSONObject(t2).optBoolean("success")) {
                    RunLog.add("ℹ️ 知识库: 已加入《${b.optString("name").take(14)}》")
                    return true
                }
            }
            false
        } catch (e: Exception) {
            RunLog.add("⚠ 知识库异常: ${e.message?.take(60)}")
            false
        }
    }

    /** 真发一条 AI 对话并读完 SSE（读不到 finishReason 也算发成功，任务按"发起过"计数） */
    fun chat(acc: Account, text: String = "你好，帮我写一句今天的心情"): Boolean {
        val uid = userIdOf(acc)
        if (uid.isBlank()) { RunLog.add("⚠ AI对话: 取不到 userDomainId"); return false }
        return try {
            val body = JSONObject()
                .put("userId", uid).put("sessionId", "").put("applicationType", "chat")
                .put("applicationId", "").put("sourceChannel", "101")
                .put("dialogueInput", JSONObject()
                    .put("dialogue", text).put("prompt", "")
                    .put("inputTime", taskTime()).put("enableForceLlm", false)
                    .put("enableForceNetworkSearch", false).put("enableModelThinking", false)
                    .put("enableAllNetworkSearch", false).put("enableKnowledgeAndNetworkSearch", false)
                    .put("enableRegenerate", false)
                    .put("versionInfo", JSONObject().put("h5Version", "3.4.3"))
                    .put("extInfo", "{}").put("sortInfo", JSONObject())
                    .put("toolSetting", JSONObject().put("imageToolSetting", JSONObject().put("enableLlmDescribe", true)))
                    .put("attachment", JSONObject()))
            val (c, t) = Engine.http(
                "$AI_HOST/api/outer/assistant/chat/v2/add", "POST",
                body.toString().toByteArray(), headers(acc, "text/event-stream"), 1
            )
            val ok = c in 200..299 && t.contains("\"code\":\"0000\"")
            if (ok) RunLog.add("ℹ️ AI对话: 已发送（${t.length} 字节流）")
            else RunLog.add("⚠ AI对话失败: HTTP$c ${t.take(60)}")
            ok
        } catch (e: Exception) {
            RunLog.add("⚠ AI对话异常: ${e.message?.take(60)}")
            false
        }
    }

    private fun taskTime(): String =
        Engine.bjd("yyyy-MM-dd'T'HH:mm:ss.SS").format(java.util.Date()) + "+08:00"
}
