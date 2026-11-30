package top.wkbin.yun139

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.CountDownTimer
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 群友专属分享版：开屏强制阅读免责声明。
 *
 * 必须停满 [SECONDS] 秒、倒计时归零后「我已阅读并同意」才可点击；
 * 返回键与点击外部均无法关闭。
 *
 * 只在 share flavor 生效（BuildConfig.REQUIRE_ACTIVATION == true）。
 * 自用版调用直接返回 false，行为与改造前完全一致。
 */
object DisclaimerDialog {

    const val SECONDS = 10

    private const val TEXT = """【免责声明 · 请务必逐条阅读】

一、本软件为个人学习与技术研究产物，非任何官方客户端，与云盘服务提供方无隶属、合作或授权关系。

二、软件仅在本机完成签到、查询等操作的自动化，不代理、不中转、不存储您的账号密码、令牌与业务数据；所有凭证保存在手机本地，卸载即清除。

三、您使用的是自己的账号与自己的凭证。因使用本软件导致的账号异常、被风控、被限制登录、奖励未到账、数据异常等后果，由使用者自行承担。

四、云盘服务方可能随时调整接口、协议或风控策略，本软件不保证任何功能长期可用，也不承诺任何签到收益。

五、请勿将本软件用于商业用途、批量代签、转售牟利或任何违反服务条款与法律法规的场景。

六、请勿在非本人设备、公共设备上保存凭证；分享本软件时请自行评估风险。

七、本软件按「现状」提供，作者不对使用过程中的任何直接或间接损失承担责任。

八、一旦您点击下方「我已阅读并同意」并继续使用，即视为您已完整阅读、理解并自愿接受上述全部条款；如不同意，请点击「不同意，退出」。"""

    fun shouldShow(): Boolean = try {
        BuildConfig.REQUIRE_ACTIVATION
    } catch (_: Throwable) {
        false
    }

    /**
     * 弹出强制阅读弹窗（不阻塞）。
     * @return true = 已弹出；false = 无需弹窗（自用版 / 非 Activity）
     */
    private const val SP_NAME = "disclaimer_state"
    private const val SP_KEY = "agreed"

    /** 是否已同意过（同意一次后永不再弹） */
    fun hasAgreed(ctx: Context): Boolean = try {
        ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE).getBoolean(SP_KEY, false)
    } catch (_: Throwable) { false }

    fun ensureRead(ctx: Context): Boolean {
        if (!shouldShow()) return false
        if (ctx !is Activity) return false
        // 已同意过 → 不再打扰（主题切换会 recreate，之前没有这段导致每切一次弹一次）
        if (hasAgreed(ctx)) return false

        var remain = SECONDS
        var unlocked = false

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20), dp(ctx, 16), dp(ctx, 20), dp(ctx, 10))
        }

        val sc = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 380))
        }
        sc.addView(TextView(ctx).apply {
            text = TEXT
            textSize = 12.5f
            setLineSpacing(dp(ctx, 3).toFloat(), 1f)
            setTextColor(Color.parseColor("#334155"))
        })
        root.addView(sc)

        val countTv = TextView(ctx).apply {
            text = "请阅读上方条款（剩余 $remain 秒）"
            textSize = 13f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#B45309"))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 6))
        }
        root.addView(countTv)

        val agreeTv = TextView(ctx).apply {
            text = "我已阅读并同意"
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#94A3B8"))
            setPadding(0, dp(ctx, 12), 0, dp(ctx, 12))
            isEnabled = false
        }
        root.addView(agreeTv)

        val disagreeTv = TextView(ctx).apply {
            text = "不同意，退出"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#64748B"))
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 4))
        }
        root.addView(disagreeTv)

        val dlg = AlertDialog.Builder(ctx)
            .setCancelable(false)
            .setView(root)
            .create()
        dlg.setCanceledOnTouchOutside(false)

        val timer = object : CountDownTimer(SECONDS * 1000L, 1000L) {
            override fun onTick(ms: Long) {
                remain = ((ms + 999) / 1000).toInt()
                countTv.text = "请阅读上方条款（剩余 $remain 秒）"
            }

            override fun onFinish() {
                unlocked = true
                countTv.text = "已阅读完毕，可以确认"
                countTv.setTextColor(Color.parseColor("#12B886"))
                agreeTv.isEnabled = true
                agreeTv.setBackgroundColor(Color.parseColor("#2F6BFF"))
            }
        }

        agreeTv.setOnClickListener {
            if (!unlocked) return@setOnClickListener
            timer.cancel()
            // 记住"已同意"，此后（含主题切换 recreate）不再弹出
            runCatching {
                ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(SP_KEY, true).apply()
            }
            dlg.dismiss()
        }

        disagreeTv.setOnClickListener {
            timer.cancel()
            dlg.dismiss()
            try { ctx.finishAffinity() } catch (_: Throwable) { ctx.finish() }
        }

        dlg.show()
        timer.start()
        return true
    }

    private fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
}
