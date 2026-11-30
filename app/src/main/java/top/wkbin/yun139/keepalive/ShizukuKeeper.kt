package top.wkbin.yun139.keepalive

import rikka.shizuku.Shizuku
import java.io.BufferedReader

/**
 * Shizuku 保活核心模块（通用模块 Shizuku保活通用模块.zip / ShizukuKeeper.kt 适配版）
 *
 * 约束（BOUNDARIES.md）：
 *  - 只做省电白名单 + 后台 AppOps，不触碰业务逻辑
 *  - 幂等；任何失败都不抛异常，返回结构化结果
 *  - 目标包名由调用方显式传入
 */
object ShizukuKeeper {

    data class Item(
        val key: String,
        val ok: Boolean,
        val skipped: Boolean = false,
        val detail: String = ""
    )

    data class Result(val pkg: String, val items: List<Item>) {
        val allOk: Boolean get() = items.all { it.ok || it.skipped }
        val failed: List<Item> get() = items.filter { !it.ok && !it.skipped }
        fun summary(): String = buildString {
            append(if (allOk) "✅ 保活已生效" else "⚠️ 部分未生效")
            items.forEach { append("\n${if (it.skipped) "➖" else if (it.ok) "✓" else "✗"} ${it.key}: ${it.detail.take(60)}") }
        }
    }

    fun isAvailable(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /** 诊断：返回每一步的真实结果，用于定位"没有找到 Shizuku"卡在哪一环 */
    fun diagnose(): String {
        val sb = StringBuilder()
        // 1) binder 是否连通
        val ping = try { Shizuku.pingBinder() } catch (e: Throwable) { false }
        sb.append("1. pingBinder=").append(ping)
        if (!ping) sb.append("（服务未运行/未启动，或包可见性被拦）")
        // 2) binder 版本号（-1 = 未拿到）
        val ver = try { Shizuku.getVersion() } catch (e: Throwable) { -1 }
        sb.append("\n2. Shizuku版本=").append(ver)
        // 3) 授权状态
        val granted = try {
            Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (e: Throwable) { false }
        sb.append("\n3. 已授权=").append(granted)
        // 4) 权限是否被拒绝过
        val denied = try { Shizuku.shouldShowRequestPermissionRationale() } catch (e: Throwable) { false }
        sb.append("\n4. 曾被拒绝=").append(denied)
        return sb.toString()
    }

    fun requestPermission(code: Int) {
        try { Shizuku.requestPermission(code) } catch (_: Throwable) {}
    }

    /** 请求授权，返回真实结果（不再静默吞异常） */
    fun requestPermissionVerbose(code: Int): String = try {
        Shizuku.requestPermission(code)
        "已发起授权请求（请到 Shizuku 弹窗点允许）"
    } catch (e: Throwable) {
        "requestPermission 抛异常: " + (e.javaClass.simpleName + ": " + (e.message ?: ""))
    }

    /**
     * 通过 Shizuku 以 shell UID 执行命令。
     * 注意：本地 shizuku-api.jar 的 Shizuku.newProcess 是 private（官方 maven 版为 public），
     * 这里用反射调用，兼容两种打包方式。
     */
    private fun run(cmd: String): Pair<Int, String> = try {
        val cls = Class.forName("rikka.shizuku.Shizuku")
        val m = cls.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().use(BufferedReader::readText)
        val err = p.errorStream.bufferedReader().use(BufferedReader::readText)
        val code = try { p.waitFor() } finally { p.destroy() }
        code to (out + err).trim()
    } catch (t: Throwable) {
        -1 to (t.message ?: t.javaClass.simpleName)
    }

    private fun safePkg(pkg: String): Boolean =
        pkg.matches(Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$"))

    /** 应用保活。幂等；逐条执行、逐条记录；不抛异常。 */
    fun apply(pkg: String): Result {
        if (!safePkg(pkg)) return Result(pkg, listOf(Item("package", false, detail = "非法包名")))
        if (!isAvailable()) return Result(pkg, listOf(Item("shizuku", false, detail = "服务未运行或未授权")))

        val cmds = listOf(
            "doze" to "dumpsys deviceidle whitelist +$pkg",
            "doze_cmd" to "cmd deviceidle whitelist +$pkg",
            "appops_any" to "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow",
            "appops_bg" to "cmd appops set $pkg RUN_IN_BACKGROUND allow"
        )
        val items = cmds.map { (key, cmd) ->
            val (code, text) = run(cmd)
            // 两种 deviceidle 形式在不同 ROM 上其一可能报 Unknown option，记为 SKIP 而非 FAIL
            val isAltUnavailable = key == "doze_cmd" && code != 0 &&
                (text.contains("Unknown", true) || text.contains("not found", true))
            Item(key, ok = code == 0, skipped = isAltUnavailable, detail = text.take(160))
        }
        return Result(pkg, items + verify(pkg).items)
    }

    /** 只读核验：确认白名单与 AppOps 是否真的生效。 */
    fun verify(pkg: String): Result {
        if (!safePkg(pkg)) return Result(pkg, listOf(Item("package", false, detail = "非法包名")))
        if (!isAvailable()) return Result(pkg, listOf(Item("shizuku", false, detail = "服务未运行或未授权")))
        val (c1, o1) = run("dumpsys deviceidle whitelist | grep -F '$pkg'")
        val (c2, o2) = run("cmd appops get $pkg | grep -E 'RUN_ANY_IN_BACKGROUND|RUN_IN_BACKGROUND'")
        return Result(
            pkg,
            listOf(
                Item("doze_whitelisted", ok = c1 == 0 && o1.contains(pkg), detail = o1.take(160)),
                Item("appops_allowed", ok = c2 == 0 && !o2.contains("ignore", true) && !o2.contains("deny", true), detail = o2.take(160))
            )
        )
    }

    /** 完整撤销，方便用户随时关闭。幂等。 */
    fun revoke(pkg: String): Result {
        if (!safePkg(pkg)) return Result(pkg, listOf(Item("package", false, detail = "非法包名")))
        if (!isAvailable()) return Result(pkg, listOf(Item("shizuku", false, detail = "服务未运行或未授权")))
        val cmds = listOf(
            "doze-remove" to "dumpsys deviceidle whitelist -$pkg",
            "appops_any" to "cmd appops set $pkg RUN_ANY_IN_BACKGROUND default",
            "appops_bg" to "cmd appops set $pkg RUN_IN_BACKGROUND default"
        )
        return Result(pkg, cmds.map { (k, c) -> val (code, text) = run(c); Item(k, code == 0, detail = text.take(160)) })
    }
}
