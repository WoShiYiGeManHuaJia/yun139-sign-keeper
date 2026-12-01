# 云盘签到管家（yun139）

> 中国移动云盘（yun.139.com）的 Android 自动签到客户端。导入账号令牌后，按设定时间自动完成每日签到、领取任务奖励，并通过 Shizuku / 无障碍服务维持后台存活。

---

## 免责声明（请先读）

本项目**仅供个人学习与技术研究**，不用于任何商业目的。

- 项目通过调用中国移动云盘的公开 Web/App 接口实现签到，相关接口、协议、商标均归中国移动所有。
- 使用本项目可能违反云盘用户协议，**账号风险由使用者自行承担**，作者不对封号、数据丢失、功能失效等后果负责。
- 请自行控制签到频率，不要用于批量刷取、转售或任何盈利场景。
- 若权利方认为本项目侵权，请提 Issue，作者会立即下架。

---

## 功能

| 功能 | 说明 |
|---|---|
| 多账号管理 | 以 `authorization` 令牌形式导入，卡片式展示各号的签到状态、累计奖励、空间余量 |
| 定时自动签到 | 默认每日 09:00 / 21:00 两次；时间点可增删改（保底 2 次） |
| 自动领奖 | 签到后自动领取气泡豆 / 积分，并补领未领完的任务奖励 |
| 空间余量查询 | 展示各账号云盘容量使用情况 |
| 后台保活 | Shizuku（免 Root）或无障碍服务双通道，避免被系统清理 |
| 结果推送 | 支持钉钉 / 企业微信 / 飞书 Webhook，以及最小化 SMTP 邮件客户端 |
| 深色模式 | 跟随系统或手动切换 |

---

## 环境要求

- Android 8.0（API 26）及以上
- JDK 17+
- Android SDK：`compileSdk 34`、`buildTools 35.0.0`
- 构建工具使用仓库自带的 Gradle Wrapper（Gradle 8.7 + AGP 8.5.2）

---

## 构建

```bash
git clone https://github.com/WoShiYiGeManHuaJia/yun139-sign-keeper.git
cd yun139-sign-keeper

# 指定 SDK 路径（二选一）
echo "sdk.dir=/path/to/Android/sdk" > local.properties
# 或
export ANDROID_HOME=/path/to/Android/sdk

# 自用版（无激活门控）
./gradlew assembleSelfRelease

# 分享版（启用激活码门控 + R8 混淆）
./gradlew assembleShareHardened
```

产物位置：

```
app/build/outputs/apk/self/release/app-self-release.apk
app/build/outputs/apk/share/hardened/app-share-hardened.apk
```

### 签名

仓库**不包含任何签名文件**。发布前请在 `app/build.gradle.kts` 的 `android { signingConfigs { ... } }` 中自行配置，或用 Android Studio 的 Generate Signed Bundle / APK 流程。

---

## 首次使用

