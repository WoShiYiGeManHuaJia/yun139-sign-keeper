package top.wkbin.yun139

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 真实行为任务扩展（移植自 caiyun 项目 3238614968/caiyun）
 * 上传随机文件 + 创建/清理分享链接，完成"上传类/分享类"任务拿云朵
 */
object TaskExtra {
    private const val TAG = "TaskExtra"
    private val HEX = "0123456789abcdef".toCharArray()

    private fun sha256Hex(data: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(data)
        val sb = StringBuilder(64)
        for (b in d) { val v = b.toInt() and 0xFF; sb.append(HEX[v ushr 4]).append(HEX[v and 0xF]) }
        return sb.toString()
    }

    private fun randHex(n: Int): String {
        val r = java.security.SecureRandom()
        val sb = StringBuilder(n)
        repeat(n) { sb.append(HEX[r.nextInt(16)]) }
        return sb.toString()
    }

    /** 上传随机文本文件到云盘根目录，返回 fileID（失败返回 null） */
    fun uploadRandomFile(bodyB64: String): String? {
        try {
            val name = "auto_upload_${randHex(8)}.txt"
            val content = randHex(64).toByteArray()
            val sz = content.size

            // 1) createUploadFile
            val authH = mapOf("Authorization" to bodyB64, "Content-Type" to "application/json; charset=utf-8")
            val createBody = JSONObject().put("createUploadFileReq", JSONObject()
                .put("fileName", name).put("fileSize", sz).put("fileType", 1)
                .put("parentFileId", "").put("domainCode", "001001")).toString().toByteArray()
            val (c1, r1) = Engine.http("https://yun.139.com/orchestration/personalCloud-rebuild/upload/v1.0/uploadAndDownload?action=create&manual=0&opScene=3", "POST", createBody, authH, 2)
            if (c1 != 200) return null
            val j1 = JSONObject(r1).optJSONObject("data")?.optJSONObject("createUploadFileRes") ?: return null
            val uploadId = j1.optString("uploadID").ifEmpty { j1.optString("uploadId") }
            val fileId = j1.optString("fileID").ifEmpty { j1.optString("fileId") }
            val partInfos = j1.optJSONArray("partInfos") ?: JSONArray()
            val uploadUrl = partInfos.optJSONObject(0)?.optString("uploadURL") ?: ""
            if (fileId.isEmpty()) return null

            // 2) PUT binary to uploadURL
            if (uploadUrl.isNotEmpty()) {
                Engine.http(uploadUrl, "PUT", content, mapOf("Content-Type" to "application/octet-stream"), 2)
            }

            // 3) commitUploadFile
            val commitBody = JSONObject().put("commitUploadFileReq", JSONObject()
                .put("uploadID", uploadId).put("fileID", fileId)
                .put("etags", JSONArray().put("1")).put("contentMd5", sha256Hex(content)).put("thumbnail", "")).toString().toByteArray()
            Engine.http("https://yun.139.com/orchestration/personalCloud-rebuild/upload/v1.0/uploadAndDownload?action=commit&opScene=3", "POST", commitBody, authH, 2)
            return fileId
        } catch (_: Exception) {
            return null
        }
    }

    /** 创建分享链接（getOutLink），返回 linkID（失败返回 null） */
    fun createShare(bodyB64: String, phone: String, fileIds: List<String>): String? {
        try {
            val authH = mapOf("Authorization" to bodyB64, "Content-Type" to "application/json; charset=utf-8")
            val webArr = JSONArray(); fileIds.forEach { webArr.put(it) }
            val body = JSONObject().put("getOutLinkReq", JSONObject()
                .put("coType", 0).put("coValue", "").put("directoryInfo", JSONArray())
                .put("expireType", "0").put("isPromote", 0).put("note", "auto-share")
                .put("payFlag", "0").put("remark", "")
                .put("stamp", JSONObject().put("exponent", 0).put("modulus", "0"))
                .put("state", "1").put("tasks", JSONArray()).put("userId", phone)
                .put("videoType", "0").put("webFileName", webArr).put("webFileSid", webArr)
                .put("wood", 0).put("ydate", "").put("ysign", "")).toString().toByteArray()
            val (c, r) = Engine.http("https://yun.139.com/orchestration/personalCloud-rebuild/outlink/v1.0/getOutLink", "POST", body, authH, 2)
            if (c != 200) return null
            val j = JSONObject(r).optJSONObject("data")?.optJSONObject("getOutLinkRes")
            return j?.optString("linkID")?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            return null
        }
    }

    /** 清理分享链接（delOutLink） */
    fun deleteShare(bodyB64: String, linkIds: List<String>): Boolean = try {
        val authH = mapOf("Authorization" to bodyB64, "Content-Type" to "application/json; charset=utf-8")
        val arr = JSONArray(); linkIds.forEach { arr.put(it) }
        val body = JSONObject().put("delOutLinkReq", JSONObject().put("linkIDs", arr)).toString().toByteArray()
        Engine.http("https://yun.139.com/orchestration/personalCloud-rebuild/outlink/v1.0/delOutLink", "POST", body, authH, 2).first == 200
    } catch (_: Exception) { false }

