package top.wkbin.yun139

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * 无障碍保活（Shizuku 之外的补充通道）。
 *
 * 原理：Android 对已启用的无障碍服务进程回收优先级极低，只要服务保持 connected，
 * 本 App 进程就很难被系统清掉；同时每 30s 做一次"自我续期"（重设 serviceInfo），
 * 让系统持续认为该服务在工作。
 *
 * 特点：无需 Shizuku、无需 Root，但需要用户到「设置 → 无障碍」手动开启，
 * 且服务运行时系统会常驻一条无障碍提示。
 *
 * 边界：不读取、不上传任何界面内容；onAccessibilityEvent 里不做任何处理。
 */
class A11yKeepAliveService : AccessibilityService() {

    companion object {
        private const val TAG = "A11yKeep"
        private const val PREF = "yun139_prefs"
        private const val KEY_RUNNING = "a11y_running"
        private const val TICK_MS = 30_000L

        @Volatile
        private var self: A11yKeepAliveService? = null

        /** 服务是否已连接（跨进程重启也能查，走 SharedPreferences） */
        fun isRunning(ctx: Context): Boolean = try {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_RUNNING, false)
        } catch (_: Throwable) {
            self != null
        }

        /** 打开系统无障碍设置，让用户手动开启本服务 */
        fun openSettings(ctx: Context): Boolean {
            return try {
                ctx.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (e: Throwable) {
                Log.w(TAG, "open a11y settings failed: ${e.message}")
                false
            }
        }

        /** 主动关闭自己（用户点"关闭无障碍保活"时） */
        fun stopSelfIfRunning() {
            try {
                self?.disableSelf()
            } catch (e: Throwable) {
                Log.w(TAG, "disableSelf failed: ${e.message}")
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            try {
                // 自我续期：重设 serviceInfo，保持系统侧"活跃"状态
                val info = serviceInfo
                if (info != null) serviceInfo = info
            } catch (_: Throwable) {
            }
            try {
                handler.postDelayed(this, TICK_MS)
            } catch (_: Throwable) {
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        self = this
        try {
            val info = serviceInfo ?: AccessibilityServiceInfo()
            info.eventTypes = AccessibilityServiceInfo.DEFAULT
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            serviceInfo = info
        } catch (e: Throwable) {
            Log.w(TAG, "apply serviceInfo failed: ${e.message}")
        }
        try {
            getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, true).apply()
        } catch (_: Throwable) {
        }
        try {
            handler.postDelayed(tick, TICK_MS)
        } catch (_: Throwable) {
        }
        Log.i(TAG, "无障碍保活服务已连接")
        try {
            RunLog.add("♿ 无障碍保活服务已连接")
        } catch (_: Throwable) {
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        self = null
        try {
            handler.removeCallbacks(tick)
        } catch (_: Throwable) {
        }
        try {
            getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, false).apply()
        } catch (_: Throwable) {
        }
    }

    /** 不处理任何界面事件——只借服务身份维持进程优先级 */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }
}