1. 安装 APK，授予通知权限。
2. **获取令牌**：用手机浏览器打开 [yun.139.com](https://yun.139.com/) 登录，App 内点「抓取令牌」会打开内置 WebView，登录后自动捕获 `authorization`。
   - 令牌格式为 `pc:手机号:xxxxx`，等价于账号密码，**不要泄露给任何人**。
3. 粘贴令牌导入，卡片上会显示脱敏后的手机号。
4. 在「设置 → 签到时间」确认自动签到时间点。
5. 建议开启 Shizuku 保活（见下节）。

### Shizuku 保活

项目不会自动申请 Root。保活依赖 [Shizuku](https://github.com/RikkaApps/Shizuku)：

- **免 Root**：手机开启「无线调试」，启动 Shizuku 服务，回 App 点「获取 Shizuku 权限」。
- **已 Root**：在 Shizuku 内直接启动服务即可。

授权后 App 通过 Shizuku 执行 `dumpsys deviceidle whitelist`、`appops` 等命令，把自身加入电池优化白名单。

若 Shizuku 不可用，可在系统设置里手动开启本应用的**无障碍服务**作为备选通道。

---

## 项目结构

```
app/src/main/
├── java/top/wkbin/yun139/
│   ├── Engine.kt               # 签到引擎：令牌续期、签到、领奖、空间查询
│   ├── SmsLogin.kt             # 短信验证码登录（139 邮箱 → 换 authorization）
│   ├── Crypto.kt               # AES / MD5 / Base64 原语
│   ├── SignService.kt          # 前台签到服务
│   ├── RunAll.kt               # 多账号签到流程编排
│   ├── Scheduler.kt            # AlarmManager 定时调度
│   ├── TaskExtra.kt            # 气泡豆任务领取
│   ├── ExchangeApi.kt          # 积分兑换接口
│   ├── WebRunner.kt            # WebView 运行环境（H5 接口回退通道）
│   ├── Store.kt                # 账号凭证持久化
│   ├── SettingsStore.kt        # 全局设置持久化
│   ├── Push.kt                 # 钉钉 / 企微 / 飞书 / SMTP 推送
│   ├── MainActivity.kt         # 主界面（纯代码构建 UI，无 XML 布局）
│   ├── GrabActivity.kt         # 令牌抓取页
│   ├── Activate.kt             # 分享版激活码校验（本地）
│   ├── AntiDebug.kt            # 加固自检（仅记录，不退出）
│   ├── RunLog.kt               # 运行日志（内存环形 100 条 + 落盘）
│   ├── DarkMode.kt / DarkPalette.kt
│   ├── Announce.kt             # 远程公告 + 内置兜底
│   ├── DisclaimerDialog.kt     # 免责声明弹窗
│   └── keepalive/
│       ├── ShizukuKeeper.kt        # Shizuku 保活实现
│       ├── KeepAlive.kt            # 保活门面
│       └── KeepAliveService.kt     # 保活前台服务
├── libs/                       # Shizuku API / AIDL / Provider（见下节）
├── aidl/                       # AIDL 接口定义
├── assets/grab.html            # 令牌抓取注入脚本
└── res/
```

---

## 第三方依赖

| 依赖 | 许可 | 说明 |
|---|---|---|
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) | Apache-2.0 | `app/libs/shizuku-*.jar`，从官方仓库构建产物复制，未做修改 |
| AndroidX Core / Annotation | Apache-2.0 | 通过 Maven 拉取 |

`app/libs/` 下的三个 jar 为 Shizuku 官方分发的 API 与 AIDL 编译产物，仅用于编译期与运行期接口调用。

---

## 隐私说明

本应用**不上传任何数据到作者的服务器**，作者也没有运营任何后端。所有账号凭证只保存在设备本地应用私有目录（`/data/data/<package>/files/`），删除 App 即清除。

代码中不存在统计 SDK、广告 SDK、崩溃上报 SDK。你可以用下面的命令自行核查：

```bash
# 1. 查所有对外网络请求目标
grep -rn "https\?://" app/src/main/java app/src/main/assets | grep -v schemas.android.com

# 2. 查是否存在统计/广告 SDK
grep -rn "umeng\|bugly\|appsflyer\|admob\|firebase\|analytics" app/

# 3. 查是否有文件外传逻辑（读取通讯录/相册/文件后上传）
grep -rn "ContactsContract\|MediaStore\|READ_SMS\|getExternalStorage" app/src/main/java
```

### 关于配置项中的占位符

为了让仓库可以公开，以下位置**留空或使用占位符**，使用前需自行填入：

| 位置 | 占位符 | 说明 |
|---|---|---|
| `Engine.kt` 的 `DEV_ID` | 空串 | 云盘 App 的设备标识（SMID），需自行抓包获取，或运行时调用 `Engine.setDeviceId()` 注入 |
| `Announce.kt` 的 `URLS` | 已指向公开仓库 `yun139-announce` | 想改成自己的公告仓库时替换即可；留空则只用 assets 内置公告 |
| `Activate.kt` 的 `LOCAL_CODES` | 空列表 | 分享版激活码表，自用版不校验，无需填 |

---

## 已知限制

- 云盘接口随时可能变更，签到失败时请先看 App 内「运行日志」确认是接口变更还是令牌失效。
- `targetSdk = 31` 是有意为之：`SCHEDULE_EXACT_ALARM` 与 `foregroundServiceType` 的运行时行为在该版本下最稳定，升级到 33+ 需要重做定时与前台服务适配。
- 部分国产 ROM 的省电策略会杀掉保活服务，需要手动把 App 加入「自启动白名单」和「电池优化例外」。

---

## 许可

[MIT License](./LICENSE)

---

## 致谢

- [Shizuku](https://github.com/RikkaApps/Shizuku) — 免 Root 提权方案
- 所有提交 Issue / PR 的贡献者

---

## 私有配置（签名 / 领豆通道）

仓库**不含**签名证书、签名密码，也不含领豆用到的 `deviceId`。

```bash
cp signing.properties.example signing.properties
# 编辑 signing.properties，填 storeFile / storePassword / smidPool 等
```

不建这个文件也能直接构建，只是产物不签名（`*-unsigned.apk`）、且 App 内需要手动填领豆通道。

### 关于领豆 deviceId

云朵中心 `POST /ycloud/signin/page/receiveV3` 会校验请求体里的 `deviceId`（65 字节随机数的 Base64）：

| 传入 | 返回 |
|---|---|
| 空 | `code=615` 活动太火爆 |
| 随机 65 字节 | `code=614` 锁定失败 |
| 服务端已注册的真机值 | `code=0`，豆子到账 |

不传这个值 → 任务显示完成、气泡也生成了，但**豆子永远领不到**。

自己取一次的方法：Reqable / HttpCanary 抓中国移动云盘 App 的一次领豆请求，
把 body 里的 `deviceId` 填进 `signing.properties` 的 `smidPool`（可放多个，失效自动切换）。
