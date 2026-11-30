package top.wkbin.yun139

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean

/** 统一执行器：遍历账号 → 引擎签到 → 持久化 → 通知战报；可被 Service / Receiver / UI 复用 */
object RunAll {
    private val running = AtomicBoolean(false)

    fun isRunning(): Boolean = running.get()

    fun execute(ctx: Context, auto: Boolean): List<String> {
        if (!running.compareAndSet(false, true)) return listOf("已有签到轮在进行中")
        try {
            val accounts = Store.load(ctx)
            if (accounts.isEmpty()) {
                if (auto) notify(ctx, "移动签到管家", "还没有账号：先用 Reqable 抓包导入一个号码")
                return listOf("无账号")
            }
            val report = mutableListOf<String>()
            for (acc in accounts) {
                acc.lastRun = System.currentTimeMillis()
                try {
                    val lines = Engine.signRun(acc)
                    val line = "✅ ${acc.mask()}: " + lines.joinToString("；")
                    report += line
                    RunLog.add(line)   // 逐账号实时写入，签到过程中可见
                } catch (e: Exception) {
                    acc.lastError = e.message ?: e.javaClass.simpleName
                    val line = "❌ ${acc.mask()}: ${acc.lastError}"
                    report += line
                    RunLog.add(line)   // 失败也实时写入
                }
                Store.save(ctx, accounts)
            }
            Scheduler.ensure(ctx)
            val ok = report.count { it.startsWith("✅") }
            RunLog.add("——— 本轮签到完成（成功 $ok/${accounts.size}）———")
            RunLog.save(ctx)
            notify(ctx, "签到完成 $ok/${accounts.size}", report.joinToString("\n"))
            Push.maybePushSummary(ctx, report.joinToString("\n"))
            return report
        } finally {
            running.set(false)
        }
    }

    private fun notify(ctx: Context, title: String, text: String) {
        Scheduler.channels(ctx)
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, Scheduler.CH_RESULT)
            .setSmallIcon(R.drawable.ic_app)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(1001, n)
    }
}
