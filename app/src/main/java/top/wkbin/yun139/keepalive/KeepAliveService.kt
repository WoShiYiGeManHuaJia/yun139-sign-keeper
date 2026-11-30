package top.wkbin.yun139.keepalive
import top.wkbin.yun139.MainActivity
import top.wkbin.yun139.RunLog

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * 前台服务 + 精确闹钟 + 开机重启（通用模块 Watchdog.kt 适配版）
 *
 * 关键点（模块 README）：
 *  - 只做白名单不够，进程要靠宿主自己持有的前台服务 + 重启调度才活得久
 *  - Android 8+ 前台服务通知不可隐藏；Android 12+ 后台冷启 FGS 受限，
 *    广播里只做「复核白名单」，不强行 startForegroundService
 */
class KeepAliveService : Service() {

    companion object {
        const val CHANNEL = "keep_alive"
        const val NOTIFICATION_ID = 1001
        const val ACTION_TICK = "top.wkbin.yun139.KEEPALIVE_TICK"

        /** 必须由用户可见的动作（点按钮）调用一次。 */
        fun start(ctx: Context) {
            val i = Intent(ctx, KeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, KeepAliveService::class.java))
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, "后台保活", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("云盘签到管家正在运行")
            .setContentText("后台保活中 · 点击查看或停止")
            .setOngoing(false)          // 允许滑动关闭，不隐藏
            .setContentIntent(
                android.app.PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        startForeground(NOTIFICATION_ID, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scheduleNextTick(this)
        // 复核一次白名单（服务被拉起说明进程重启过）
        Thread {
            val r = ShizukuKeeper.apply(packageName)
            RunLog.add("🔄 保活复核：${if (r.allOk) "白名单正常" else r.failed.joinToString { it.key }}")
        }.start()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        scheduleNextTick(this)   // 服务被杀也把闹钟续上
    }

    /** 精确闹钟：服务被杀后拉回；Doze 下用 allowWhileIdle，间隔 15 分钟 */
    private fun scheduleNextTick(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, 1001, Intent(ACTION_TICK).setPackage(ctx.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = System.currentTimeMillis() + 15 * 60 * 1000L
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExact(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Throwable) {
            try { am.set(AlarmManager.RTC_WAKEUP, at, pi) } catch (_: Throwable) {}
        }
    }
}

/** 定时 tick 接收器：收到广播后复核白名单（已在运行的 FGS 内续期） */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == KeepAliveService.ACTION_TICK) {
            Thread { ShizukuKeeper.apply(ctx.packageName) }.start()
        }
    }
}
