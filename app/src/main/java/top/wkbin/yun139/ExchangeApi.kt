package top.wkbin.yun139

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 云朵商城查询 API（2026-11-08 HAR 实锤：/ycloud/signin/page/exchangeList）
 *
 * 只做查询，不做兑换（兑换需滑块+短信验证码，链路未打通且风控严格）。
 *
 * 商品字段映射：
 *   POrder              = 所需云朵豆数
 *   dailyRemainderCount = 今日剩余可兑数量
 *   count               = 总库存
 *   groupId             = 分组（0=云盘存储 1=视频会员 2=音乐会员 5=生活红包
 *                         7=寄件券 8=转存券 9=软件会员 11=餐饮券 16=话费红包 99=其他）
 */
object ExchangeApi {

    private const val BASE = "https://m.mcloud.139.com"
    private const val UA = "Mozilla/5.0 (Linux; Android 16; Pixel 7 Build/UQ1A.240205.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/130.0.0.0 Mobile Safari/537.36"
    private const val XRW = "com.chinamobile.mcloud"
    private const val REFERER_LIST =
        "https://m.mcloud.139.com/portal/mobilecloud/index.html?path=newsignin&sourceid=1002&enableShare=1&token="

    /** 同一 jwt 的商品列表内存缓存有效期：60 秒（商城弹窗反复开关时不重复打接口） */
    private const val CACHE_TTL_MS = 60_000L

    /** 极简内存缓存：jwt 指纹 -> (拉取成功时刻, 结果)。
     *  ConcurrentHashMap 保证读写线程安全；只缓存成功结果，失败不缓存以便下次重试。 */
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private class CacheEntry(val at: Long, val data: Map<String, List<Prize>>)

    /** 分组展示名 */
    fun groupName(gid: String): String = when (gid) {
        "0" -> "☁️ 云盘 · 空间/会员"
        "1" -> "🎬 视频会员"
        "2" -> "🎵 音乐会员"
        "5" -> "🧧 生活红包"
        "7" -> "📦 寄件券"
        "8" -> "💳 转存券"
        "9" -> "🛠  软件会员"
        "11" -> "🍜 餐饮券"
        "16" -> "📱 话费红包"
        else -> "🎁 其他"
    }

    /** 分组主题色（分组胶囊底 + 商品卡左彩条） */
    fun groupColor(gid: String): String = when (gid) {
        "0" -> "#3B82F6"   // 云盘 - 蓝
        "1" -> "#8B5CF6"   // 视频 - 紫
        "2" -> "#EC4899"   // 音乐 - 粉
        "5" -> "#EF4444"   // 红包 - 红
        "7" -> "#F59E0B"   // 寄件 - 橙
        "8" -> "#06B6D4"   // 转存 - 青
        "9" -> "#6366F1"   // 软件 - 靛
        "11" -> "#10B981"  // 餐饮 - 绿
        "16" -> "#F97316"  // 话费 - 深橙
        else -> "#64748B"  // 其他 - 灰
    }

    data class Prize(
        val prizeId: Long,
        val prizeName: String,
        val price: Int,          // POrder：所需云朵
        val remain: Int,         // dailyRemainderCount：今日剩余
        val total: Int,          // count：总库存
        val dailyCount: Int,     // dailyCount：每日发放量
        val groupId: String,
        val imageUrl: String = ""
    )

    /** 商城总览（弹窗头部概览用） */
    data class ShopSummary(
        val totalCount: Int,     // 有效商品总件数
        val inStockCount: Int,   // 有货件数（remain>0 或 dailyCount<=0）
        val groupCount: Int,     // 分组数
        val minPrice: Int        // 最低所需云朵；无商品时 -1
    )

    /** 是否有货：今日还有剩余，或该奖品不受每日发放量限制（dailyCount<=0 视为不限额） */
    fun inStock(p: Prize): Boolean = p.remain > 0 || p.dailyCount <= 0

    /** 展平：Map<gid, List<Prize>> -> 按 price 升序的一维列表 */
    fun flatten(groups: Map<String, List<Prize>>): List<Prize> =
        groups.values.flatten().sortedWith(PRIZE_ORDER)

    /** 汇总：件数 / 有货数 / 最低所需云朵 */
    fun summarize(groups: Map<String, List<Prize>>): ShopSummary {
        val all = groups.values.flatten()
        return ShopSummary(
            totalCount = all.size,
            inStockCount = all.count { inStock(it) },
            groupCount = groups.size,
            minPrice = all.minOfOrNull { it.price } ?: -1
        )
    }

    /** 手动刷新：清掉指定 jwt 的缓存；jwt 为 null 时清空全部 */
    fun invalidate(jwt: String? = null) {
        if (jwt == null) cache.clear() else cache.remove(cacheKey(jwt))
    }

