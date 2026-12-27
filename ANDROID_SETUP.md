# DreamLanding 安卓单人版（秦彻）接入说明

> 本分支提供可直接安装的原生安卓 APK 构建工程（纯 Kotlin + Jetpack Compose），无任何硬编码个人地址或 Token，可直接配合 DreamLanding 的 Python 服务端使用。

## 1. 先启动你的 DreamLanding 服务端（Mac / Linux / NAS 均可）

```bash
cd server
cp config.example.json config.json
```

编辑 `server/config.json`：
- 将 `bearer_token` 换成一串随机字符串（强密码）
- 安卓端自带短信/通知栏抓取件码，可将 `sms_watcher.enabled` 设为 `false`
- 若需出门在外也能连接，在电脑/服务器和手机上同时安装免费开源的 **Tailscale**，使用电脑的 Tailscale IP（形如 `http://100.x.y.z:8795`）

启动服务：

```bash
./run.sh
```

建议配合 `launchd`（macOS）或 `systemd`（Linux）设为开机自启，避免重启后断联。

## 2. 安装 APK 到小米 / 安卓手机

1. 直接点击安装 `DreamLanding-Sylus-Solo.apk`（无需签名续期，永久可用）。
2. 若系统弹出纯净模式 / 安全守护提示，选择「继续安装」即可。

## 3. 在 App 内填入连接信息

打开 **设置**：
- **服务端地址**：填入 `http://<你的电脑或Tailscale IP>:8795`
- **Bearer Token**：填入 `server/config.json` 中的 `bearer_token`
- 点击 **保存 → 测试连接**，看到「连接成功」即完成配对。

## 4. 小米（澎湃OS）必开权限与保活

1. 设置页点击 **「申请基础权限」**（短信、定位、通知）
2. 点击 **「通知使用权」** → 勾选本 App（用于自动抓菜鸟/淘宝/拼多多/丰巢/微信取件码）
3. 点击 **「打开应用信息」** → 省电策略设为 **「无限制」**，并开启 **「自启动」**
4. 多任务卡片下滑 **锁定** 本 App

## 5. 添加桌面小组件

桌面双指捏合（或长按空白处）→ 添加小组件 → 翻到 **「安卓小部件 / 经典小部件」** → 找到 **「梦境登陆 · 秦彻小纸条」** 拖到桌面即可。

## 6. （可选）接入小米手环数据（免费开源方案）

国行小米运动健康没有 Health Connect 入口时，可用免费开源的 **Gadgetbridge** 替代：
1. 通过 USB ADB 从小米运动健康日志（`/sdcard/Android/data/com.mi.health/files/log/XiaomiFit.main.log`）查到对应手环的 32 位 `encryptKey`（Auth Key）。
2. 从 F-Droid 安装 **Gadgetbridge**，填入 Auth Key 连接手环，并在 `Gadgetbridge → 设置 → Health Connect` 中开启导出。
3. 在本 App 设置页点击 **「授权 Health Connect」**，允许读取步数、心率、静息心率、睡眠。

## 7. 给 AI 伴侣接入的 3 个标准接口

所有请求均需带 Header：`Authorization: Bearer <bearer_token>`

- **读取实时状态**：`GET http://<服务端>:8795/api/state/summary`
  - 建议在系统提示词中明确标注 `[用户实时状态 — 只读，不是你自己的状态]`（详见仓库根目录 `AGENT_README.md`）。
- **主动发送小纸条（手机自动弹出原生通知）**：`POST http://<服务端>:8795/api/note`
  - Body：`{"message": "早点休息。"}`
- **写入排班**：`POST http://<服务端>:8795/api/shifts/bulk`
  - Body：`{"items": [{"shift_date": "2026-12-28", "raw_label": "白班", "note": ""}], "source": "agent"}`

## 包含功能一览

- 暖亚麻纸 × 暗绯 × 雾金手账风 UI + 4 套秦彻透明真 GIF 动图（待机/忙碌/睡眠/梅菲斯特叼快递）
- 首页「展开详情 v」一键总览面板（位置/天气/电量/步数/心率/睡眠/经期/包裹/待办/排班/家里）
- 独立「生理期」卡片 + 互动月历（「这天开始了 / 结束到这天」按钮、出血量/疼痛/症状标签、排卵期预测）
- 排班月历（点选即改）
- 取件码自动抓取（短信 + 通知栏 + 一键扫短信 + 粘贴识别）
- 小窝家居（可选对接 Home Assistant，默认 deny-by-default 安全门禁）
- 后台小纸条原生通知弹窗（每 90 秒轻量轮询，可替代 WxPusher）
- 桌面小组件
