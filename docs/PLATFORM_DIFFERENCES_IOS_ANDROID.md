# iOS 与 Android 跨平台实现差异说明（开源交接备忘）

> 本文档整理「DreamLanding」在 iOS 与 Android 双端落地时的系统权限、后台机制与取件码/状态采集差异，供后续开源 `README.md` 与 `ANDROID_HANDOFF.md` 直接引用，方便使用安卓或苹果手机的朋友按各自平台选型复刻。

---

## 一、核心能力双端对照总表

| 模块 | iOS 端（iPhone + Mac/自托管服务端） | Android 端（原生 APK + 自托管服务端） | 协议兼容点（共用同一后端 API） |
| :--- | :--- | :--- | :--- |
| **快递短信自动提取** | ❌ App 沙盒严禁直接读短信收件箱。<br>✅ **方案 A（苹果全家桶推荐）**：开启 iPhone「短信转发」至常驻 Mac，服务端只读监听 `~/Library/Messages/chat.db`（走 Apple APNs 云端转发，**异地蜂窝网络下也能实时同步，无需同局域网，也无需购买 iCloud 空间开云端信息**）。<br>✅ **方案 B（纯手机/Windows 服务端通用）**：配置 iOS「快捷指令 → 自动化 → 收到包含关键字的短信 → 立即运行（不询问）」，直接 HTTP POST 到服务端。 | ✅ 原生支持申请 `READ_SMS` + `RECEIVE_SMS` 权限（侧载自用 APK 无 Google Play 审核限制），收到快递短信毫秒级后台拦截解析并上报服务端。 | 统一调用 `POST /api/parcels` 入库，来源标记为 `sms_mac` / `shortcut` / `sms_android` |
| **App 推送通知栏提取**<br>（菜鸟/拼多多/淘宝/丰巢无短信包裹） | ❌ iOS 严禁第三方 App 读取其他 App 的通知栏内容。<br>✅ **替代方案**：<br>1. 截图后通过 App 本地 Vision OCR / 分享菜单识别；<br>2. 直接把通知截图或文本发给 AI 伴侣（微信/飞书），由服务端解析入库。 | ✅ 原生支持 `NotificationListenerService`（通知使用权），可在后台直接监听菜鸟、拼多多、淘宝、微信服务通知栏文本，正则提取取件码自动入库（开源参考：`sloth-express`）。 | 统一调用 `POST /api/parcels` 入库 |
| **后台自动位置感知与防杀后台** | ⚠️ 普通后台定位易被系统挂起，且单 App 最多同时注册 **20 个 `CLCircularRegion` 地理围栏**。<br>✅ **标准组合**：`UIBackgroundModes: location` + `Always` 定位权限 + **地理围栏进出唤醒** + **显著位置变化（`startMonitoringSignificantLocationChanges`，基站/数百米级，被划掉后台也能由系统唤醒上报）** + 打开 App 前台自动上报。<br>🔒 原始经纬度仅在手机本地匹配围栏标签/反地理编码，只上传语义地点名。 | ✅ 支持前台常驻服务（`ForegroundService` 搭配通知栏常驻小卡片）+ `FusedLocationProviderClient` / `GeofencingClient`（单应用最多 **100 个围栏**）+ `WorkManager` 周期上报；在系统电池设置中设为「允许完全后台行为 / 不受限制」即可稳定保活。 | 统一通过 `POST /api/report` 上报脱敏后的 `location.place` 语义标签（不含原始经纬度） |
| **生理期与健康数据双向同步** | ✅ **Apple HealthKit**：<br>- 步数/睡眠/心率：只读同步；<br>- 生理期（`HKCategoryTypeIdentifierMenstrualFlow`）：**支持双向读写**（需在 `Info.plist` 同时声明 `NSHealthShareUsageDescription` 与 `NSHealthUpdateUsageDescription`），系统「健康」App 与本 App 互相同步。 | ✅ **Android Health Connect（健康连接）**：<br>- Android 14+ 系统内置（旧版可装 APK）；<br>- 支持步数（`StepsRecord`）、睡眠（`SleepSessionRecord`）、心率（`HeartRateRecord`）及生理期（`MenstruationPeriodRecord` / `MenstruationFlowRecord`）的**双向读写同步**（小米运动健康、三星健康、华为需视厂商桥接情况）。 | 健康快照走 `POST /api/report`（`health.cycle` 等）；经期明细走 `GET/POST /api/periods` |
| **桌面小组件（Widget）** | ✅ **WidgetKit（SwiftUI）**：由系统控制刷新预算（通常 15~30 分钟一轮，App 内操作后可调 `WidgetCenter.shared.reloadAllTimelines()` 立即刷新）；点击通过 `widgetURL(dreamlanding://parcels)` 深链直达对应页面。 | ✅ **Jetpack Glance / AppWidgetProvider**：无严苛刷新次数封顶，收到推送、短信或围栏变化时可随时在后台主动刷新桌面小组件，并支持直接在小组件内做更丰富的按钮交互。 | 统一拉取 `GET /api/state/summary`（仅展示待取件数、待办数与 Q 版角色状态，不把长取件码堆在小组件上） |
| **安装与签名维护** | ⚠️ 不上架 App Store 时：<br>- 免费个人 Apple ID 签名有效期 **7 天**（需同局域网 Xcode 无线自动重签，或使用 AltStore / SideStore 自动续签）；<br>- 付费开发者账号（$99/年）有效期 1 年。 | ✅ 直接编译生成 `.apk` 安装包，发到手机点击即可永久安装使用，**无 7 天掉签限制**，也不强制依赖电脑重签。 | 服务端配置可通过二维码 / JSON 链接一键导入 |

