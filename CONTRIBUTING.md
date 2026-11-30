# 贡献指南

## 提 Issue

提问前请先做两件事：

1. 看 App 内「运行日志」页，把失败那一段完整贴出来（手机号可以打码，但**错误码和英文提示不要改**）。
2. 确认 App 是最新版本。

Issue 里请注明：Android 版本、机型、是否启用 Shizuku、失败是必现还是偶现。

**不要**在 Issue 里贴完整的 `authorization` 令牌。它等价于账号密码，贴出来等于把账号交出去。

## 提 PR

- 一个 PR 只做一件事，别把格式化改动和功能改动混在一起。
- 遵循现有代码风格：UI 全部用代码构建（无 XML 布局），中文注释，Kotlin 不用 `!!`。
- 改协议相关代码前，先在 Issue 里说明抓包依据（哪个接口、什么响应），不要凭猜测改。
- 提交前请确认 `./gradlew assembleSelfRelease` 能通过。

## 不接受的内容

- 加统计 / 广告 / 任何形式的数据上报
- 加付费墙、卡密、代理池转发
- 把签到能力做成对外 API 或批量代签服务

## 代码里禁止出现的值

为了避免重蹈覆辙，以下值一律不得写进源码：

| 类型 | 例子 |
|---|---|
| 真实手机号 | 提交前 grep 一遍 `1[3-9]\d{9}` |
| 设备标识 | SMID / deviceId / IMEI / MAC |
| 开发者 GitHub 用户名 | 用 `YOUR_GITHUB_NAME` 占位 |
| 签名文件 | `*.jks` / `*.keystore` 已在 `.gitignore` |
| 抓包原始文件 | `*.har` 已在 `.gitignore` |

提交前自检：

```bash
grep -rnE '1[3-9][0-9]{9}' app/src/main/java app/src/main/res app/src/main/assets
grep -rniE 'deviceid *= *"[^"]+"' app/src/main/java
```
