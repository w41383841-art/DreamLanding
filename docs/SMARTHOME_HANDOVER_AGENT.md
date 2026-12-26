# 智能家居中枢 · 交接文档（agent 版）

> 写给：接手「给自家也装一套 Home Assistant + AI 接入」的 agent / 会敲命令的那个人
> 配套：《SMARTHOME_HANDOVER_HUMAN.md》（给主人的部分，你可以直接丢给她看）
> 性质：**方法论 + 踩坑清单**。下面凡是写「我们家」的具体数值（IP、实体 id、账号），都是**示例**，不要照抄，按你自己家重探。
> 安全：本文**不含任何账号密码 / Token / 手机号**。都在主人自己的密钥本里。

---

## 0. 技术栈总览（我们家的实例）

```
NAS (Docker, network_mode: host)
  └ Home Assistant (homeassistant/home-assistant:stable)  :8123
      ├ xiaomi_home  (小米官方集成, 中枢网关本地控制)
      ├ roborock (石头扫地机, 官方)
      ├ petkit  (HACS: RobertD502/home-assistant-petkit, 小佩猫厕所)
      ├ HACS   (社区商店, 装 custom_components)
      └ REST / WebSocket API  ← 本机侧调用
本机 (Mac)
  ├ homehub/ (客户端 + 护栏，本仓库对应 server/extensions_smarthome.py)
  │    └ 护栏: 先黑后白，白名单写死
  └ server/ (DreamLanding 本地服务 :8795)
       └ extensions_smarthome.py  (自动开灯 + 扫地提醒 钩子)
```

**核心分工**：
- HA 只做「设备接入 + 状态真相 + 执行」。
- 本机 `homehub` 是给 AI 的工具层（带护栏）。
- 自动化逻辑（到家开灯、扫地提醒）直接写在 DreamLanding 的钩子里。

---

## 1. 部署 Home Assistant（NAS Docker）

### 1.1 前置探测（只读，先做）
```bash
ssh nas   # 端口看各家 NAS；我们的在 SSH 自定义端口
docker version && docker compose version
df -h /volume3                      # 看 Docker Root Dir 所在卷余量
ss -lntp | grep 8123                # 确认端口没被占
```

### 1.2 compose 落点
```
/volume3/docker/homeassistant/docker-compose.yml
/volume3/docker/homeassistant/config/       ← 挂载进容器的 /config
```
要点：
- `network_mode: host`（HA 的 mDNS/discovery 要靠 host 网络）
- `restart: unless-stopped`
- 挂 `./config:/config` + `/etc/localtime:/etc/localtime:ro`
- 镜像锁版本：`homeassistant/home-assistant:stable` 或锁 `2026.x` tag，别让自动升级把你升级坏。
- 国内拉 `ghcr.io` 可能极慢（我们 422MB 层 0.15MB/s 卡了 20+ 分钟）→ 用代理 / 国内镜像加速，或者 `docker load` 本地导入 tar。

### 1.3 首次 onboarding
- mDNS 的 onboarding 接口：`POST /api/onboarding/users`（创建管理员）→ `.../core_config` → `.../analytics` → `.../integration`。
  - ⚠️ `onboarding/integration` **必带 `redirect_uri`**，否则 400。
- **长期令牌只能走 WebSocket 拿**：
  ```json
  {"id":1,"type":"auth/long_lived_access_token","client_name":"...","lifespan":365}
  ```
  走 `POST /api/auth/long_lived_access_token` 是 **404**（没这个 REST 端点）。
- 令牌落盘到主人密钥本（**不进代码**），代码只存路径 + `re.compile(r"eyJ[A-Za-z0-9_\-\.]+")` 抽出来。

### 1.4 位置/时区/国家 —— ⚠️ 必做，不然日落全错
HA 默认 `latitude=0, longitude=0, time_zone=UTC, country=None, currency=EUR, location_name=Home`。
症状：`sun.sun` 的 `next_setting` 是错的 UTC 时间；HA 页面会有 repair → `country_not_configured`。

修（WebSocket命令，**必须带全量字段**，漏字段会被覆盖成默认）：
```json
{"id":1,"type":"config/core/update",
 "latitude": 31.23, "longitude": 121.47, "elevation": 10,
 "time_zone": "Asia/Shanghai", "country": "CN", "currency": "CNY",
 "location_name": "家"}
```
验：
- `GET /api/config` → 字段对
- `GET /api/states/sun.sun` → `next_setting` 是本地真实日落（如 18:28）
- WS `repairs/list_issues` → `issues: []`

> 找经纬度：OSM Nominatim 查城市 → `https://api.open-meteo.com/v1/elevation?latitude=..&longitude=..` 查海拔。焦距城市级别即可。

---

## 2. 设备接入（每条都要主人扫码/给验证码）

