# DreamLanding × QINGANEW 接入备忘（2026-12-26）

## 1. 当前已跑通服务
- **DreamLanding 服务端（Mac mini）**：`http://100.127.149.116:8795`
  - 配置文件：`server/config.json`（含 `bearer_token`，权限 600，不进 git）
  - 米家房间配置：`server/data/smarthome_rooms.json`
- **Home Assistant（Linux `qinganew-host`）**：`http://100.127.244.36:8123`（局域网 `http://192.168.1.3:8123`）
  - 部署目录：`odyssey@100.127.244.36:~/homeassistant`
  - 已装小米官方 `ha_xiaomi_home` v0.5.0，已导入 293 个实体（`-的家`）
- **小米 17 安卓客户端 v3**：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 主题：暖亚麻纸 × 暗绯 × 雾金 + 4 张 Q 版秦彻透明贴纸
  - v3 修复：首页天气字段解析（`temp`/`feels_like`/`temp_min`/`temp_max`/`condition`）、Q 版戳一戳缩放+左右晃动+气泡反应

## 2. 给 `ga-api-server`（Linux `QINGANEW`）接入的 3 个接口
全部带 Header：`Authorization: Bearer <config.json 的 bearer_token>`

1. **读宁儿实时状态（prompt hook，建议缓存 30s）**
   - `GET http://100.127.149.116:8795/api/state/summary`
   - 必须明确标注 `[宁儿的实时状态 — 只读，不是你自己的状态]`
2. **微信收到排班时写入**
   - `POST http://100.127.149.116:8795/api/shifts/bulk`
   - Body：`{"items": [{"shift_date": "2026-12-27", "raw_label": "白班", "note": ""}], "source": "wechat"}`
3. **主动发小纸条到手机首页/桌面小组件**
   - `POST http://100.127.149.116:8795/api/note`
   - Body：`{"message": "..."}`

## 3. 待明天续做
- **Mac mini `launchd` 开机自启**：保证 Mac mini 重启后 8795 服务自动起来
- **待办工作台 ↔ `/api/todos` 双向同步**：确认工作台路径后对接
- **微信 `QINGANEW` 接入上述 3 个接口**
- **智能灯**：后续添置带「蓝牙 Mesh 网关」的设备后，卧室灯/客厅灯即可全部上线
