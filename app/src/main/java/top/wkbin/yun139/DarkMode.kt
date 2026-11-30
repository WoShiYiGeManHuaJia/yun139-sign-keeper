package top.wkbin.yun139

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.util.Log

/**
 * 浅色 / 深色主题切换。
 *
 * 因为本项目没有 res/values/themes.xml（所有配色都是 MainActivity 里的
 * C_* 字符串常量 + Color.parseColor 直接使用），所以深色模式采用
 * "运行时重写调色板" 方案：
 *
 *   DarkMode.applyPalette(activity)   // 在 buildUi 之前调用
 *
 * 它会把 [DarkPalette] 里的颜色逐个写回 MainActivity 的 C_* 变量，
 * 之后 MainActivity 里数百处 Color.parseColor(C_XXX) 全部自动跟随，
 * 无需改动任何一处 UI 代码。
 *
 * 模式：light / dark / system（跟随系统），持久化在 SharedPreferences。
 */
object DarkMode {

    private const val TAG = "DarkMode"
    private const val PREF = "yun139_prefs"
    private const val KEY = "dark_mode"

    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_SYSTEM = "system"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun mode(ctx: Context): String =
        prefs(ctx).getString(KEY, MODE_SYSTEM) ?: MODE_SYSTEM

    fun setMode(ctx: Context, mode: String) {
        prefs(ctx).edit().putString(KEY, mode).apply()
    }

    /** 当前是否应使用深色 */
    fun isDark(ctx: Context): Boolean {
        return when (mode(ctx)) {
            MODE_DARK -> true
            MODE_LIGHT -> false
            else -> systemInDark(ctx)
        }
    }

    private fun systemInDark(ctx: Context): Boolean = try {
        val ui = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        ui == Configuration.UI_MODE_NIGHT_YES
    } catch (e: Throwable) {
        Log.w(TAG, "system uiMode read failed")
        false
    }

    /**
     * 把当前调色板写回 MainActivity 的 C_* 变量。
     * 必须在构建 UI 之前调用；调用后重启 Activity 才会整体重绘。
     */
    fun applyPalette(a: MainActivity) {
        val dark = try { BuildConfig.REQUIRE_ACTIVATION && isDark(a) } catch (_: Throwable) { false }
        val p = DarkPalette.of(dark)
        try {
            a.C_PRIMARY = p.getValue("C_PRIMARY")
            a.C_PRIMARY_DARK = p.getValue("C_PRIMARY_DARK")
            a.C_BG = p.getValue("C_BG")
            a.C_TEXT = p.getValue("C_TEXT")
            a.C_SUB = p.getValue("C_SUB")
            a.C_OK = p.getValue("C_OK")
            a.C_OK_BG = p.getValue("C_OK_BG")
            a.C_ERR = p.getValue("C_ERR")
            a.C_ERR_BG = p.getValue("C_ERR_BG")
            a.C_WARN = p.getValue("C_WARN")
            a.C_WARN_BG = p.getValue("C_WARN_BG")
            a.C_GRAY_BG = p.getValue("C_GRAY_BG")
            a.C_BLUE2 = p.getValue("C_BLUE2")
            a.C_BEAN = p.getValue("C_BEAN")
            a.C_DEEP = p.getValue("C_DEEP")
        } catch (e: Throwable) {
            Log.w(TAG, "applyPalette failed: ${e.message}")
        }
    }

    /** 供 UI 显示的模式名 */
    fun label(ctx: Context): String = when (mode(ctx)) {
        MODE_DARK -> "深色"
        MODE_LIGHT -> "浅色"
        else -> if (isDark(ctx)) "跟随系统（深色）" else "跟随系统（浅色）"
    }
}