| 品牌 | 集成 | 认证 | 踩坑 |
|---|---|---|---|
| 小米 / 米家 | `xiaomi_home`（官方，HA 2024+ 自带） | 小米账号**扫码**（流程内给二维码链接） | 选**中枢网关本地控制**；实体多，很多 `unavailable` 是因为智能开关把灯断电了，**不是集成坏了** |
| 猫厕所（小佩） | HACS → `RobertD502/home-assistant-petkit` | 云端账号密码 | ⚠️ 用**家庭成员/共享成员**账号，别用主人主账号（会挤掉她手机登录）；`pypetkitapi` 能发现共享成员设备；`sensor.petkit_mqtt` 新 entry 时可能 `not_started`，等一会 |
| 扫地机（石头） | `roborock`（官方） | **邮箱验证码**，不认手机号+密码 | 流程会把验证码发到主人邮箱，**要主人转给你** |
| HACS 安装 | 把 HACS 的 custom component 放到 `config/custom_components/hacs/` 后重启 HA（以 HACS 官方文档为准） | HACS 自身的 GitHub 授权 | `custom_components` 需卷可写 |

**离线判定口径**：一个设备「离线」= 它**全部实体**都 `unavailable`。别用实体占比算（一个设备百八十个实体，会让统计失真）。HA `/api/states` 实时态是唯一真相；NAS 上的 `.storage/xiaomi_home/miot_devices/<uid>_cn.dict` 是缓存（尾 32 字节是 sha256，要切尾再 `json.loads`），会滞后，**别信它**。

**实体命名**：小米实体 id 里带 `xiaomi_cn_<did>` / `yeelink_cn_<id>`。跨源 join 别用 did（HA identifiers 里是 `cn_<did>`），用**名称** join 更稳。

**灯光/开关的坑**：智能开关（Yeelight 凌动开关）关掉后，对应 `light.*` 实体变 `unavailable` → **唯一控制面是 `switch.*`**，不是 `light.*`。做「开灯」要打 switch。

### 2.1 仪表盘
- Lovelace dashboard，`url_path` **必须含连字符**（`myhome` 被拒 → 用 `my-home`），URL = `http://NAS:8123/my-home`。
- 用 `dashboard_build.py`（如果带了脚本）生成 config + WS `lovelace/config/save` 写入。
- 同一台电视可能有 3 个 `media_player` 实体（xiaomi_home / dlna_dmr / 其他）→ 选一个，别造成双卡。

---

## 3. 本机接入层（`homehub`）—— 给 AI 的工具 + 安全护栏

文件：本仓库 `server/extensions_smarthome.py`

### 3.1 护栏（先黑后白，黑名单永远赢）

> ⚠️ Phase 5 起护栏已放宽一轮（App 化控制要开灯/窗帘）。下面是**当前**的样子；拿旧版（只有 light/media_player/vacuum）会被 app 的写操作全拒。

- **黑名单** DENY_WRITE_PATTERNS：`<门锁品牌>_`、`lock.*`、`alarm_control_panel.*`、`camera.*`、`climate.*`、`number/select/text.*`、`notify/tts/script/automation/homeassistant.*`
  - `cover.*` 已从 DENY 去掉（窗帘/开窗器可写了）→ 改用 `COVER_SERVICES` 限定：**cover 域只许 open_cover/close_cover/stop_cover/set_cover_position**，且 cover 服务**只挂 cover 实体**（不能拿 cover 服务打 light）
  - `button.*` 改为 `^button\.(?!.*(petkit|<vacuum>))`：白名单放行猫厕所（petkit）与扫地机 5 个快捷指令（`button.<vacuum>_*`），其余 button 仍拒
  - `switch.*` 在 DENY 里 → 靠 switch 窄白名单开口：`ALLOW_WRITE_SWITCH_ENTITIES`（按你家：灯类开关 + 浇花器 `switch.<watering>`），`ALLOW_WRITE_SWITCH_SERVICES = turn_on/turn_off/toggle`
- **白名单**：
  - domain：`light`, `media_player`, `vacuum`, `cover`
  - 实体：`button.*猫厕所清理`、`vacuum.*扫地机`、灯类 switch + 浇花器 switch、若干 cover（窗帘/开窗器）
  - service 白名单：`turn_on/off/toggle/set_brightness/...` + `open_cover/close_cover/stop_cover/set_cover_position`
- 读（查状态）不受白名单限制，但门铃/摄像头类**只准读传感器**（实测 `lock.*` / `camera.*` 写 → 403）。
- `guard_write(entity_id, service) -> (allowed, reason)`；批量接口同样逐条过护栏。

**设计原则**：安全写死在代码里，不是靠 prompt 约束。任何「非白名单写」直接拒。**门锁/门铃/摄像头永远只读。**

