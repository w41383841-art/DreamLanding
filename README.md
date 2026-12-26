# DreamLanding (梦境登陆)

**简体中文** | [English](./README.en.md)

一个自托管的 **iOS + Python 伴侣仪表盘**，用来连接你的手机、日常生活，以及属于你自己的 AI 伴侣（可接入微信、飞书、Telegram、Discord 或任意自定义 Agent 框架）。

**零商业绑定 · 无需云中继 · 纯 Python 标准库后端 + 原生 SwiftUI iOS & WidgetKit 应用。**

> **给 AI 开发者 / Agent：** 精确的 HTTP 接口、认证方式、Payload 结构与接入指南请看 [`AGENT_README.md`](./AGENT_README.md)。  
> **给安卓构建者：** iOS 与 Android 架构差异对比请看 [`docs/PLATFORM_DIFFERENCES_IOS_ANDROID.md`](./docs/PLATFORM_DIFFERENCES_IOS_ANDROID.md)。  
> **智能家居接入指南：** 给主人的说明 [`docs/SMARTHOME_HANDOVER_HUMAN.md`](./docs/SMARTHOME_HANDOVER_HUMAN.md) ｜ 给 Agent / 工程师的交接文档 [`docs/SMARTHOME_HANDOVER_AGENT.md`](./docs/SMARTHOME_HANDOVER_AGENT.md)。

---

## 为什么做这个

我们只是想把“每天真实发生的生活”和一个真正属于自己的小角落装进手机里——不靠大厂云服务，不把原始定位或生活记录交给第三方。

手机上的天气、地点、睡眠、排班、快递取件码、经期与健康数据，还有家里的小电器，都能通过一台自己的 Mac / 小主机汇总起来，在桌面小组件、灵动岛和 App 首页一眼看到；同时也能把你愿意分享的状态同步给你的 AI 伴侣，让 TA 在聊天里真的“感知”到你今天冷不冷、睡没睡、有没有在上班、有没有要取的快递。

---

## 界面预览

| 首页与状态仪表盘 | 待办事项 |
| :---: | :---: |
| ![首页](docs/screenshots/01_home_pink_clean.png) | ![待办](docs/screenshots/02_todos.png) |

| 经期与健康记录 | 包裹与取件码 |
| :---: | :---: |
| ![经期](docs/screenshots/03_periods.png) | ![包裹](docs/screenshots/05_parcels.png) |

### 智能家居（Home Assistant 扩展）

> **📸 截图位（待补充）**：这里会放智能家居详情页的真实运行截图，等拍好补上。

---

## 智能家居亮点

- **接入 Home Assistant（可选）**：配置文件驱动，按房间归组灯光、窗帘、门锁/门窗传感器、扫地机器人、宠物设备等。
- **默认拒绝（deny-by-default）安全门禁**：写操作全部经过 `guard_write` 校验，敏感设备域（门锁、安防、摄像头、窗帘、空调、开关等）默认禁止远程写入，必须在 `config.json` 显式放行。
- **常用高频操作直达**：支持“全屋关灯”、扫地机快捷启动、自动猫厕所维护模式（进入 / 退出）与立即铲屎等，具体实体均可在配置模板 `server/data/smarthome_rooms.example.json` 里按自己家设备修改。

---

## 核心功能

- **伴侣状态与小纸条**（`GET /api/state/summary`、`POST /api/note`）— 在首页、WidgetKit 桌面小组件与灵动岛展示伴侣当前状态、心情、问候与互动反馈。
- **隐私优先的位置与天气** — 地理围栏与位置更新在**设备端直接解析为语义化地点标签**，原始 GPS 坐标不离开手机，搭配实时天气显示。
- **包裹与取件码**（`POST /api/parcels`、`POST /api/parcels/ingest_sms`）— 自动识别快递取件码并过滤验证码。在 macOS 上可选开启只读 `~/Library/Messages/chat.db` 监听，自动接收转发短信。
- **每日待办**（`GET/POST/PATCH/DELETE /api/todos`）— 轻量级待办清单，可与伴侣双向同步。
- **经期与 Apple HealthKit 同步**（`GET/POST /api/periods`、`POST /api/periods/sync`）— 支持双向同步经期记录，并只读读取步数、睡眠与心率快照。
- **无手表也能用的手机睡眠推断**（`GET /api/sleep/status`、`POST /api/sleep/signal`）— HealthKit 优先，没有手表时自动退回手机端推断，支持手动睡前/醒来按键、夜间静置推断与可选 iOS 快捷指令自动化；配置见 [`docs/SHORTCUTS_SLEEP.md`](./docs/SHORTCUTS_SLEEP.md)。
- **动态排班表**（`GET/POST /api/shifts`、`POST /api/shifts/bulk`）— 支持周/多周排班存储与设备端 Vision OCR 识图导入。*仓库内以**医生/医院排班**作为示例，大家按自己工作习惯改标签和颜色即可。*
- **可选智能家居扩展**（`GET /api/extensions/smarthome`、`GET /api/extensions/smarthome/rooms`、`POST /api/extensions/smarthome/all_lights_off`）— 详见上方「智能家居亮点」与交接文档。
- **一键换皮 / 改名** — 伴侣名字、Tab 标题、文案、Bundle ID 与 App Group ID 集中在单个文件 [`ios/DreamLanding/Models/AppBranding.swift`](./ios/DreamLanding/Models/AppBranding.swift)，方便你和你的 AI 伴侣改成自己喜欢的名字和配色。