---

## 二、Apple「短信转发」与「iCloud 云端信息」机制说明（FAQ 备忘）

很多苹果用户会混淆这两项设置，开源文档中需明确说明：

1. **人在外面（不在家连同一个 Wi‑Fi），家里 Mac 能实时收到快递短信吗？**
   - **能，实时收到。**
   - Apple 官方的 **「短信转发」（Text Message Forwarding）** 走的是 Apple 账号（iMessage / APNs 加密通道），**不要求 iPhone 和 Mac 在同一个局域网**。只要：
     1. iPhone 和家里的 Mac 登录同一个 Apple ID；
     2. iPhone 在外有蜂窝流量（4G/5G）或任意 Wi‑Fi；
     3. 家里的 Mac 处于开机联网且未深度断网休眠状态；
   - 手机收到快递短信的几秒内，家里 Mac 的 `~/Library/Messages/chat.db`（含 `-wal` 预写日志）就会同步写入这条短信。
2. **需要专门开通「iCloud 云端信息」（占 iCloud 存储空间）吗？**
   - **不需要。**
   - **只开「短信转发」**（路径：iPhone `设置 → App → 信息 → 短信转发` → 打开家里的 Mac）就足够实时把新收到的短信转发给 Mac，且**不消耗 iCloud 云盘容量**。
   - **「iCloud 云端信息」** 的作用是把全量历史聊天记录和附件存进 iCloud 并在新设备间拉齐（开启它也会自动包含短信转发），属于可选项而非必选项。
3. **如果服务端不是 Mac（例如开源用户把服务端部署在 Linux NAS / Windows / 云主机上）怎么办？**
   - iOS 用户：直接使用 **「iOS 快捷指令自动化」**（收到含 `取件码 / 驿站 / 快递 / 丰巢 / 凭` 的短信时立即静默 `POST` 到服务端 `/api/parcels/ingest_sms`），同样支持在外蜂窝网下经 Tailscale 实时入库；
   - Android 用户：App 原生监听短信与通知栏，直接上报任意系统（Mac / Linux / Windows / NAS）的服务端。