### 3.1.1 智能家居 API（Phase 5 新增，给 App / 前端调）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/extensions/smarthome` | 总览（灯 / 猫 / 扫地机 / 余量…） |
| GET | `/api/extensions/smarthome/rooms` | **按房间分组**：灯（按房间分组）、keys（灯类 switch）、covers（窗帘/开窗器） |
| POST | `/api/extensions/smarthome/action` | 单条 `{entity_id, service, service_data}`；也支持 batch `{"actions":[...]}` |
| POST | `/api/extensions/smarthome/all_lights_off` | 一键全关灯（`all_lights_off(config, dry_run=False)`） |

- 房间离线数据落盘：`server/data/smarthome_rooms.json`（<N> 房间 / <N> lights / <N> keys / <N> covers），`_FALLBACK_*` 与之同步。
- `set_cover_position` 的 `service_data={"position": 0..100}` **原样透传**给 HA，护栏已含该服务。
- 验收：8795 重启后真跑 — rooms <N> 房间 / <N> 灯、all_lights_off dry_run 生效、对抗 lock./camera. 403 通过。

### 3.2 客户端
`client.py`：REST 封装（`GET /api/states`、`POST /api/services/<domain>/<service>`）；WS 可选（订阅事件、`repairs/list_issues` 等 REST 没有的）。

---

## 4. 自动化（DreamLanding ⇄ HA）

文件：`server/extensions_smarthome.py`

### 4.1 到家自动开灯 `auto_lights_on_arrival(config)`
- 入口开关：`ENTRY_LIGHT_SWITCHES`（4 个 switch，唯一控制面）：
  - 玄关筒灯、玄关筒灯2、玄关吊灯、壁灯
- 逻辑：
  1. 日落？`sun.sun` state == `below_horizon`，或 `next_setting` 已过 → 否则 `skipped=before_sunset`
  2. 逐个 `GET /api/states/<switch>`：**on → 记 already_on 不操作**（家里可能有别人在！）
  3. off → `POST /api/services/switch/turn_on`
- 幂等：同 report_id 重放去重，不重复开灯；离家 `left_home` 不开灯。
- 容错：HA 超时/挂了 → 吞异常，**绝不拖垮上报**（钩子不抛异常）。

### 4.2 扫地提醒（`_vacuum_clean_info`）
- 数据源：石头 `sensor.*last_clean_end`（ISO 时间）→ 算「上次打扫距今 N 天」
- `VACUUM_REMINDER_DAYS = 7`；`clean_overdue = days >= 7`
- 超期时在状态摘要里给一句「上次打扫 N 天前，先清杂物再启动扫地机」
- 无数据 / 解析失败 → 返回空 info，不报错

### 4.3 验收（必须在 mock 上跑完整套）
- e2e：单位→家触发 → 4 次 `switch/turn_on`；重放去重；离家不开灯
- 对抗：未日落 skipped；混合状态只开 off；HA 超时钩子吞异常；非白名单 switch 被 deny
- 回归：`python3 -m unittest test_server -v`
- 全部 PASS 记入项目审计记录

---

## 4.5 Phase 5 · App 化控制（把「能看」变成「能点」）

> 前面 §3/§4 是「AI 能读能控」；这一节是**给人用的那颗按钮**：主人自己手机上点，不再切米家/石头/小佩的 App。
> 我们做在自家 iOS App（DreamLanding）的「智能家居」页（`ios/DreamLanding/Views/SmartHomeView.swift`），后端就是 §3.1.1 那 4 个接口。

### 4.5.1 控制面清单（我们家的形状，按你家改）

| 卡 | 内容 |
|---|---|
| 灯光 | 显示「哪些房间灯还开着」；底部「全开」「全关」；展开按房间分组，每间可单独开/关 |
| 窗帘 / 开窗器 | 每扇一行「开 / 关」+ **百分比滑块 0–100**（`set_cover_position`）；主卡「窗帘 全开/全关」「窗户 全开/全关」 |
| 猫厕所 | 在线 / 维护中 + 猫砂余量 / 重量 / `sand_lack`；「立即清理」「维护模式（加猫砂用）」 |
| 扫地机 | state / battery / 所在房间；「一键清洁」5 格（先扫后拖★ / 全屋扫拖 / 精细慢拖 / 强力扫地 / 深度清洁）+ 回充 return_to_base；卡片右上角有**星星快捷按钮**直接按星标默认模式（先扫后拖） |
| 浇花器 | `<位置>` `switch.<watering>` Toggle |

### 4.5.2 踩坑（都是这轮真踩的）

