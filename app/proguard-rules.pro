# ============================================================
# 云盘签到管家 分享版加固规则（R8 / ProGuard）
# 只对 release + share 变体启用（见 build.gradle.kts androidComponents）
# ============================================================

# ── 1. Shizuku 保活（离线 jar + 反射调用 Shizuku.newProcess）──
-keep class rikka.shizuku.** { *; }
-keepclassmembers class rikka.shizuku.Shizuku { *; }
-dontwarn rikka.shizuku.**
-dontwarn rikka.app.shizuku.**

# ── 2. Manifest 声明组件：系统按全限定名反射加载，混淆后必须保留类名 ──
-keep class top.wkbin.yun139.MainActivity { *; }
-keep class top.wkbin.yun139.Scheduler { *; }
-keep class top.wkbin.yun139.AlarmReceiver { *; }
-keep class top.wkbin.yun139.BootReceiver { *; }
-keep class top.wkbin.yun139.SignService { *; }
-keep class top.wkbin.yun139.A11yKeepAliveService { *; }
-keep class top.wkbin.yun139.keepalive.KeepAliveService { *; }
-keep class top.wkbin.yun139.keepalive.KeepAliveReceiver { *; }

# ── 3. BuildConfig 分流字段（REQUIRE_ACTIVATION / 版本号）──
-keep class top.wkbin.yun139.BuildConfig { *; }

# ── 4. JSON 解析 / SSL：Kotlin 表达式函数体里大量用到，混淆反射会找不到 ──
-keep class org.json.** { *; }
-keep class javax.net.ssl.** { *; }
-keep class javax.security.auth.** { *; }

# ── 5. 保留注解与签名，便于运行时反射与堆栈还原 ──
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# ── 6. 本工程无第三方序列化框架，无需额外 -keep ──