    /** 删除临时文件（清理） */
    fun deleteFiles(bodyB64: String, fileIds: List<String>): Boolean {
        try {
            val authH = mapOf("Authorization" to bodyB64, "Content-Type" to "application/json; charset=utf-8")
            val arr = JSONArray(); fileIds.forEach { arr.put(it) }
            val body = JSONObject().put("deleteFileReq", JSONObject().put("fileIds", arr)).toString().toByteArray()
            return Engine.http("https://yun.139.com/orchestration/personalCloud-rebuild/file/v1.0/deleteFile", "POST", body, authH, 2).first == 200
        } catch (_: Exception) {
            return false
        }
    }

    /**
     * 执行上传/分享类任务：检测任务列表中的 upload/share 步骤并完成
     * @param bodyB64 Authorization 头值（Basic xxx）
     * @param phone 手机号（分享需要）
     * @param taskNames 返回完成的任务名
     */
    fun runRealTasks(jwt: String, bodyB64: String, phone: String, doTaskPost: (String) -> Boolean, clickTask: (String) -> Boolean): List<String> {
        val done = mutableListOf<String>()
        val uploadedIds = mutableListOf<String>()
        val sharedLinkIds = mutableListOf<String>()
        try {
            val tasks = fetchTasks(jwt)
            for (t in tasks) {
                if (t.state == "FINISH") continue
                val steps = t.steps
                // 上传类任务
                if (steps.any { it.contains("upload", true) || it.contains("UpLoad", true) }) {
                    val fid = uploadRandomFile(bodyB64)
                    if (fid != null) {
                        uploadedIds.add(fid)
                        // 真实行为 → doTaskPost(taskId) 登记 → click 推进（开源项目同款顺序）
                        doTaskPost(t.id)
                        clickTask(t.id)
                        done.add(t.name)
                        try { Thread.sleep(800) } catch (_: Exception) { }
                    }
                }
                // 分享类任务
                if (steps.any { it.contains("share", true) || it.contains("Share", true) }) {
                    if (uploadedIds.isEmpty()) { val fid = uploadRandomFile(bodyB64); if (fid != null) uploadedIds.add(fid) }
                    if (uploadedIds.isNotEmpty()) {
                        val lid = createShare(bodyB64, phone, uploadedIds)
                        if (lid != null) {
                            sharedLinkIds.add(lid)
                            doTaskPost(t.id)
                            clickTask(t.id)
                            done.add(t.name)
                            try { Thread.sleep(800) } catch (_: Exception) { }
                        }
                    }
                }
            }
        } catch (_: Exception) { }
        // 清理：删除临时分享和文件
        if (sharedLinkIds.isNotEmpty()) deleteShare(bodyB64, sharedLinkIds)
        if (uploadedIds.isNotEmpty()) deleteFiles(bodyB64, uploadedIds)
        return done
    }

    private data class RawTask(val id: String, val name: String, val state: String, val steps: List<String>)

    /** 任务列表（2026-11-03 对齐开源项目 caiyun-ref：taskListV3 直连 m.mcloud.139.com）。
     *  老接口 /market/signin/task/taskList 走 caiyun.feixin 域，在 App 内易卡且步骤信息不全。 */
    private fun fetchTasks(jwt: String): List<RawTask> {
        val out = mutableListOf<RawTask>()
        val h = mapOf(
            "jwtToken" to jwt, "jwttoken" to jwt,
            "User-Agent" to "Mozilla/5.0 (Linux; Android 12) Mobile MCloudApp/13.2.5.0",
            "X-Requested-With" to "com.chinamobile.mcloud",
            "Origin" to "https://m.mcloud.139.com",
            "Referer" to "https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin&sourceid=1097",
            "activityId" to "sign_in_3", "appVersion" to "13.2.5.0",
            "deviceId" to Engine.DEV_ID, "Accept" to "*/*"
        )
        val body = JSONObject().put("marketname", "sign_in_3").put("client", 0)
            .put("clientVersion", "13.2.5").toString().toByteArray()
        val text = try {
            val (c, t) = Engine.http("https://m.mcloud.139.com/ycloud/signin/task/taskListV3", "POST", body, h, 1)
            if (c !in 200..299) return out else t
        } catch (_: Exception) { return out }
        val arr = try { JSONObject(text).optJSONArray("result") } catch (_: Exception) { null } ?: return out
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val steps = mutableListOf<String>()
            val sa = t.optJSONArray("stepTypeSet")
            if (sa != null) for (k in 0 until sa.length()) steps.add(sa.optString(k))
            out.add(RawTask(t.optString("id"), t.optString("name").replace(Regex("<[^>]*>"), ""),
                t.optString("state"), steps.distinct()))
        }
        return out
    }
}