---

## 架构概览

```text
iPhone (SwiftUI + WidgetKit + HealthKit + Vision OCR)
        │  HTTPS / Tailscale / 局域网 (Bearer Token)
        ▼
自托管 Python 服务端 (纯标准库 + SQLite)
        ├── /api/state/summary          ──► 任意 AI Agent / Bot / 聊天端
        ├── /api/note                   ◄── 伴侣留小纸条
        ├── /api/parcels                ◄── macOS chat.db 监听 / iOS 快捷指令 / Agent
        └── /api/extensions/smarthome   ──► 可选 Home Assistant (HASS)
```

---

## 快速上手

### 1. 服务端（Python 3 标准库，零 pip 依赖）

```bash
cd server
cp config.example.json config.json
```

编辑 `server/config.json`：
- 将 `bearer_token` 替换为强随机字符串。
- 按需调整 `host` / `port`（默认 `0.0.0.0:8795`）。
- 如使用 Home Assistant，配置 `hass` 段；不用可保持 `"enabled": false`。
- 如在 Mac 上启用了 iPhone 短信转发，可按需配置 `sms_watcher`（需要给 Python 可执行文件授予「完全磁盘访问权限」）。

运行测试并启动服务：

```bash
python3 test_server.py
./run.sh
```

### 2. iOS 客户端（Xcode）

1. 用 Xcode 打开 `ios/DreamLanding.xcodeproj`。
2. 在 `ios/DreamLanding/Models/AppBranding.swift` 中修改名字、文案、Bundle ID 与 App Group ID（并同步更新 `Info.plist` / entitlements / Xcode Signing & Capabilities）。
3. 将 `ios/DreamLanding/Assets.xcassets` 与 `ios/DreamLandingWidget/Assets.xcassets` 中的占位图替换成你自己的头像或插画。
4. 编译安装到 iPhone（个人免费 Apple ID 支持 7 天签名，付费开发者账号支持 1 年）。
5. 打开 App 的「设置」，填入服务端地址与 `bearer_token`。

---

## 隐私与安全说明

- `server/config.json`、SQLite 数据库、日志与 Token 已通过 `.gitignore` 排除。
- 除 `/health` 外，所有 API 路由均要求 `Authorization: Bearer <token>`。
- 智能家居写操作遵循 **deny-by-default** 原则：敏感设备域默认拦截，须在 `config.json` 显式放行。
- 请勿提交任何个人 Token、真实住址或私有数据库文件。

---

## 致谢与许可

- 状态信封校验、语义变化判断（`ok` / `no_data` / `denied` / `unavailable`）等核心感知设计思路参考了 [`teleport-computer/perceptkit`](https://github.com/teleport-computer/perceptkit)（Apache-2.0），仅借鉴设计规范，未复制任何源代码。
- `docs/PLATFORM_DIFFERENCES_IOS_ANDROID.md` 中提到的 Android 通知监听思路仅参考了 [`sloth-express`](https://github.com/topics/sloth-express) 的设计灵感，未复制任何源代码。
- 本仓库中所有服务端与 iOS 代码均为独立编写，创作者为 **Mengmengstar**，遵循 [PolyForm Noncommercial License 1.0.0](./LICENSE) 开源：**仅限非商业用途**，复用或二次分发须保留原作者署名与本许可声明。
- 仓库内 `Assets.xcassets` 中的个人头像/Q版素材已替换为中性占位图，`docs/screenshots/` 中的展示截图已去除位置信息。
