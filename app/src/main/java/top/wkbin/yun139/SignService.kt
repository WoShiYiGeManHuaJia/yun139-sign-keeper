package top.wkbin.yun139

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.os.IBinder

/** 短命前台服务：闹钟/补签触发时拉起，跑完 30 秒内自毁，后台零常驻 */
class SignService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WebRunner.init(this)
        Scheduler.channels(this)
        val runNotif = Notification.Builder(this, Scheduler.CH_RUN)
            .setSmallIcon(R.drawable.ic_app)
            .setContentTitle("移动签到管家")
            .setContentText("正在签到…")
            .setOngoing(true)
            .build()
        startForeground(1000, runNotif)
        val auto = intent?.getBooleanExtra("auto", false) ?: false
        Thread {
            try { RunAll.execute(this, auto) }
            finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }
}
