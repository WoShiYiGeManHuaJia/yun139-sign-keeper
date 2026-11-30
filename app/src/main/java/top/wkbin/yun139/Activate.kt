package top.wkbin.yun139

import android.content.Context
import java.util.UUID

/**
 * 分享版激活模块（离线本地校验版）。
 *
 * 与旧版的区别：
 *  - 旧版把码交给远端服务校验（一码一机、一次性），本项目已改为纯本地校验，不依赖任何后端
 *  - 现在改为客户端内置码表，**不联网**，不依赖任何后端存活
 *
 * 要换激活码，只改下面 [LOCAL_CODES] 一处即可，其余逻辑不用动。
 * 相比旧版不再做「一码一机」绑定——同一码可多人使用，适合群里发放。
 */
object Activate {

    /**
     * 内置激活码表。
     * 比对前会做归一化：去空格、转大写、圈号数字→ASCII 数字，
     * 因此 "CODE①" / "CODE1" / "code ①" 都能通过。
     */
    private val LOCAL_CODES: List<String> = listOf(
        // 开源版本置空。分享版分发时在此填入自己的群名/暗号即可，逻辑无需改动。
        // 格式示例："YOUR_GROUP_CODE"
    )

    private const val SP_NAME = "activate_state"

    /**
     * 归一化输入：
     *  - 去掉所有空白
     *  - 英文转大写
     *  - 圈号 ①..⑳ → 1..20
     *  - 全角数字 ０..９ → 0..9
     * 目的：手机输入法很难打出 ①，允许群友直接打 1。
     */
    private fun norm(raw: String): String {
        val sb = StringBuilder()
        for (c in raw.trim().uppercase()) {
            when {
                c.isWhitespace() -> {}
                c in '①'..'⑳' -> sb.append((c.code - '①'.code + 1).toString())
                c in '１'..'９' -> sb.append((c.code - '１'.code + 1).toString())
                c == '０' -> sb.append('0')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** 设备唯一标识（仍保留：便于以后想恢复设备绑定时用） */
    fun deviceId(ctx: Context): String {
        val sp = ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)
        var id = sp.getString("device_id", "") ?: ""
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString().replace("-", "")
            sp.edit().putString("device_id", id).apply()
        }
        return id
    }

    /** 本地是否已激活 */
    fun isActivatedLocal(ctx: Context): Boolean =
        ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)
            .getBoolean("activated", false)

    /** 兼容旧调用点：离线版没有远端校验，直接回读本地状态 */
    fun verifyRemote(ctx: Context): Boolean = isActivatedLocal(ctx)

    /**
     * 提交激活码（纯本地比对，无网络请求）
     * @return Pair(成功?, 消息)
     */
    fun activate(ctx: Context, code: String): Pair<Boolean, String> {
        val input = norm(code)
        if (input.isEmpty()) return false to "请输入激活码"
        return if (LOCAL_CODES.any { norm(it) == input }) {
            ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean("activated", true).apply()
            true to "验证成功，欢迎加入！"
        } else {
            false to "激活码不正确，请向分发者确认"
        }
    }

    /** 清除激活状态（调试/换码用） */
    fun reset(ctx: Context) {
        ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("activated", false).apply()
    }
}
