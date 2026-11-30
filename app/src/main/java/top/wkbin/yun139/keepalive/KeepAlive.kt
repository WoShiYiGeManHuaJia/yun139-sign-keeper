package top.wkbin.yun139.keepalive

import android.content.Context

/**
 * Shizuku 保活统一门面。
 *
 * 宿主（MainActivity / Scheduler / BootReceiver）只依赖本对象，
 * 不再直接引用 [ShizukuKeeper] 或 [KeepAliveService]，
 * 这样保活实现细节（命令、通知、闹钟周期）可以整体替换。
 *
 * 边界与原模块一致：
 *  - 只做省电白名单 + 后台 AppOps + 前台服务，不触碰签到业务逻辑
 *  - 全部幂等，任何失败都不抛异常，返回结构化 [ShizukuKeeper.Result]
 *  - 目标包名默认取调用方 Context.packageName，也可显式传入
 */
object KeepAlive {

    /** Shizuku/Stellar 是否在运行且已授权 */
    fun isAvailable(): Boolean = ShizukuKeeper.isAvailable()

    /** 发起授权请求（需在用户可见的点击里调用） */
    fun requestPermission(requestCode: Int) = ShizukuKeeper.requestPermission(requestCode)

    /** 诊断 Shizuku 各环节状态（定位"没有找到 Shizuku"） */
    fun diagnose(): String = ShizukuKeeper.diagnose()

    /** 请求授权并返回真实结果 */
    fun requestPermissionVerbose(requestCode: Int): String = ShizukuKeeper.requestPermissionVerbose(requestCode)

    /** 应用保活：白名单 + AppOps，并附带只读核验 */
    fun apply(ctx: Context): ShizukuKeeper.Result = ShizukuKeeper.apply(ctx.packageName)

    /** 应用保活（显式指定包名） */
    fun apply(pkg: String): ShizukuKeeper.Result = ShizukuKeeper.apply(pkg)

    /** 只读核验：白名单与 AppOps 是否真的生效 */
    fun verify(ctx: Context): ShizukuKeeper.Result = ShizukuKeeper.verify(ctx.packageName)

    /** 撤销全部保活设置 */
    fun revoke(ctx: Context): ShizukuKeeper.Result = ShizukuKeeper.revoke(ctx.packageName)

    /** 单独拉起/停止前台保活服务 */
    fun startService(ctx: Context) = KeepAliveService.start(ctx)
    fun stopService(ctx: Context) = KeepAliveService.stop(ctx)

    /**
     * 一步启用：先下发白名单/AppOps，全部成功再拉起前台服务。
     * 返回结果供宿主决定是否提示用户；服务未起时 allOk 仍可能为 true。
     */
    fun enable(ctx: Context): ShizukuKeeper.Result =
        ShizukuKeeper.apply(ctx.packageName).also { if (it.allOk) KeepAliveService.start(ctx) }

    /** 一步停用：先停前台服务，再撤销白名单/AppOps */
    fun disable(ctx: Context): ShizukuKeeper.Result =
        ShizukuKeeper.revoke(ctx.packageName).also { KeepAliveService.stop(ctx) }
}
