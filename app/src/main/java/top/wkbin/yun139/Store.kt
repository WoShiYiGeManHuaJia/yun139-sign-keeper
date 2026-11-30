package top.wkbin.yun139

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 账号凭证：body 密文原文永不变（V3 实锤：铸造只刷新 x-token/x-time/x-nonce/x-sign，xs 原样透传） */
class Account {
    var phone: String = ""          // 空串=待识别（首跑由 mint 响应 userName 回填）
    var url: String = ""
    var xk: String = ""
    var bodyB64: String = ""
    var ua: String = "okhttp/3.14.9"
    var contentType: String = "application/json; charset=utf-8"
    var xqen: String = "2"
    var xs: String = ""             // 网关 body 完整性头，随原文永久有效
    var prov: String = ""      // 省内归属码，非必填；留空则由服务端按号码归属地返回
    var city: String = ""      // 地市码，非必填
    var jwt: String = ""
    var day: String = ""            // 最近一次运行日期（北京时间 yyyy-MM-dd）
    var signed: String = ""         // "1"=当天已签
    var accumulate: Int = -1
    var prizes: MutableList<String> = mutableListOf()
    var lastRun: Long = 0
    var lastError: String = ""
    var awardDay: String = ""       // 最近一次「已签+查奖」完成日（本地探针跳过依据）
    var label: String = ""          // 用户自定义备注名（如：妈妈的号 / 1号）
    var udid: String = ""           // userDomainId 缓存（2026-11-03：authorization→/user/getUser 取，账号固定不变）

    val bodyKey: String get() = Crypto.md5(bodyB64).take(16)   // 整体哈希：同设备不同号的 body 前 48 字符是设备级相同前缀（ak/cid），会互相碰撞

    fun mask(): String {
        val base = if (phone.length >= 7) phone.take(3) + "****" + phone.takeLast(4)
        else if (phone.isNotEmpty()) phone else "待识别"
        return if (label.isNotEmpty()) "$label($base)" else base
    }

    fun signedToday(today: String): Boolean = day == today && signed == "1"

    fun toJSON(): JSONObject = JSONObject()
        .put("phone", phone).put("url", url).put("xk", xk).put("bodyB64", bodyB64)
        .put("ua", ua).put("contentType", contentType).put("xqen", xqen).put("xs", xs)
        .put("prov", prov).put("city", city).put("jwt", jwt)
        .put("day", day).put("signed", signed).put("accumulate", accumulate)
        .put("prizes", JSONArray(prizes)).put("lastRun", lastRun).put("lastError", lastError)
        .put("awardDay", awardDay).put("label", label).put("udid", udid)

    companion object {
        fun fromJSON(j: JSONObject): Account = Account().apply {
            phone = j.optString("phone"); url = j.optString("url"); xk = j.optString("xk")
            bodyB64 = j.optString("bodyB64"); ua = j.optString("ua", "okhttp/3.14.9")
            contentType = j.optString("contentType", "application/json; charset=utf-8")
            xqen = j.optString("xqen", "2"); xs = j.optString("xs")
            prov = j.optString("prov", ""); city = j.optString("city", "")
            jwt = j.optString("jwt"); day = j.optString("day"); signed = j.optString("signed")
            accumulate = j.optInt("accumulate", -1)
            prizes = mutableListOf<String>().apply {
                val a = j.optJSONArray("prizes") ?: JSONArray()
                for (i in 0 until a.length()) add(a.optString(i))
            }
            lastRun = j.optLong("lastRun", 0); lastError = j.optString("lastError")
            awardDay = j.optString("awardDay"); label = j.optString("label"); udid = j.optString("udid")
        }
    }
}

object Store {
    private fun file(ctx: Context) = File(ctx.filesDir, "accounts.json")

    @Synchronized
    fun load(ctx: Context): MutableList<Account> {
        val f = file(ctx)
        if (!f.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { Account.fromJSON(arr.getJSONObject(it)) }.toMutableList()
        } catch (_: Exception) { mutableListOf() }
    }

    @Synchronized
    fun save(ctx: Context, accounts: List<Account>) {
        val arr = JSONArray()
        accounts.forEach { arr.put(it.toJSON()) }
        file(ctx).writeText(arr.toString())
    }

    /** 去重合并：优先按 bodyKey（同一条抓包），其次按 phone（同号重抓替换旧凭证）。
     *  更新时保留用户态：备注名/jwt/签到状态/奖励记录不因重新导入而重置 */
    @Synchronized
    fun upsert(ctx: Context, acc: Account) {
        val list = load(ctx)
        val idx = list.indexOfFirst { it.bodyKey == acc.bodyKey }
            .let { if (it >= 0) it else list.indexOfFirst { e -> acc.phone.isNotEmpty() && e.phone == acc.phone } }
        if (idx >= 0) {
            val old = list[idx]
            acc.label = old.label
            if (acc.phone.isEmpty()) acc.phone = old.phone
            if (acc.jwt.isEmpty()) acc.jwt = old.jwt
            acc.day = old.day; acc.signed = old.signed; acc.accumulate = old.accumulate
            acc.prizes = old.prizes; acc.awardDay = old.awardDay
            acc.lastRun = old.lastRun; acc.lastError = old.lastError
            list[idx] = acc
        } else list.add(acc)
        save(ctx, list)
    }

    /** 直接改名：绕过 upsert 的合并（合并会用旧 label 覆盖新名字） */
    @Synchronized
    fun rename(ctx: Context, acc: Account, label: String) {
        acc.label = label
        val list = load(ctx)
        list.firstOrNull { it.bodyKey == acc.bodyKey }?.label = label
        save(ctx, list)
    }

    /** 首跑回填 phone 后清理同号旧条目（保留当前） */
    @Synchronized
    fun dedupeByPhone(ctx: Context, keep: Account) {
        if (keep.phone.isEmpty()) return
        val list = load(ctx).filter { it === keep || it.bodyKey == keep.bodyKey || it.phone != keep.phone }
        save(ctx, list)
    }

    @Synchronized
    fun remove(ctx: Context, acc: Account) {
        save(ctx, load(ctx).filter { it.bodyKey != acc.bodyKey })
    }
}
