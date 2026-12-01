package top.wkbin.yun139

import android.app.Application
import rikka.shizuku.Shizuku

/**
 * Application 级初始化。
 *
 * 必须存在的原因：Shizuku 的 binder 靠 ShizukuProvider(ContentProvider) 与 Shizuku 服务握手后
 * 才能被 pingBinder() 看到。若应用从未 touch 过 Shizuku 的监听，provider 可能不完成握手，
 * 表现为 pingBinder()=false、getVersion()=-1、"binder haven't been received"——
 * 即用户看到的"没有找到 Shizuku"。
 *
 * 这里在进程启动最早时机注册粘性监听，确保:
 *   1) Shizuku 已运行时立即拿到 binder
 *   2) Shizuku 后启动时也能收到通知
 */
class AppInit : Application() {

    override fun onCreate() {
        super.onCreate()
        try {
            // 领豆接口的 deviceId：用户自己改过的存 SP，没存过用代码里的真机默认值
            val sp = getSharedPreferences("cmcc_dev", MODE_PRIVATE)
            sp.getString("smid", null)?.let { if (it.isNotBlank()) Engine.setDeviceId(it) }
        } catch (_: Throwable) { }
        try {
            // 粘性监听：即使 binder 已经就绪也会立刻回调
            Shizuku.addBinderReceivedListenerSticky {
                runCatching { RunLog.add("🔗 Shizuku binder 已连接 v=${Shizuku.getVersion()}") }
            }
            Shizuku.addBinderDeadListener {
                runCatching { RunLog.add("🔌 Shizuku binder 已断开") }
            }
            // 主动触发一次握手
            val ping = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            RunLog.add("🔧 Shizuku 初始化 pingBinder=$ping")
        } catch (e: Throwable) {
            runCatching { RunLog.add("⚠ Shizuku 初始化异常: ${e.javaClass.simpleName}") }
        }
    }
}
