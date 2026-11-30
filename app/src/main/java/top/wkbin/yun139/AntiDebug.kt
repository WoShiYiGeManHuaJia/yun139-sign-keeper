package top.wkbin.yun139

import android.content.Context
import android.os.Debug
import android.util.Log
import java.io.File

/**
 * 加固自检：检测调试器 / 模拟器 / Root 等风险环境。
 *
 * 仅记录日志，不硬性退出——分享版面向正常用户，误判会让真机直接用不了。
 * 真正的防改保护来自 R8 混淆（见 proguard-rules.pro）+ share flavor 分流。
 */
object AntiDebug {
    private const val TAG = "AntiDebug"

    data class Risk(val name: String, val detail: String)

    fun scan(): List<Risk> {
        val out = mutableListOf<Risk>()
        try {
            if (BuildConfig.DEBUG) out.add(Risk("DEBUG", "debug build"))
            if (Debug.isDebuggerConnected()) out.add(Risk("DEBUGGER", "debugger attached"))
        } catch (_: Throwable) {}
        try {
            val env = java.lang.System.getenv()
            if (env != null && (env.containsKey("ro.kernel.qemu") || env.containsKey("ro.boot.qemu"))) {
                out.add(Risk("EMULATOR", "qemu env"))
            }
            if (File("/dev/socket/qemud").exists() || File("/dev/qemu_pipe").exists()) {
                out.add(Risk("EMULATOR", "qemu device"))
            }
        } catch (_: Throwable) {}
        try {
            if (File("/system/xbin/su").exists() || File("/system/bin/su").exists() ||
                File("/sbin/su").exists() || File("/system/app/Superuser.apk").exists()) {
                out.add(Risk("ROOT", "su found"))
            }
        } catch (_: Throwable) {}
        return out
    }

    /** 启动时调用一次：写日志 + 进 RunLog，方便用户自查 */
    fun log(ctx: Context) {
        val risks = scan()
        if (risks.isEmpty()) {
            Log.i(TAG, "加固自检：未发现风险环境")
        } else {
            risks.forEach { Log.w(TAG, "${it.name}: ${it.detail}") }
        }
        try {
            RunLog.add("🔒 加固自检：${if (risks.isEmpty()) "未发现风险环境" else risks.joinToString { it.name }}")
        } catch (_: Throwable) {}
    }
}
