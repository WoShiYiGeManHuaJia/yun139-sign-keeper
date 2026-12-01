package top.wkbin.yun139

import top.wkbin.yun139.keepalive.KeepAlive

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONObject
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : Activity() {
    private lateinit var headerSub: TextView
    private lateinit var container: LinearLayout
    private lateinit var timeText: TextView
    private lateinit var tab0: ScrollView; private lateinit var tab1: ScrollView; private lateinit var tab2: ScrollView
    private val tabBtns = mutableListOf<TextView>()

    private lateinit var chDing: TextView; private lateinit var chWecom: TextView; private lateinit var chMail: TextView
    private lateinit var urlBox: EditText
    private lateinit var mailBox: LinearLayout
    private lateinit var secretBox: EditText
    private lateinit var chFei: TextView
    private lateinit var logBox: TextView
    private lateinit var annBox: LinearLayout
    private var hidePaste = false
    private lateinit var annText: TextView
    private val pollHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pollTask = object : Runnable {
        override fun run() { refreshLive(); pollHandler.postDelayed(this, 1200) }
    }
    private lateinit var hostBox: EditText; private lateinit var portBox: EditText
    private lateinit var userBox: EditText; private lateinit var passBox: EditText; private lateinit var toBox: EditText
    private lateinit var pushStatus: TextView
    private var curChannel = ""

    private lateinit var tokenBox: EditText; private lateinit var tokenResult: TextView

    var C_PRIMARY = "#2F6BFF"; var C_PRIMARY_DARK = "#1C46CF"
    var C_BG = "#F2F5FB"; var C_TEXT = "#182345"; var C_SUB = "#7787A6"
    var C_OK = "#12B886"; var C_OK_BG = "#E3F8F0"
    var C_ERR = "#F0566B"; var C_ERR_BG = "#FDECEF"
    var C_WARN = "#B9770E"; var C_WARN_BG = "#FFF3E0"
    var C_GRAY_BG = "#EDF1F9"
    var C_BLUE2 = "#5B8DFF"; var C_BEAN = "#F5B73F"; var C_DEEP = "#1658D4"

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()
    private fun round(bg: String, rDp: Float) = GradientDrawable().apply {
        setColor(Color.parseColor(bg)); cornerRadius = rDp * resources.displayMetrics.density
    }
    private fun roundStroke(bg: String, rDp: Float, stroke: String, wDp: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(bg)); cornerRadius = rDp * resources.displayMetrics.density
        setStroke(dp(wDp), Color.parseColor(stroke))
    }

    /** 双色渐变背景 */
    private fun grad(from: String, to: String, rDp: Float) = GradientDrawable().apply {
        colors = intArrayOf(Color.parseColor(from), Color.parseColor(to))
        orientation = GradientDrawable.Orientation.TL_BR; cornerRadius = rDp * resources.displayMetrics.density
    }

    /** 玻璃拟态卡片：白玻璃 66% + 白描边 */
    private fun glassCard(rDp: Float) = GradientDrawable().apply {
        setColor(0xA8FFFFFF.toInt()); cornerRadius = rDp * resources.displayMetrics.density
        setStroke(dp(1), 0xC7FFFFFF.toInt())
    }
    private fun verName() = packageManager.getPackageInfo(packageName, 0).versionName

    private val TOKEN_SPEC = """# 中国移动签到令牌 · 解析规范 v1

## 目标
从「中国移动 App 冷启动时发出的 autoLogin 请求」中提取字段，组装成
签到管家可导入的令牌 JSON。

## 要找的请求（唯一目标）
POST https://client.app.coc.10086.cn/biz-orange/LN/uamonekeylogin/autoLogin
特征：App 强制停止后冷启动的第一批请求；通常【没有 Cookie 头】。
（带 Cookie 头的是会话续期型，也能用，但优先选无 Cookie 的。）

## 需要提取的字段
1. url          请求完整 URL
2. body         请求体原文（一整段 base64 密文，必须逐字节原样，禁止增删空白）
3. x_qen        请求头 x-qen 的值（通常是 2 或 14）
4. xs           请求头 xs 的值
5. ua           请求头 User-Agent 的值
6. content_type 请求头 Content-Type 的值
7. note         备注标签（可选，例如 138****0000）

## 令牌 JSON 模板
{"yun139_token_v1":{"url":"完整URL","body":"base64原文","xs":"...","x_qen":"2","ua":"...","content_type":"...","note":"备注"}}

## 校验要点
- body 必须 base64 可解码且解码后长度为 16 的倍数（AES-CBC 密文）
- 请求体 JSON 里有 xk 字段（72 位十六进制）才有效；xk 由 APP 自行提取
- body 里的 tel 字段是设备残留值，不可信，不要用它当手机号

## 交付
把组装好的 JSON 全文发给用户 → 用户粘贴到「云盘签到管家 → 令牌」页 → 解析并导入。
"""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 分享版：先套用调色板（自用版强制浅色），再做加固自检与开屏强制阅读
        DarkMode.applyPalette(this)
        AntiDebug.log(this)
        // 免责声明改到「激活（输入密码）完成之后」才弹，见 gateActivation() / 激活成功回调
        // Android 13+ 前台服务通知需要 POST_NOTIFICATIONS 运行时权限，否则通知发不出、保活无效
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            try {
                if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2001)
                }
            } catch (_: Throwable) {}
        }
        RunLog.load(this)
        Scheduler.channels(this)
        Scheduler.ensure(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                java.io.File(filesDir, "crash.log").appendText(
                    "==== " + SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date()) + " thread=" + t.name + "\n" +
                        android.util.Log.getStackTraceString(e) + "\n")
            }
            prev?.uncaughtException(t, e)
        }
        buildUi()
        if (BuildConfig.REQUIRE_ACTIVATION) gateActivation()
        handleSend(intent)
        catchup()
        showTab(0)
    }

    /** 分享版激活门控：未激活 = 弹严格弹窗（不可关闭），激活后才显示主界面 */
    private fun gateActivation() {
        val sp = getSharedPreferences("activate_state", MODE_PRIVATE)
        val localOk = sp.getBoolean("activated", false)
        if (localOk) {
            // 本地有记录 → 后台静默校验（不阻塞使用，掉线时下次启动会被拦截）
            Thread { Activate.verifyRemote(this) }.start()
            // 已激活（无需输密码）→ 此处才弹免责声明并开始倒计时；同意过则不再弹
            DisclaimerDialog.ensureRead(this)
            return
        }
        // 首次启动或未激活 → 弹激活弹窗
        showActivationDialog()
    }

    private fun showActivationDialog() {
        val codeBox = EditText(this).apply {
            hint = "请输入激活码"
            gravity = Gravity.CENTER
            textSize = 16f
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isSingleLine = true
        }
        val statusText = TextView(this).apply {
            text = "请输入激活码以启用应用"
            textSize = 13f
            setTextColor(Color.parseColor("#666666"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(codeBox)
            addView(statusText)
        }

        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("🔒 应用激活")
            .setView(layout)
            .setCancelable(false)   // 不可关闭——防绕过
            .setPositiveButton("激活") { _, _ ->
                val code = codeBox.text.toString().trim()
                if (code.isEmpty()) {
                    statusText.text = "⚠ 请输入激活码"
                    showActivationDialog()   // 空码重新弹
                    return@setPositiveButton
                }
                statusText.text = "⏳ 正在验证..."
                codeBox.isEnabled = false
                Thread {
                    val (ok, msg) = Activate.activate(this, code)
                    runOnUiThread {
                        if (ok) {
                            Toast.makeText(this, "✅ $msg", Toast.LENGTH_SHORT).show()
                            refreshHeader()
                            // 密码（激活码）刚输入完成 → 此刻才弹免责声明并开始倒计时
                            DisclaimerDialog.ensureRead(this)
                        } else {
                            Toast.makeText(this, "❌ $msg", Toast.LENGTH_LONG).show()
                            showActivationDialog()   // 失败重新弹
                        }
                    }
                }.start()
            }
            .setNeutralButton("关闭应用") { _, _ -> finishAffinity() }
            .show()
        // 禁止点外部区域关闭
        dlg.setCanceledOnTouchOutside(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent); handleSend(intent)
    }

    override fun onResume() {
        super.onResume(); refresh(); pollHandler.post(pollTask)
        Announce.fetch(this) {
            if (this::annBox.isInitialized && Announce.shouldShow(this)) {
                annText.text = Announce.cached(this)
                annBox.visibility = View.VISIBLE
            }
        }
    }
    override fun onPause() { pollHandler.removeCallbacks(pollTask); super.onPause() }

    private fun refreshHeader() {
        if (!this::headerSub.isInitialized) return
        val accs = Store.load(this)
        val next = Scheduler.nextRunMillis(this) ?: 0L
        val nx = if (next > 0) SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai") }.format(Date(next)) else "未设定"
        val c = SettingsStore.load(this)
        headerSub.text = "下次自动签到  $nx（每日 %02d:%02d）\n账号 ${accs.size} 个".format(c.signHour, c.signMinute) +
            (if (RunAll.isRunning()) " · 正在签到…" else "")
    }

    private fun refreshLive() {
        refreshHeader()
        if (this::logBox.isInitialized) {
            logBox.text = RunLog.text()
            // 跟随最新日志：scrollTo(0, textHeight-viewHeight) 才是滚到文字底部
            // scrollTo(0, textHeight) 会滚到文字下方的空白区 = 全黑！
            logBox.post {
                val layout = logBox.layout ?: return@post
                val textBottom = layout.getLineTop(layout.getLineCount())
                val scrollY = Math.max(0, textBottom - logBox.height)
                logBox.scrollTo(0, scrollY)
            }
        }
    }

    private fun refresh() {
        refreshHeader()
        val accs = Store.load(this)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai") }.format(Date())
        container.removeAllViews()
        for (acc in accs) container.addView(accountCard(acc, today))
        if (accs.isEmpty()) container.addView(TextView(this).apply {
            text = "还没有账号。\n\n获取方式：把移动 App 冷启动抓到的包发给 AI 助手，\n按「令牌」页的规范产出令牌，在令牌页导入。"
            textSize = 12f; setTextColor(Color.parseColor(C_SUB)); setPadding(dp(6), dp(10), dp(6), dp(10))
        })
    }

    private fun emojiOf(acc: Account): String = when {
        acc.phone.isEmpty() -> "❓"
        acc.signedToday(SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai") }.format(Date())) -> "✅"
        acc.lastError.isNotEmpty() -> "⚠️"
        acc.day.isNotEmpty() -> "⏳"
        else -> "·"
    }

    /** 设计稿四色渐变头像（蓝/绿/橙/紫轮换） */
    private val AV_GRADS = listOf("#2F6BFF" to "#5B8DFF", "#12B886" to "#3AD9A8", "#F5A623" to "#FFD166", "#8B5CF6" to "#C084FC")
    private fun avatar(acc: Account): TextView {
        val letter = (acc.label.ifEmpty { acc.phone.ifEmpty { "CM" } }).trim().take(1).uppercase().ifEmpty { "·" }
        val idx = ((acc.bodyKey.hashCode() % AV_GRADS.size) + AV_GRADS.size) % AV_GRADS.size
        val (from, to) = AV_GRADS[idx]
        val gd = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            colors = intArrayOf(Color.parseColor(from), Color.parseColor(to))
            orientation = GradientDrawable.Orientation.TL_BR
        }
        return TextView(this).apply {
            text = letter; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; background = gd
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { gravity = Gravity.CENTER_VERTICAL }
        }
    }

    private fun statusChip(acc: Account, today: String): TextView {
        val (txt, fg, bg) = when {
            acc.phone.isEmpty() -> Triple("待识别", "#5A6B7F", C_GRAY_BG)
            acc.signedToday(today) -> Triple("今日已签", C_OK, C_OK_BG)
            acc.lastError.isNotEmpty() -> Triple("失败", C_ERR, C_ERR_BG)
            acc.day.isNotEmpty() -> Triple("未签", C_WARN, C_WARN_BG)
            else -> Triple("未运行", C_SUB, C_GRAY_BG)
        }
        return TextView(this).apply {
            text = txt; textSize = 11f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(fg)); background = round(bg, 20f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
    }

    private fun accountCard(acc: Account, today: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(22f)
            elevation = 2f * resources.displayMetrics.density
            setPadding(dp(16), dp(13), dp(16), dp(13))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(avatar(acc))
        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) }
        }
        nameCol.addView(TextView(this).apply {
            text = if (acc.label.isNotEmpty()) acc.label else acc.mask()
            textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor(C_TEXT))
        })
        nameCol.addView(TextView(this).apply {
            textSize = 11f; setTextColor(Color.parseColor(C_SUB))
            text = (if (acc.label.isNotEmpty()) acc.mask() + " · " else "") + acc.prov + "/" + acc.city +
                (if (acc.accumulate >= 0) " · 已签" + acc.accumulate + "天" else "") +
                " · 上次 " +
                (if (acc.lastRun > 0) SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(acc.lastRun)) else "未运行")
        })
        row.addView(nameCol)
        row.addView(statusChip(acc, today))
        card.addView(row)
        if (acc.lastError.isNotEmpty()) card.addView(TextView(this).apply {
            text = "最近失败: ${acc.lastError}"; textSize = 12f
            setTextColor(Color.parseColor(C_ERR)); setPadding(0, dp(6), 0, 0)
        })
        if (acc.prizes.isNotEmpty()) card.addView(TextView(this).apply {
            text = "🎁 ${acc.prizes.first()}"; textSize = 12f
            setTextColor(Color.parseColor(C_OK)); setPadding(0, dp(4), 0, 0)
        })
        val expandBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        card.setOnClickListener {
            if (expandBox.visibility == View.VISIBLE) {
                expandBox.visibility = View.GONE
            } else {
                expandBox.visibility = View.VISIBLE
                expandBox.removeAllViews()
                expandBox.addView(TextView(this).apply {
                    text = "⏳ 加载中…"; textSize = 12f; setTextColor(Color.parseColor(C_SUB))
                    gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(10))
                })
                Thread {
                    val done = java.util.concurrent.atomic.AtomicBoolean(false)
                    val ui = Thread {
                        // UI 侧硬超时：底层慢链路（WebView 换 jwt 最坏数分钟）无论卡多久，25 秒后必出结果
                        var waited = 0
                        while (!done.get() && waited < 25000) { Thread.sleep(250); waited += 250 }
                        if (!done.get()) runOnUiThread {
                            expandBox.removeAllViews()
                            expandBox.addView(TextView(this@MainActivity).apply {
                                text = "⚠️ 查询超时（凭证可能已过期，点卡片重试）"; textSize = 12f
                                setTextColor(Color.parseColor(C_ERR)); gravity = Gravity.CENTER
                                setPadding(0, dp(10), 0, dp(10))
                            })
                        }
                    }.apply { isDaemon = true; start() }
                    // 空间与豆子并行：空间是纯 HTTP（秒回），豆子可能要走 WebView 换 jwt（慢）
                    val spaceBox = java.util.concurrent.atomic.AtomicReference<Engine.CloudSpace?>(null)
                    val beanBox = java.util.concurrent.atomic.AtomicInteger(-1)
                    val tSpace = Thread { spaceBox.set(try { Engine.queryCloudSpace(acc) } catch (_: Exception) { null }) }
                    val tBean = Thread { beanBox.set(try { Engine.queryCloudNum(acc) } catch (_: Exception) { -1 }) }
                    tSpace.start(); tBean.start()
                    // 空间先回就先渲染，不等豆子
                    var rendered = false
                    while (!rendered && !done.get()) {
                        if (spaceBox.get() != null) { rendered = true; break }
                        Thread.sleep(120)
                    }
                    val space = spaceBox.get()
                    val beans = beanBox.get()
                    done.set(true)
                    if (beans >= 0 || space != null) Store.save(this@MainActivity, Store.load(this@MainActivity).map { if (it.phone == acc.phone) acc else it })
                    runOnUiThread {
                        expandBox.removeAllViews()
                        expandBox.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            background = round(C_GRAY_BG, 12f)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            fun infoLine(icon: String, label: String, value: String) {
                                addView(LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    addView(TextView(this@MainActivity).apply {
                                        text = "$icon $label"; textSize = 13f; setTextColor(Color.parseColor(C_SUB))
                                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                    })
                                    addView(TextView(this@MainActivity).apply {
                                        text = value; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
                                        setTextColor(Color.parseColor(C_TEXT))
                                    })
                                })
                            }
                            infoLine("🫘", "云朵豆", if (beans >= 0) "$beans" else "查询失败")
                            infoLine("💾", "云盘空间", if (space != null) "${space.used} / ${space.total}" else "查询失败")
                        })
                    }
                }.start()
            }
        }
        card.setOnLongClickListener {
            val opts = arrayOf("✏️ 重命名", "🗑 删除账号")
            AlertDialog.Builder(this@MainActivity).setTitle(acc.mask())
                .setItems(opts) { _, w ->
                    if (w == 0) {
                        val box = EditText(this@MainActivity).apply {
                            hint = "备注名（如：妈妈的号 / 1号）"; setText(acc.label)
                        }
                        AlertDialog.Builder(this@MainActivity).setTitle("重命名").setView(box)
                            .setPositiveButton("保存") { _, _ ->
                                Store.rename(this@MainActivity, acc, box.text.toString().trim()); refresh()
                            }
                            .setNegativeButton("取消", null).create().rounded().show()
                    } else {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("删除 ${acc.mask()}？")
                            .setMessage("凭证将从本机移除（不影响手机号本身）")
                            .setPositiveButton("删除") { _, _ -> Store.remove(this@MainActivity, acc); refresh() }
                            .setNegativeButton("取消", null).create().rounded().show()
                    }
                }.create().rounded().show()
            true
        }
        card.addView(expandBox)
        return card
    }

    private fun mainButton(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
        gravity = Gravity.CENTER; background = grad(C_PRIMARY, C_DEEP, 999f)
        setPadding(0, dp(15), 0, dp(15))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        setOnClickListener { onClick() }
    }

    private fun ghostFull(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label; textSize = 13f; gravity = Gravity.CENTER
        setTextColor(Color.parseColor(C_DEEP))
        background = roundStroke("#FFFFFF", 999f, "#D5DEFF", 1)
        setPadding(0, dp(13), 0, dp(13))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        setOnClickListener { onClick() }
    }

    private fun ghost(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text; textSize = 14f; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor(C_PRIMARY)); gravity = Gravity.CENTER
        background = roundStroke("#FFFFFF", 14f, C_PRIMARY, 1)
        setPadding(0, dp(12), 0, dp(12))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) }
        setOnClickListener { onClick() }
    }

    private fun input(hint: String, isPass: Boolean = false): EditText = EditText(this).apply {
        this.hint = hint; textSize = 13f
        if (isPass) transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        background = roundStroke("#FFFFFF", 10f, "#D7DEE9", 1)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    private fun fieldLabel(s: String): TextView = TextView(this).apply {
        text = s; textSize = 12f; setTextColor(Color.parseColor(C_SUB)); setPadding(0, dp(10), 0, dp(2))
    }

    private fun buildUi() {
        val pad = dp(16)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = grad(C_BLUE2, C_BG, 0f) }
        window.statusBarColor = Color.parseColor(C_BLUE2)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ═══ Tab 0：签到 ═══
        val s0 = ScrollView(this).apply { background = grad(C_BLUE2, C_BG, 0f) }
        val c0 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, dp(24)) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = grad(C_PRIMARY, C_BLUE2, 22f)
            setPadding(dp(20), dp(18), dp(20), dp(18))
            addView(TextView(this@MainActivity).apply {
                text = "☁️ 云盘签到管家"; textSize = 22f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            })
            headerSub = TextView(this@MainActivity).apply {
                textSize = 12f; setTextColor(0xCCFFFFFF.toInt()); setPadding(0, dp(6), 0, dp(4))
            }
            addView(headerSub)
            // pills 行：账号数 / 每日签到 / 气泡豆补领
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                val pill = { txt: String ->
                    TextView(this@MainActivity).apply {
                        this.text = txt; textSize = 10f; setTextColor(Color.WHITE)
                        background = roundStroke("#00000000", 999f, "#FFFFFF", 1)
                        setPadding(dp(10), dp(3), dp(10), dp(3))
                    }
                }
                addView(pill("⏰ 每日 2 次签到"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
                addView(pill("✅ 气泡豆自动补领"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            })
        }
        c0.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })
        annBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(18f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        annText = TextView(this).apply {
            textSize = 12f; setTextColor(Color.parseColor("#8D6E00"))
        }
        annBox.addView(annText)
        annBox.addView(ghostFull("已知悉，收起本条公告") {
            Announce.dismiss(this)
            annBox.visibility = View.GONE
        })
        c0.addView(annBox)
        c0.addView(mainButton("🔔 立即签到") {
            val dlg = android.app.AlertDialog.Builder(this).setTitle("🔔 签到进行中").setMessage("正在连接云盘…\n已用时 0 秒").setCancelable(false).create()
            dlg.rounded()
            dlg.show()
            val t0 = System.currentTimeMillis()
            val h2 = android.os.Handler(android.os.Looper.getMainLooper())
            val poll = object : Runnable {
                override fun run() {
                    val el = (System.currentTimeMillis() - t0) / 1000
                    val last = RunLog.text().trim().lineSequence().lastOrNull { it.isNotBlank() } ?: ""
                    dlg.setMessage((if (el < 2) "正在连接云盘…" else last.take(220)) + "\n⏱ 已用时 " + el + " 秒")
                    if ((!RunAll.isRunning() && el > 3) || last.contains("本轮签到完成") || el > 300) {
                        dlg.dismiss(); refreshHeader()
                    } else h2.postDelayed(this, 1000)
                }
            }
            h2.postDelayed(poll, 800)
            if (Store.load(this).isEmpty()) Toast.makeText(this, "先在「令牌」页导入一个账号", Toast.LENGTH_LONG).show()
            else if (!Scheduler.startRun(this, auto = false)) Toast.makeText(this, "启动失败", Toast.LENGTH_SHORT).show()
        })
        c0.addView(mainButton("🛒 云朵商城（商品/价格/库存/我的豆数）") { exchangeDialog() })
        c0.addView(mainButton("📱 短信登录新号（推荐）") { smsLoginDialog() })
        timeText = TextView(this).apply {
            textSize = 14f; setTextColor(Color.parseColor(C_TEXT)); gravity = Gravity.CENTER
            background = round("#FFFFFF", 14f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            setOnClickListener { showTimeDialog() }
        }
        c0.addView(timeText)
        c0.addView(TextView(this).apply {
            text = "我的账号"; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(C_TEXT)); setPadding(dp(4), dp(16), 0, dp(8))
        })
        container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c0.addView(container)
        c0.addView(TextView(this).apply {
            textSize = 11f; setTextColor(Color.parseColor(C_SUB)); setPadding(dp(4), dp(8), 0, 0)
            text = "新号获取：「令牌」页 → 🧰 抓令牌工具页 → 复制书签 → 系统浏览器登录云盘后点书签 → 复制令牌回来粘贴导入（也可直接粘贴 Cookie 解析）。"
        })
        tab0 = s0
        c0.addView(fieldLabel("📋 运行日志（实时刷新）"))
        c0.addView(TextView(this).apply {
            text = "🧹 清空日志"; textSize = 12f; setTextColor(Color.parseColor("#1B66D0"))
            setPadding(dp(4), dp(2), dp(4), dp(8))
            setOnClickListener {
                RunLog.clear(); RunLog.save(this@MainActivity)
                if (this@MainActivity::logBox.isInitialized) logBox.text = RunLog.text()
                Toast.makeText(this@MainActivity, "日志已清空", Toast.LENGTH_SHORT).show()
            }
        })
        logBox = TextView(this).apply {
            textSize = 10f; setTextColor(Color.parseColor("#9FD8FF"))
            background = round("#10233B", 12f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            // 固定高度 + 触摸滚动：日志再长也不撑爆页面
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230))
            movementMethod = android.text.method.ScrollingMovementMethod()
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
        }
        c0.addView(logBox)
        c0.addView(ghostFull("🛡 一键后台保活（电池优化白名单）") {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })
        c0.addView(ghostFull("⚡ 启用后台保活（Shizuku 白名单 + 前台服务）") {
            if (!KeepAlive.isAvailable()) {
                val diag = KeepAlive.diagnose()
                val req = KeepAlive.requestPermissionVerbose(1001)
                AlertDialog.Builder(this)
                    .setTitle("🔍 Shizuku 诊断")
                    .setMessage(diag + "\n\n5. 授权请求: " + req +
                        "\n\n若 pingBinder=false：请确认 Shizuku 显示「正在运行」；" +
                        "若仍失败，请到 Shizuku → 授权应用 里手动找本应用。")
                    .setPositiveButton("好") { _, _ -> }
                    .show()
                return@ghostFull
            }
            Thread {
                val r = KeepAlive.apply(packageName)
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle(if (r.allOk) "✅ 后台保活已启用" else "⚠️ 保活部分未生效")
                        .setMessage(r.summary() + "\n\n前台服务通知会常驻通知栏（可滑动关闭）。" +
                            "\n厂商后台冻结无通用 API，若仍被杀请到 设置→电池→白名单 手动放行。")
                        .setPositiveButton("确定") { _, _ ->
                            if (r.allOk) {
                                KeepAlive.startService(applicationContext)
                                Toast.makeText(this, "🔄 前台保活服务已启动", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .setNeutralButton("核验", null)
                        .setNegativeButton("关闭保活", null)
                        .show()
                    RunLog.add("⚡ 保活：${if (r.allOk) "已生效" else r.failed.joinToString { it.key + ":" + it.detail.take(40) }}")
                }
            }.start()
        })
        if (BuildConfig.REQUIRE_ACTIVATION) {
            c0.addView(ghostFull("♿ 启用无障碍保活（免 Shizuku，需手动授权）") {
                if (A11yKeepAliveService.isRunning(this)) {
                    Toast.makeText(this, "♿ 无障碍保活已在运行\n如需关闭：设置 → 无障碍 → 停用本应用", Toast.LENGTH_LONG).show()
                } else if (A11yKeepAliveService.openSettings(this)) {
                    Toast.makeText(this, "请在列表中找到「云盘签到管家-群友专属」并开启，开启后返回本页", Toast.LENGTH_LONG).show()
                    RunLog.add("♿ 已跳转无障碍设置，等待用户开启")
                } else {
                    Toast.makeText(this, "打开无障碍设置失败，请手动进入 设置→无障碍", Toast.LENGTH_LONG).show()
                }
            })
            c0.addView(ghostFull("🌙 主题：${DarkMode.label(this)}（点按切换）") {
                val next = when (DarkMode.mode(this)) {
                    DarkMode.MODE_SYSTEM -> DarkMode.MODE_DARK
                    DarkMode.MODE_DARK -> DarkMode.MODE_LIGHT
                    else -> DarkMode.MODE_SYSTEM
                }
                DarkMode.setMode(this, next)
                Toast.makeText(this, "已切换为 ${DarkMode.label(this)}", Toast.LENGTH_SHORT).show()
                RunLog.add("🌙 主题切换为 ${DarkMode.mode(this)}")
                recreate()
            })
        }
        s0.addView(c0); content.addView(s0)

        // ═══ Tab 1：推送 ═══
        val s1 = ScrollView(this).apply { background = grad(C_BLUE2, C_BG, 0f) }
        val c1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, dp(24)) }
        c1.addView(TextView(this).apply {
            text = "结果推送"; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor(C_TEXT))
        })
        c1.addView(TextView(this).apply {
            text = "每次自动/手动签到完成后，把战报推送到你选的平台。"; textSize = 12f
            setTextColor(Color.parseColor(C_SUB)); setPadding(0, dp(4), 0, dp(12))
        })
        c1.addView(fieldLabel("选择推送渠道（17 个）"))
        val chipWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val fieldWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val statusTv = TextView(this).apply {
            textSize = 12f; setPadding(dp(4), dp(12), dp(4), 0); setTextColor(Color.parseColor(C_SUB))
        }
        val tipTv = TextView(this).apply {
            textSize = 11f; setTextColor(Color.parseColor(C_SUB)); setPadding(dp(4), dp(12), dp(4), 0)
        }
        val fieldBoxes = mutableMapOf<String, EditText>()
        val chipMap = mutableMapOf<String, TextView>()

        fun paintChips() {
            for ((id, v) in chipMap) {
                val on = id == curChannel
                v.background = round(if (on) C_PRIMARY else "#FFFFFF", 12f)
                v.setTextColor(Color.parseColor(if (on) "#FFFFFF" else C_TEXT))
            }
        }

        fun renderFields() {
            fieldWrap.removeAllViews(); fieldBoxes.clear()
            val sp = PushChannels.specOf(curChannel)
            if (sp == null) return
            for (fd in sp.fields) {
                fieldWrap.addView(fieldLabel(fd.label + if (fd.required) " *" else ""))
                val saved = PushChannels.field(this, sp.id, fd.key)
                if (fd.kind == PushChannels.Kind.CHOICE) {
                    val rowC = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    var cur = saved.ifBlank { fd.options.firstOrNull() ?: "" }
                    val btns = mutableMapOf<String, TextView>()
                    for (opt in fd.options) {
                        val b = TextView(this).apply {
                            text = if (opt == "group") "群聊" else "私聊"
                            textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(9), 0, dp(9))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                            setOnClickListener {
                                cur = opt
                                for ((k, v) in btns) {
                                    val on = k == opt
                                    v.background = round(if (on) C_PRIMARY else "#FFFFFF", 12f)
                                    v.setTextColor(Color.parseColor(if (on) "#FFFFFF" else C_TEXT))
                                }
                                PushChannels.saveField(this@MainActivity, sp.id, fd.key, opt)
                            }
                        }
                        val on = opt == cur
                        b.background = round(if (on) C_PRIMARY else "#FFFFFF", 12f)
                        b.setTextColor(Color.parseColor(if (on) "#FFFFFF" else C_TEXT))
                        btns[opt] = b; rowC.addView(b)
                    }
                    fieldWrap.addView(rowC)
                } else {
                    val box = EditText(this).apply {
                        hint = if (saved.isNotBlank()) "已保存（留空＝继续用已存值）" else fd.hint
                        setSingleLine(true); textSize = 12f
                        setText("")
                        if (fd.kind == PushChannels.Kind.PASSWORD) {
                            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                        }
                        setTextColor(Color.parseColor(C_TEXT))
                        setBackground(round("#FFFFFF", 12f)); setPadding(dp(10), dp(8), dp(10), dp(8))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
                    }
                    fieldBoxes[fd.key] = box
                    fieldWrap.addView(box)
                }
            }
            tipTv.text = "💡 " + sp.tip
            val ready = PushChannels.configured(this, sp.id)
            statusTv.text = if (ready) "✓ 已配置（可以直接点发送测试）" else "尚未配置完整"
            statusTv.setTextColor(Color.parseColor(if (ready) C_OK else C_SUB))
        }

        // 三列 chips，点一个切一个
        var rowChip: LinearLayout? = null
        for ((i, sp) in PushChannels.SPECS.withIndex()) {
            if (i % 3 == 0) {
                rowChip = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
                }
                chipWrap.addView(rowChip)
            }
            val tv = TextView(this).apply {
                text = sp.emoji + " " + sp.name
                textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(9), 0, dp(9))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                setOnClickListener { curChannel = sp.id; paintChips(); renderFields() }
            }
            chipMap[sp.id] = tv
            rowChip?.addView(tv)
        }
        c1.addView(chipWrap)
        c1.addView(fieldWrap)

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0) }
        btnRow.addView(ghost("💾 保存配置") {
            val sp = PushChannels.specOf(curChannel)
            if (sp == null) {
                Toast.makeText(this@MainActivity, "先选一个渠道", Toast.LENGTH_SHORT).show()
            } else {
                // 只写非空项：输入框保存后即清空，空值不能把已存配置冲掉
                for ((k, box) in fieldBoxes) {
                    val v = box.text.toString().trim()
                    if (v.isNotEmpty()) PushChannels.saveField(this@MainActivity, sp.id, k, v)
                }
                PushChannels.setChannel(this@MainActivity, sp.id)
                // 保存后立刻清空，避免凭证留在界面上
                renderFields()
                val ready = PushChannels.configured(this, sp.id)
                statusTv.text = if (ready) "✓ 已保存并清空输入框（${sp.name}，测试将用已存配置）"
                                else "已保存，但必填项还缺"
                statusTv.setTextColor(Color.parseColor(if (ready) C_OK else C_ERR))
                Toast.makeText(this@MainActivity, "已保存", Toast.LENGTH_SHORT).show()
            }
        })
        btnRow.addView(ghost("📤 发送测试") {
            statusTv.text = "正在测试…"; statusTv.setTextColor(Color.parseColor(C_SUB))
            Thread {
                val r = try { PushChannels.test(this) } catch (e: Exception) { "❌ ${e.message}" }
                runOnUiThread {
                    statusTv.text = r
                    statusTv.setTextColor(Color.parseColor(if (r.startsWith("❌")) C_ERR else C_OK))
                }
            }.start()
        })
        c1.addView(btnRow)
        c1.addView(statusTv)
        c1.addView(tipTv)

        curChannel = PushChannels.channel(this)
        if (PushChannels.specOf(curChannel) == null) curChannel = PushChannels.SPECS.first().id
        paintChips()
        renderFields()

        // ═══ 领豆通道（deviceId）═══
        // 只显示「是否可用」，绝不把值摆出来：这值等于身份凭证，露出来对用户没有任何好处。
        c1.addView(TextView(this).apply {
            text = "领豆通道"; textSize = 14f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(C_TEXT)); setPadding(dp(4), dp(22), dp(4), dp(4))
        })
        val chStatus = TextView(this).apply {
            textSize = 11f; setTextColor(Color.parseColor(C_SUB)); setPadding(dp(4), 0, dp(4), dp(6))
            text = if (Engine.hasBuiltInDeviceId())
                "已内置可用通道（${Engine.deviceIdPoolSize()} 组，失效自动切换），正常无需任何设置。\n" +
                "只有日志出现「池内全部失效」时才需要补一个：留着备用，平时不用管。"
            else
                "本包未内置通道（开源仓库版）。如果日志出现「deviceId 校验失败」，点下面「补充备用通道」粘一个即可。"
        }
        c1.addView(chStatus)
        val smidBox = EditText(this).apply {
            hint = "备用通道（留空即用内置）"
            setSingleLine(true); textSize = 11f
            setTextColor(Color.parseColor(C_TEXT))
            setBackground(round("#FFFFFF", 12f)); setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = android.view.View.GONE
        }
        c1.addView(smidBox)
        val toggleLink = TextView(this).apply {
            text = "补充备用通道 ›"; textSize = 11f; setTextColor(Color.parseColor(C_PRIMARY))
            setPadding(dp(4), dp(8), dp(4), 0)
            setOnClickListener {
                if (smidBox.visibility == android.view.View.GONE) {
                    smidBox.visibility = android.view.View.VISIBLE
                    text = "收起 ˄"
                } else {
                    smidBox.visibility = android.view.View.GONE
                    text = "补充备用通道 ›"
                }
            }
        }
        c1.addView(toggleLink)
        c1.addView(TextView(this).apply {
            text = "保存备用通道"; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = grad(C_PRIMARY, "#5B91FF", 14f)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            setOnClickListener {
                val v = smidBox.text.toString().trim()
                if (v.isBlank()) { Toast.makeText(this@MainActivity, "没填内容", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                getSharedPreferences("cmcc_dev", MODE_PRIVATE).edit().putString("smid", v).apply()
                Engine.setDeviceId(v)
                smidBox.setText("")
                smidBox.visibility = android.view.View.GONE
                toggleLink.text = "补充备用通道 ›"
                chStatus.text = "已启用你补充的备用通道。\n想回到内置通道：清空后再保存一次即可。"
                RunLog.add("⚙ 领豆通道已切换为用户指定值（${v.length} 字符）")
                Toast.makeText(this@MainActivity, "✅ 已保存", Toast.LENGTH_SHORT).show()
            }
        })
        tab1 = s1
        s1.addView(c1); content.addView(s1)

        // ═══ Tab 2：令牌 ═══
        val s2 = ScrollView(this).apply { background = grad(C_BLUE2, C_BG, 0f) }
        val c2 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, dp(24)) }
        c2.addView(TextView(this).apply {
            text = "令牌导入"; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor(C_TEXT))
        })
        c2.addView(TextView(this).apply {
            textSize = 12f; setTextColor(Color.parseColor(C_SUB)); setPadding(0, dp(6), 0, dp(10))
            text = "把抓到的包发给 AI 助手（或按解析指南自行处理），得到一行令牌 JSON，粘贴到这里即可。"
        })
        c2.addView(ghostFull("🧰 抓令牌工具页（书签生成 / Cookie 粘贴解析）") {
            startActivity(android.content.Intent(this, GrabActivity::class.java))
        })
        c2.addView(fieldLabel("粘贴令牌（JSON / 裸令牌 / Cookie 均可）"))
        tokenBox = EditText(this).apply {
            hint = "支持：令牌 JSON、书签复制的裸令牌、Basic xxx、Cookie 文本"
            textSize = 12f; minLines = 5; gravity = Gravity.TOP
            background = roundStroke("#FFFFFF", 10f, "#D7DEE9", 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        c2.addView(tokenBox)
        val tRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        tRow.addView(ghost("📋 剪贴板") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
            tokenBox.setText(t); Toast.makeText(this@MainActivity, "已粘贴", Toast.LENGTH_SHORT).show()
        })
        tRow.addView(ghost("📁 从文件导入") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 41)
        })
        c2.addView(tRow)
        c2.addView(ghostFull("🗑 一键清空输入框") {
            tokenBox.setText("")
            tokenResult.text = "已清空，粘贴新令牌后点「解析并导入」"
        })
        c2.addView(mainButton("🔓 解析并导入") {
            val text = tokenBox.text.toString()
            if (text.isBlank()) { Toast.makeText(this@MainActivity, "先粘贴令牌", Toast.LENGTH_SHORT).show(); return@mainButton }
            val (acc, msg) = parseToken(text)
            if (acc == null) { tokenResult.text = "❌ $msg"; tokenResult.setTextColor(Color.parseColor(C_ERR)) }
            else {
                Store.upsert(this@MainActivity, acc)
                tokenResult.text = "$msg ✓ 已入库（账号 ${Store.load(this@MainActivity).size} 个）"
                tokenBox.setText("")
                tokenResult.setTextColor(Color.parseColor(C_OK))
                Toast.makeText(this@MainActivity, "导入成功，回到「签到」页立即签到", Toast.LENGTH_LONG).show()
            }
        })
        tokenResult = TextView(this).apply { textSize = 12f; setPadding(dp(4), dp(10), dp(4), 0) }
        c2.addView(tokenResult)
        tab2 = s2
        s2.addView(c2); content.addView(s2)

        // ═══ 底部导航（设计稿 .tabbar：半透明白 + 选中蓝渐变胶囊）═══
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = glassCard(0f)
            setPadding(dp(14), dp(9), dp(14), dp(14))
        }
        fun tabBtn(label: String, idx: Int): TextView = TextView(this).apply {
            text = label; textSize = 11f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, dp(11), 0, dp(11))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6); marginEnd = dp(6) }
            setOnClickListener { showTab(idx) }
        }
        bar.addView(tabBtn("🕐 签到托管", 0)); bar.addView(tabBtn("🔔 结果推送", 1)); bar.addView(tabBtn("🔑 令牌导入", 2))
        tabBtns.clear()
        for (i in 0 until bar.childCount) tabBtns.add(bar.getChildAt(i) as TextView)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        curChannel = PushChannels.channel(this)
        updateTimeText()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            val bn = TextView(this).apply {
                text = "⚠️ 建议关闭电池优化，防止后台定时被杀（点此去设置）"
                textSize = 12f; setTextColor(Color.parseColor(C_WARN))
                background = round(C_WARN_BG, 12f); setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
            c0.addView(bn, 1)
        }
    }

    private fun showTab(i: Int) {
        tab0.visibility = if (i == 0) View.VISIBLE else View.GONE
        tab1.visibility = if (i == 1) View.VISIBLE else View.GONE
        tab2.visibility = if (i == 2) View.VISIBLE else View.GONE
        for (b in tabBtns) {
            b.background = null
            b.setTextColor(Color.parseColor("#8B99B5"))
            b.setTypeface(b.typeface, Typeface.NORMAL)
        }
        if (i < tabBtns.size) {
            tabBtns[i].background = grad(C_PRIMARY, "#5B91FF", 18f)
            tabBtns[i].setTextColor(Color.WHITE)
            tabBtns[i].setTypeface(tabBtns[i].typeface, Typeface.BOLD)
        }
        if (i == 0) refresh()
    }

    private fun updateTimeText() {
        val c = SettingsStore.load(this)
        val times = c.signTimes.sorted()
        timeText.text = "⏰ 每日自动签到 %d 次：%s\n点这里添加 / 修改 / 删除时间点".format(times.size, times.joinToString("、"))
    }

    /** 签到时间点管理弹窗：列表点击=修改，长按=删除，底部按钮=新增（保底最少 2 个） */
    private fun showTimeDialog() {
        val cfg = SettingsStore.load(this)
        val times = cfg.signTimes.sorted().toMutableList()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }

        fun refreshList() {
            container.removeAllViews()
            times.sort()
            times.forEachIndexed { idx, t ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(2), dp(4), dp(2))
                }
                row.addView(TextView(this).apply {
                    text = "⏰ $t"; textSize = 16f
                    setTextColor(Color.parseColor(C_TEXT))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        val (h, m) = t.split(":").map { it.toInt() }
                        TimePickerDialog(this@MainActivity, { _, nh, nm ->
                            val newT = "%02d:%02d".format(nh, nm)
                            times[idx] = newT
                            refreshList()
                        }, h, m, true).show()
                    }
                    setOnLongClickListener {
                        if (times.size <= 2) {
                            Toast.makeText(this@MainActivity, "保底最少 2 次签到", Toast.LENGTH_SHORT).show()
                            true
                        } else {
                            times.removeAt(idx); refreshList(); true
                        }
                    }
                })
                row.addView(TextView(this).apply {
                    text = "✕"; textSize = 16f; gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#E05555"))
                    setPadding(dp(14), dp(6), dp(4), dp(6))
                    setOnClickListener {
                        if (times.size <= 2) {
                            Toast.makeText(this@MainActivity, "保底最少 2 次签到", Toast.LENGTH_SHORT).show()
                        } else {
                            times.removeAt(idx); refreshList()
                        }
                    }
                })
                container.addView(row)
            }
            // 新增按钮
            container.addView(mainButton("＋ 添加时间点") {
                TimePickerDialog(this@MainActivity, { _, h, m ->
                    val t = "%02d:%02d".format(h, m)
                    if (t in times) {
                        Toast.makeText(this@MainActivity, "该时间点已存在", Toast.LENGTH_SHORT).show()
                    } else {
                        times.add(t); refreshList()
                    }
                }, 21, 0, true).show()
            })
        }
        refreshList()

        android.app.AlertDialog.Builder(this)
            .setTitle("每日自动签到时间")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                if (times.size < 2) {
                    Toast.makeText(this, "保底最少 2 次签到，已自动补充", Toast.LENGTH_SHORT).show()
                    if (times.size == 1 && times[0] != "21:00") times.add("21:00")
                    else if (times.size == 1) times.add("09:00")
                }
                cfg.signTimes = times.distinct().sorted().toMutableList()
                cfg.signHour = cfg.signTimes[0].split(":")[0].toInt()
                cfg.signMinute = cfg.signTimes[0].split(":")[1].toInt()
                SettingsStore.save(this, cfg)
                Scheduler.ensure(this)
                updateTimeText()
                Toast.makeText(this, "已保存 %d 个签到时间点".format(times.size), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun parseToken(text: String): Pair<Account?, String> {
        val P = Regex("(?:pc|app|h5|android|ios|web|wap|pad|win|mac):1\\d{10}:[A-Za-z0-9|._\\-]+")
        // ① JSON 路径：{"yun139_token_v1":{...}} 或任何含 authorization 的 JSON
        val st = text.indexOf('{')
        if (st >= 0) {
            val j = runCatching { JSONObject(text.substring(st, text.lastIndexOf('}') + 1).ifEmpty { text.substring(st) }) }.getOrNull()
            if (j != null) {
                val inner = j.optJSONObject("yun139_token_v1") ?: j
                val authz = inner.optString("authorization", "").trim()
                if (authz.startsWith("Basic ") && authz.length >= 30) {
                    return finishAcc(authz, inner.optString("device_id", ""), inner.optString("note", ""))
                }
            }
        }
        // ② 自由文本路径：书签复制的裸 base64 令牌 / "Basic xxx" / 粘贴的 Cookie 文本
        val cands = linkedSetOf<String>()
        val t0 = text.trim()
        cands.add(t0)
        runCatching { android.net.Uri.decode(t0) }.getOrNull()?.let { if (it.isNotEmpty()) cands.add(it) }
        val blockRe = Regex("[A-Za-z0-9+/=_\\-]{40,}")
        for (t in cands.toList()) blockRe.findAll(t).forEach { cands.add(it.value) }
        for (c in cands) {
            val hits = mutableListOf<String>()
            P.findAll(c).forEach { hits.add(it.value) } // 明文直接命中（粘贴的是解码后令牌/诊断文本）
            val b64 = c.removePrefix("Basic ").trim()
            if (b64.length >= 20) {
                val core = b64.trimEnd('=')
                val pad = core + "=".repeat((4 - core.length % 4) % 4)
                val dec = runCatching { String(java.util.Base64.getDecoder().decode(pad)) }.getOrNull()
                    ?: runCatching { String(java.util.Base64.getUrlDecoder().decode(pad)) }.getOrNull()
                if (dec != null) P.findAll(dec).forEach { hits.add(it.value) } // base64 解码后命中（书签复制的是这种）
            }
            if (hits.isNotEmpty()) {
                val plain = hits.first()
                val b = java.util.Base64.getEncoder().encodeToString(plain.toByteArray())
                return finishAcc("Basic $b", "", "")
            }
        }
        return null to "未识别到令牌。支持：令牌 JSON / 书签复制的裸令牌（base64）/ Basic xxx / 含 authorization 的 Cookie 文本"
    }

    /** 统一弹窗美化：白底大圆角，替换系统默认直角样式 */
    private fun Dialog.rounded(radiusDp: Int = 22): Dialog {
        window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.WHITE); cornerRadius = dp(radiusDp).toFloat()
        })
        return this
    }

    /** 🛒 云朵商城：全部商品 + 所需豆数 + 剩余库存 + 各号码豆数（纯查询，无兑换） */
    private fun exchangeDialog() {
        val accs = Store.load(this).filter { it.jwt.isNotBlank() }
        if (accs.isEmpty()) {
            Toast.makeText(this, "先导入一个已有账号（需要 jwtToken）", Toast.LENGTH_LONG).show(); return
        }

        // 加载态：蓝渐变玻璃卡片弹窗（点一下直接出，不需要选号）
        val loadBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = grad("#EAF1FF", "#F8FBFF", 22f)
            setPadding(dp(22), dp(30), dp(22), dp(30))
            addView(TextView(this@MainActivity).apply {
                text = "🛒"; textSize = 28f; gravity = Gravity.CENTER
            })
            addView(TextView(this@MainActivity).apply {
                text = "正在加载云朵商城…"; textSize = 15f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.parseColor(C_TEXT)); gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, 0)
            })
            addView(TextView(this@MainActivity).apply {
                text = "并行查询 ${accs.size} 个号码的云朵豆 · 拉取全量商品库存"
                textSize = 11.5f; setTextColor(Color.parseColor(C_SUB)); gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
        }
        val dlg = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setContentView(loadBox)
            setCanceledOnTouchOutside(false)
            window?.setDimAmount(0.5f)
            show()
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x99000000.toInt()))
            window?.setLayout((resources.displayMetrics.widthPixels * 0.88f).toInt(), android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        }

        Thread {
            // 各号码豆数（并发）
            val beans = accs.map { acc ->
                acc to (try { Engine.queryCloudNum(acc) } catch (_: Exception) { -1 })
            }
            val groups = try { ExchangeApi.listPrizes(accs[0].jwt) } catch (_: Exception) { emptyMap() }

            runOnUiThread {
                if (!dlg.isShowing) return@runOnUiThread
                dlg.dismiss()
                showShopDialog(accs, beans, groups)
            }
        }.start()
    }

    /** 商城主弹窗：渐变头图 + 豆数总览（横滚玻璃卡）+ 分组商品 + 底部说明 */
    private fun showShopDialog(
        accs: List<Account>,
        beans: List<Pair<Account, Int>>,
        groups: Map<String, List<ExchangeApi.Prize>>
    ) {
        val dm = resources.displayMetrics
        val totalItems = groups.values.sumOf { it.size }
        val okBeans = beans.filter { it.second >= 0 }
        val totalBeans = okBeans.sumOf { it.second }
        val failed = beans.size - okBeans.size

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = grad("#E9F0FF", "#F7FAFF", 24f)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }

        // ① 顶部渐变头图
        root.addView(shopHeader(totalItems, totalBeans, okBeans.size, beans.size))

        // ② 云朵豆总览：横向滚动玻璃小卡（脱敏号码 + 豆数，失败显示「—」）
        root.addView(shopSection(
            "🫘 各号码云朵豆",
            if (failed > 0) "${okBeans.size}/${beans.size} 个可查 · $failed 个失败" else "${beans.size} 个号码全部可查"
        ))
        val beanScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        }
        val beanRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val beanLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        beans.forEach { (acc, n) -> beanLine.addView(beanCard(acc.mask(), n)) }
        beanRow.addView(beanLine)
        beanScroll.addView(beanRow)
        root.addView(beanScroll)

        // ③ 分组商品区
        root.addView(shopSection("🎁 商城商品", "共 $totalItems 件 · 纯查询 · 按所需云朵升序"))
        if (groups.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "⚠️ 商品列表加载失败（账号可能已过期，请重新导入令牌）"
                textSize = 13f; setTextColor(Color.parseColor(C_ERR))
                background = round(C_ERR_BG, 14f)
                setPadding(dp(14), dp(16), dp(14), dp(16))
                layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            })
        } else {
            val scroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) }
            }
            val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            groups.entries.sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }.forEach { (gid, items) ->
                listBox.addView(groupHeader(gid, items.size))
                items.sortedBy { it.price }.forEach { p -> listBox.addView(prizeRow(p)) }
            }
            scroll.addView(listBox)   // ScrollView 只允许一个直接子 View
            root.addView(scroll)
        }

        // ④ 底部：分割线 + 说明小字 + 蓝色渐变关闭按钮
        var dlgRef: android.app.Dialog? = null
        root.addView(View(this).apply {
            background = round("#D9E4F7", 999f)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(9); bottomMargin = dp(7) }
        })
        root.addView(TextView(this).apply {
            text = "仅查询展示，不含兑换 · 豆数与库存为接口实时数据"
            textSize = 10.5f; setTextColor(Color.parseColor(C_SUB)); gravity = Gravity.CENTER
        })
        root.addView(mainButton("关闭") { dlgRef?.dismiss() })

        dlgRef = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setContentView(root)
            setCanceledOnTouchOutside(true)
            window?.setDimAmount(0.5f)
            show()
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x99000000.toInt()))
            window?.setLayout((dm.widthPixels * 0.88f).toInt(), (dm.heightPixels * 0.78f).toInt())
        }
    }

    /** 顶部蓝渐变头图：🛒 标题 + 商品总数 + 合计可用云朵大数字 */
    private fun shopHeader(totalItems: Int, totalBeans: Int, okCount: Int, accCount: Int): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = grad(C_PRIMARY, C_BLUE2, 20f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(5).toFloat()

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "🛒 云朵商城"; textSize = 19f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD); setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(this@MainActivity).apply {
                    text = "共 $totalItems 件"; textSize = 11f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(Color.parseColor("#EAF1FF"))
                    background = round("#33FFFFFF", 999f)
                    setPadding(dp(9), dp(4), dp(9), dp(4))
                })
            })

            addView(TextView(this@MainActivity).apply {
                text = "合计可用云朵"; textSize = 11f
                setTextColor(Color.parseColor("#D5E3FF")); setPadding(0, dp(12), 0, 0)
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "$totalBeans"; textSize = 30f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD); setTextColor(Color.WHITE)
                })
                addView(TextView(this@MainActivity).apply {
                    text = " 🫘"; textSize = 15f
                })
                addView(TextView(this@MainActivity).apply {
                    text = if (accCount > 0) "$okCount/$accCount 个号码可查" else "暂无可查号码"
                    textSize = 11f; setTextColor(Color.parseColor("#D5E3FF")); gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
            })
        }
    }

    /** 小节标题行：左标题 + 右侧灰色说明 */
    private fun shopSection(title: String, sub: String): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) }
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 13f; setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.parseColor(C_TEXT))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@MainActivity).apply {
                text = sub; textSize = 10.5f; setTextColor(Color.parseColor(C_SUB))
            })
        }
    }

    /** 号码豆玻璃小卡：上=脱敏号码，下=豆数；查询失败(-1) 显示灰色「—」 */
    private fun beanCard(name: String, n: Int): View {
        val ok = n >= 0
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(16f)
            setPadding(dp(14), dp(9), dp(14), dp(10))
            elevation = dp(2).toFloat()
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            }
            addView(TextView(this@MainActivity).apply {
                text = name.ifEmpty { "未命名" }; textSize = 10.5f
                setTextColor(Color.parseColor(if (ok) C_SUB else "#AAB6CE"))
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                minWidth = dp(74)
            })
            addView(TextView(this@MainActivity).apply {
                text = if (ok) "$n" else "—"; textSize = 17f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.parseColor(if (ok) C_BEAN else "#AAB6CE"))
                setPadding(0, dp(3), 0, 0)
            })
        }
    }

    /** 分组标题：主题色圆点 + 组名 + 该组商品数徽章 */
    private fun groupHeader(gid: String, count: Int): View {
        val accent = ExchangeApi.groupColor(gid)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12); bottomMargin = dp(7)
            }
            addView(View(this@MainActivity).apply {
                background = round(accent, 999f)
                layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(7) }
            })
            addView(TextView(this@MainActivity).apply {
                text = ExchangeApi.groupName(gid); textSize = 12.5f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.parseColor(C_TEXT))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@MainActivity).apply {
                text = "$count 款"; textSize = 10.5f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.parseColor(accent))
                background = GradientDrawable().apply {
                    setColor(accentAlpha(accent, 0x26)); cornerRadius = 999f * resources.displayMetrics.density
                }
                setPadding(dp(9), dp(3), dp(9), dp(3))
            })
        }
    }

    /** 6 位主题色 → 指定 alpha 的 ARGB（徽章底色用） */
    private fun accentAlpha(hex: String, alpha: Int): Int {
        val c = Color.parseColor(hex)
        return Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c))
    }

    /** 库存紧张度配色：充足绿 → 偏紧橙 → 告急红 */
    private fun stockTone(ratio: Float): String = when {
        ratio <= 0.10f -> "#EF4444"
        ratio <= 0.35f -> "#F59E0B"
        else -> "#16A34A"
    }

    /** 单个商品行：左彩条 + 白玻璃卡（名称 / 金色云朵胶囊 / 库存进度条） */
    private fun prizeRow(p: ExchangeApi.Prize): View {
        val accent = ExchangeApi.groupColor(p.groupId)
        val unlimited = p.dailyCount <= 0
        val ratio = if (unlimited) 1f else (p.remain.toFloat() / p.dailyCount).coerceIn(0f, 1f)
        val tone = if (unlimited) C_OK else stockTone(ratio)
        val stockText = if (unlimited) "不限量 · 总库存 ${p.total}"
        else "今日剩 ${p.remain}/${p.dailyCount} · 总库存 ${p.total}"
        val fillW = if (unlimited) 1f else ratio.coerceAtLeast(0.04f)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }

            // 左侧彩条（分组主题色）
            addView(View(this@MainActivity).apply {
                background = grad(accent, accent, 3f)
                layoutParams = LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT)
            })

            // 白玻璃内容卡
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = glassCard(14f)
                setPadding(dp(12), dp(10), dp(12), dp(11))
                elevation = dp(2).toFloat()
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) }

                // 名称 + 所需云朵（金色胶囊）
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = p.prizeName; textSize = 13.5f; setTextColor(Color.parseColor(C_TEXT))
                        maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = "🫘 ${p.price}"; textSize = 12.5f
                        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                        setTextColor(Color.parseColor("#B45309"))
                        background = grad("#FFF4D9", "#FFE7B5", 999f)
                        setPadding(dp(10), dp(4), dp(10), dp(4))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(8) }
                    })
                })

                // 库存进度条（remain/dailyCount）+ 文案
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(9) }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        background = round(C_GRAY_BG, 999f)
                        layoutParams = LinearLayout.LayoutParams(0, dp(6), 1f)
                        addView(View(this@MainActivity).apply {
                            background = grad(tone, tone, 999f)
                            layoutParams = LinearLayout.LayoutParams(0, dp(6), fillW)
                        })
                        addView(View(this@MainActivity).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(6), 1f - fillW)
                        })
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = stockText; textSize = 10.5f
                        setTextColor(Color.parseColor(if (unlimited) C_OK else C_SUB))
                        setPadding(dp(8), 0, 0, 0)
                    })
                })
            })
        }
    }

    private fun smsLoginDialog() {
        val phoneEt = android.widget.EditText(this).apply { hint = "11 位手机号"; inputType = android.text.InputType.TYPE_CLASS_PHONE }
        val codeEt = android.widget.EditText(this).apply { hint = "短信验证码（先点发码）"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val status = TextView(this).apply { textSize = 12f; setTextColor(Color.parseColor(C_SUB)); setPadding(dp(2), dp(8), dp(2), 0) }
        val sendBtn = android.widget.Button(this).apply { text = "发送验证码" }
        val loginBtn = android.widget.Button(this).apply { text = "登录并导入" }
        val lay = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), 0)
            addView(phoneEt); addView(sendBtn); addView(codeEt); addView(loginBtn); addView(status)
        }
        val dlg = AlertDialog.Builder(this).setTitle("📱 短信登录新号")
            .setMessage("输入手机号 → 收验证码 → 输码登录。\n令牌只存本机，App 每日自动续期保活。")
            .setView(lay).setNegativeButton("取消", null).create()
        sendBtn.setOnClickListener {
            val ph = phoneEt.text.toString().trim()
            if (!Regex("^1\\d{10}$").matches(ph)) { status.text = "❌ 手机号格式不对"; return@setOnClickListener }
            status.text = "正在发送验证码…"; sendBtn.isEnabled = false
            Thread {
                val r = try { SmsLogin.sendCode(ph); "✅ 验证码已发送，请查收短信" } catch (e: Exception) { "❌ ${e.message?.take(140)}" }
                runOnUiThread { status.text = r; sendBtn.isEnabled = true }
            }.start()
        }
        loginBtn.setOnClickListener {
            val ph = phoneEt.text.toString().trim(); val cd = codeEt.text.toString().trim()
            if (!Regex("^1\\d{10}$").matches(ph) || cd.length < 4) { status.text = "❌ 手机号或验证码不对"; return@setOnClickListener }
            status.text = "正在登录（约 10 秒）…"; loginBtn.isEnabled = false; sendBtn.isEnabled = false
            Thread {
                val r = try {
                    val plain = SmsLogin.fullLogin(ph, cd)
                    val authz = "Basic " + java.util.Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
                    val (acc, msg) = finishAcc(authz, "", "短信登录")
                    if (acc == null) "❌ $msg" else { Store.upsert(this@MainActivity, acc); "✅ $msg ✓ 已入库" }
                } catch (e: Exception) { "❌ ${e.message?.take(140)}" }
                runOnUiThread {
                    status.text = r; loginBtn.isEnabled = true; sendBtn.isEnabled = true
                    if (r.startsWith("✅")) {
                        Toast.makeText(this@MainActivity, "✅ 登录成功，已入库，去「签到」页立即签到", Toast.LENGTH_LONG).show()
                        dlg.dismiss(); refreshHeader()
                    }
                }
            }.start()
        }
        dlg.rounded().show()
    }

    private fun finishAcc(authz: String, xq: String, note: String): Pair<Account?, String> {
        val acc = try {
            val (_, ph, _) = Engine.parseAuth(authz)
            Account().apply {
                bodyB64 = authz
                phone = if (Regex("^1\\d{10}$").matches(ph)) ph else ""
                xqen = xq
                url = "https://m.mcloud.139.com"
                ua = "MCloudApp"
                label = note
            }
        } catch (e: Exception) { return null to "authorization 解析失败: ${e.message}" }
        val exp = Engine.tokenExpiry(Engine.parseAuth(acc.bodyB64).third)
        val expTxt = exp?.let { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(Date(it)) } ?: "未知"
        return acc to "识别：${acc.mask()} · 令牌有效期至 $expTxt"
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 41 && resultCode == RESULT_OK) data?.data?.let { importTokenUri(it) }
    }

    private fun importTokenUri(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            tokenBox.setText(text); showTab(2)
            val (acc, msg) = parseToken(text)
            if (acc != null) { Store.upsert(this, acc); Toast.makeText(this, "$msg ✓ 已入库", Toast.LENGTH_LONG).show() }
            else Toast.makeText(this, "❌ $msg", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "读取失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun downloadSpec() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "移动签到令牌解析指南.md")
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/markdown")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download")
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                contentResolver.openOutputStream(uri)!!.use { it.write(TOKEN_SPEC.toByteArray(Charsets.UTF_8)) }
            } else {
                val f = java.io.File(getExternalFilesDir(null), "移动签到令牌解析指南.md")
                f.writeText(TOKEN_SPEC)
            }
            Toast.makeText(this, "已保存到 下载/移动签到令牌解析指南.md", Toast.LENGTH_LONG).show()
        } catch (e: Exception) { Toast.makeText(this, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show() }
    }

    private fun handleSend(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_SEND) {
            val t = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!t.isNullOrBlank()) { tokenBox.setText(t); showTab(2) }
        }
    }

    private fun catchup() { if (Scheduler.shouldRunNow(this)) Scheduler.startRun(this, auto = true) }

    private fun startRunNow() { if (!Scheduler.startRun(this, auto = false)) Toast.makeText(this, "启动失败", Toast.LENGTH_SHORT).show() }
}
