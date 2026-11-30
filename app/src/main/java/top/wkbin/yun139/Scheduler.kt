package top.wkbin.yun139

import top.wkbin.yun139.keepalive.KeepAlive

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar
import java.util.TimeZone

/** 精确闹钟调度：用户自定义每日时间（默认 09:00），跑完即睡，后台零常驻 */
object Scheduler {
    const val CH_RUN = "sign_run"
    const val CH_RESULT = "sign_result"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_RUN, "签到进行中", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(
            NotificationChannel(CH_RESULT, "签到战报", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun nextSlotMillis(hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        cal.apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    /** 解析 "HH:mm" 列表，过滤非法格式并去重排序 */
    private fun slots(ctx: Context): List<Pair<Int, Int>> {
        val c = SettingsStore.load(ctx)
        return c.signTimes.mapNotNull { t ->
            val p = t.split(":")
            val h = p.getOrNull(0)?.toIntOrNull(); val m = p.getOrNull(1)?.toIntOrNull()
            if (h == null || m == null || h !in 0..23 || m !in 0..59) null else h to m
        }.distinct().sortedBy { it.first * 60 + it.second }
    }

    fun nextRunMillis(ctx: Context): Long? {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        val all = slots(ctx).map { (h, m) -> nextSlotMillis(h, m) }
        return all.minOrNull()
    }

    fun ensure(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val list = slots(ctx)
        // 先清掉旧闹钟（防删时间点后残留），最多清 8 个
        for (i in 0 until 8) {
            val pi = PendingIntent.getBroadcast(ctx, 100 + i,
                Intent(ctx, AlarmReceiver::class.java).setAction("top.wkbin.yun139.RUN"),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pi != null) am.cancel(pi)
        }
        // 为每个时间点设独立闹钟
        val exactOk = Build.VERSION.SDK_INT < 31 ||
                am.canScheduleExactAlarms() ||
                ctx.checkSelfPermission("android.permission.SCHEDULE_EXACT_ALARM") ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        list.forEachIndexed { idx, (h, m) ->
            val pi = PendingIntent.getBroadcast(
                ctx, 100 + idx,
                Intent(ctx, AlarmReceiver::class.java).setAction("top.wkbin.yun139.RUN"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val at = nextSlotMillis(h, m)
            if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, pi)
        }
    }

    /** 补签窗口（2h）：任一设定时间后 2 小时内存在未签账号 → 立即补跑 */
    fun shouldRunNow(ctx: Context): Boolean {
        val list = Store.load(ctx)
        if (list.isEmpty()) return false
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val inWindow = slots(ctx).any { (h, m) ->
            val slot = h * 60 + m
            val diff = (nowMin - slot + 24 * 60) % (24 * 60)
            diff in 0..120   // 时间点后 2 小时内
        }
        if (!inWindow) return false
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }.format(java.util.Date())
        return list.any { !it.signedToday(today) }
    }

    fun startRun(ctx: Context, auto: Boolean): Boolean {
        return try {
            val it = Intent(ctx, SignService::class.java).putExtra("auto", auto)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(it)
            else ctx.startService(it)
            true
        } catch (e: Exception) {
            false
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != "top.wkbin.yun139.RUN") return
        if (!Scheduler.startRun(ctx, auto = true)) {
            // FGS 后台启动被 OEM 拦时退化为 goAsync 直跑（跑一半也比不跑强）
            val bg = goAsync()
            Thread {
                try { RunAll.execute(ctx, auto = true) } finally { bg.finish() }
            }.start()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // 开机/应用更新后复核 Shizuku 白名单（Android 12+ 禁止后台冷启 FGS，只做复核不拉服务）
        Thread { KeepAlive.apply(ctx) }.start()
        Scheduler.ensure(ctx)
        if (Scheduler.shouldRunNow(ctx)) {
            if (!Scheduler.startRun(ctx, auto = true)) {
                val bg = goAsync()
                Thread {
                    try { RunAll.execute(ctx, auto = true) } finally { bg.finish() }
                }.start()
            }
        }
    }
}