1. **窗帘不要做「开/关/停」三键**。主人说的是「米家里拖滑块才有 39%」→ 做 `开 + 关 + 百分比滑块`（`set_cover_position`），服务端 `trigger_smarthome_action` **原样透传** `service_data`。
2. **扫地机的模式按钮是 `button.*` 实体**（`button.<vacuum>_*`），不是 service。App 里是「按一下实体」而不是调 service；5 个都要在服务端 `_FALLBACK` 放行清单里，否则被护栏挡下。
3. **「先扫后拖」要放第一位 + 星标**（主人最爱用）；UI 里标签要让人看懂（星星下有「按星标」字样 + 提示条）。
4. **灯光主卡要显示「开着灯的房间名」**，不是只给一个总数 —— 主人在家想知道「哪个房间还亮着」。
5. **每次写操作后 reload**，失败原因落 `errorMsg`；忙碌时 `busyID != nil` 防连点。
6. **房间分组数据落盘** `server/data/smarthome_rooms.json`（<N> 房间 / <N> lights / <N> keys / <N> covers），`_FALLBACK_*` 与之同步；`GET /rooms` 直接读它。
7. 验收：`xcodebuild -scheme DreamLanding -destination ... build` → BUILD SUCCEEDED；服务端 8795 重启后真跑 rooms / all_lights_off / 对抗 lock./camera. 403。

---

## 5. 踩坑清单（可直接当 checklist）

1. `POST /api/auth/long_lived_access_token` → 404，**只能 WS**。
2. `onboarding/integration` 必带 `redirect_uri`。
3. 国内拉 ghcr 镜像极慢 → 代理/镜像源/本地 load。
4. **HA 位置没设 → lat=0/lon=0/UTC**，`sun.sun` 全错 → 「日落开灯」永远不会按你家的天黑来。修用 `config/core/update`（全量字段）。
5. `repairs/list_issues` 的 `country_not_configured` 就是「让你设置位置」的提醒来源。
6. 智能开关断电 → 对应 `light.*` unavailable，控制要打 `switch.*`。
7. 猫厕所：别用主账号登（挤掉主人手机），用家庭成员账号。
8. 石头：只认邮箱验证码。
9. 小米实体 id 与别的源 join 用**名称**，别用 did（`cn_<did>` 前缀）。
10. xiaomi_home 离线统计别信 `.storage` 的 dict 缓存（滞后期与实时数对不上）。
11. Lovelace `url_path` 必须含 `-`。
12. 电视多 `media_player` 会双卡。
13. 「已开的灯不重复开」是**业务要求**（家里可能有人），不是可选优化。
14. 在 HA 页面上**用 WS 发 config/core/update 空 payload 探测**是危险动作：会返回 success 且可能把字段重置——探测别用这个。
15. 智能开关一关 → `light.*` 离线 → **App 的灯走的是 `switch.*`**（`ALLOW_WRITE_SWITCH_ENTITIES` 白名单），不是 light。
16. 扫地机快捷模式 = `button.*` 实体（`button.<vacuum>_*`）→ 护栏 `button.*` 用负向前瞻放行 petkit 与扫地机，别写死成「只放猫厕所」。
17. 窗帘百分比 = `set_cover_position` + `service_data={"position": 0..100}`；`COVER_SERVICES` 限定 cover 域，别把 cover 服务挂到 light 上。
18. 自动化「到家一直算在家」→ 定位触发会反复触发，我们**把到家开灯关了**（`home_auto_lights=false`）。别指望一条逻辑捋清居住环境；要留就加**只跑一次**的门闩。

---

## 6. 给主人的自动化建议（不是清单，是一句方法）

> 我们最后只做了两件自动化：**天黑回家开灯**、**每周扫地提醒**。
> 建议：
> - 先问主人「你最近懒得做什么 / 忘了什么」→ 那就是该自动化的。
> - 每条自动化入库前问三句：①触发条件是什么 ②有没有并发/家人情况要判断 ③失败会不会扰民。
> - 写完先在 mock 上跑对抗（未满足条件不动作、已满足不重复、依赖挂了不拖垮）。
> - **别炫技**：自动化越少越靠谱。

---

## 7. 目录/文件索引（我们家的，路径按各家改）

| 路径 | 内容 |
|---|---|
| `server/extensions_smarthome.py` | 客户端 + 护栏（guard_write） |
| `server/extensions_smarthome.py` | 自动化钩子 |
| `server/config.example.json` → `hass` | base_url + token_file（**无密钥**，照着填本地 config） |

## 8. 你家要改的东西（清单一览）

- [ ] NAS 地址 / SSH 端口 / compose 目录
- [ ] HA 端口与令牌（放密钥本）
- [ ] HA 位置：经纬度 / 时区 / 国家 / 货币 / 位置名
- [ ] 接入哪些设备（米家 / 品牌）
- [ ] 白名单：哪些实体允许写（**门锁/门铃/摄像头必须拒**）
- [ ] 自动化：做什么、触发条件、是否要判断家人状态
- [ ] 仪表盘：按房间怎么排