    /** 通用请求头（对齐 HAR：GET + 无 Content-Type + activityid=sign_in_3） */
    private fun headers(jwt: String): Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Origin" to BASE,
        "X-Requested-With" to XRW,
        "Referer" to REFERER_LIST,
        "jwtToken" to jwt,
        "jwttoken" to jwt,
        "activityid" to "sign_in_3",
        "appversion" to "13.2.4.0",
        "isdeviceid" to "true",
        "Accept" to "*/*"
    )

    /** 组内排序：price 升序（便宜的在前）→ 同价时 remain 降序（好抢的在前）→ 兜底 prizeId 升序保证确定性 */
    private val PRIZE_ORDER: Comparator<Prize> =
        compareBy<Prize> { it.price }.thenByDescending { it.remain }.thenBy { it.prizeId }

    /** 缓存键：不保存完整 jwt，只留长度 + 尾部 16 位指纹 */
    private fun cacheKey(jwt: String): String = "${jwt.length}:${jwt.takeLast(16)}"

    /** 库存语义归一：字段缺失/负数一律 clamp 到 >=0 */
    private fun nonNeg(v: Int): Int = if (v < 0) 0 else v

    /** 业务码：没有 code 字段（null）视为通过；非 0 视为失败 */
    private fun bizCode(o: JSONObject): Int? {
        val v = o.opt("code") ?: o.opt("resCode") ?: return null
        return when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }
    }

    private sealed class LoadResult
    private class Ok(val data: Map<String, List<Prize>>) : LoadResult()
    private class Failed(val reason: String) : LoadResult()

    /** 拉全部商品（按分组返回，组内 price 升序、同价 remain 降序）。
     *  任何失败（HTTP 非 200 / 业务码非 0 / JSON 异常）都返回 emptyMap()，绝不抛异常。
     *  同一 jwt 在 60 秒内直接复用上次结果。 */
    fun listPrizes(jwt: String): Map<String, List<Prize>> {
        if (jwt.isBlank()) {
            RunLog.add("⚠️ 商品列表：jwt 为空，跳过请求")
            return emptyMap()
        }

        val k = cacheKey(jwt)
        val hit = cache[k]
        if (hit != null && System.currentTimeMillis() - hit.at < CACHE_TTL_MS) {
            RunLog.add("ℹ️ 商品列表命中缓存：${hit.data.values.sumOf { it.size }} 件 / ${hit.data.size} 组（${CACHE_TTL_MS / 1000}s 内不重复请求）")
            return hit.data
        }

        val outcome = try {
            fetchPrizes(jwt)
        } catch (e: Exception) {
            Failed("未捕获异常 ${e.javaClass.simpleName}: ${e.message?.take(80)}")
        }

        if (outcome is Failed) {
            // 失败不写缓存，下次打开弹窗会重试
            RunLog.add("❌ 商品列表拉取失败：${outcome.reason} → 返回 0 件（不缓存）")
            return emptyMap()
        }

        val data = (outcome as Ok).data
        cache[k] = CacheEntry(System.currentTimeMillis(), data)
        RunLog.add("ℹ️ 商品列表：${data.values.sumOf { it.size }} 件 / ${data.size} 组（已缓存 ${CACHE_TTL_MS / 1000}s）")
        return data
    }

    /** 实际拉取 + 解析（只在 listPrizes 内部调用，失败原因带在返回值里） */
    private fun fetchPrizes(jwt: String): LoadResult {
        val (code, body) = Engine.httpDirect(
            "$BASE/ycloud/signin/page/exchangeList?client=app&clientVersion=13.2.4",
            "GET", null, headers(jwt)
        )
        if (code != 200) return Failed("HTTP$code: ${body.take(100)}")

        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            return Failed("响应非 JSON: ${body.take(100)}")
        }

        val biz = bizCode(root)
        if (biz != null && biz != 0) return Failed("业务码 code=$biz: ${body.take(100)}")

        val result = root.optJSONObject("result")
            ?: return Failed("响应无 result 节点: ${body.take(100)}")

        val groups = linkedMapOf<String, List<Prize>>()
        var skipped = 0
        for (key in result.keys()) {
            val arr = result.optJSONArray(key) ?: continue
            val list = ArrayList<Prize>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("prizeName").trim()
                val price = o.optInt("POrder")
                // 脏数据过滤：无名或价格 <=0 的奖品不可能兑换成功
                if (name.isEmpty() || price <= 0) { skipped++; continue }
                list.add(Prize(
                    prizeId = o.optLong("prizeId"),
                    prizeName = name,
                    price = price,
                    remain = nonNeg(o.optInt("dailyRemainderCount")),
                    total = nonNeg(o.optInt("count")),
                    dailyCount = nonNeg(o.optInt("dailyCount")),
                    groupId = key,
                    imageUrl = o.optString("imageUrl").trim()
                ))
            }
            if (list.isEmpty()) continue
            list.sortWith(PRIZE_ORDER)
            groups[key] = list
        }

        if (skipped > 0) RunLog.add("ℹ️ 商品列表过滤脏数据 $skipped 件（名称为空或价格≤0）")
        return Ok(groups)
    }
}
