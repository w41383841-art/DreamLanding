# DreamLanding

A self-hosted **iOS + Python companion dashboard** designed to connect your phone, daily life, and your own AI companion (via any chat client — WeChat, Feishu/Lark, Telegram, Discord, or custom agent frameworks).

**Zero vendor lock-in. Zero cloud relay required. Pure Python stdlib backend + native SwiftUI iOS & WidgetKit app.**

> **For AI Agents:** See [`AGENT_README.md`](./AGENT_README.md) for exact HTTP endpoints, auth, payload schemas, and integration guidelines.
> **For Android Builders:** See [`docs/PLATFORM_DIFFERENCES_IOS_ANDROID.md`](./docs/PLATFORM_DIFFERENCES_IOS_ANDROID.md) for the iOS vs Android architecture comparison.

---

## Screenshots

| Home & Status Dashboard | Todos |
| :---: | :---: |
| ![Home](docs/screenshots/01_home_pink_clean.png) | ![Todos](docs/screenshots/02_todos.png) |

| Period Tracking | Parcels & Pickup Codes |
| :---: | :---: |
| ![Periods](docs/screenshots/03_periods.png) | ![Parcels](docs/screenshots/05_parcels.png) |

> *Note: Personal avatar/chibi artwork in `ios/` has been replaced with neutral placeholder PNGs in this public repo so you can drop in your own companion illustrations. All screenshots above have location details excluded.*

---

## Features

- **Companion Status & Notes (`GET /api/state/summary`, `POST /api/note`)** — Show your companion's current status, greeting note, mood, and poke responses on both the Home screen and WidgetKit home screen widget / Dynamic Island.
- **Privacy-First Location & Weather** — Geofencing and significant-location updates resolve to **semantic place labels on device** (no raw GPS coordinates leave your phone), paired with live weather data.
- **Parcels & Pickup Codes (`POST /api/parcels`, `POST /api/parcels/ingest_sms`)** — Track courier pickup codes with automatic OTP filtering. On macOS, an optional read-only `~/Library/Messages/chat.db` watcher ingests forwarded courier SMS automatically.
- **Todos (`GET/POST/PATCH/DELETE /api/todos`)** — Lightweight daily task list synced with your companion.
- **Periods & HealthKit Sync (`GET/POST /api/periods`, `POST /api/periods/sync`)** — Bidirectional Apple HealthKit menstrual flow sync plus read-only steps/sleep/heart-rate snapshots.
- **Phone-Based Sleep Inference (`GET /api/sleep/status`, `POST /api/sleep/signal`)** — HealthKit-first, phone-inference fallback (no watch required). Supports in-app active pings, manual Sleep/Wake buttons, nighttime inactivity inference, and optional iOS Shortcuts automations; see [`docs/SHORTCUTS_SLEEP.md`](./docs/SHORTCUTS_SLEEP.md).
- **Shift Schedule (`GET/POST /api/shifts`, `POST /api/shifts/bulk`)** — Dynamic weekly/multi-week roster storage with on-device Vision OCR parsing. *(Ships with a **doctor/hospital shift schedule** as an example; edit the labels/colors to fit your own job.)*
- **Optional Smart Home (`GET /api/extensions/smarthome`, `GET /api/extensions/smarthome/rooms`, `POST /api/extensions/smarthome/all_lights_off`)** — Config-driven Home Assistant adapter (room template at `server/data/smarthome_rooms.example.json`) with a deny-by-default write guardrail (`guard_write`), room-grouped lights/covers, see [`docs/SMARTHOME_HANDOVER_AGENT.md`](./docs/SMARTHOME_HANDOVER_AGENT.md) (for the agent/engineer) and [`docs/SMARTHOME_HANDOVER_HUMAN.md`](./docs/SMARTHOME_HANDOVER_HUMAN.md) (for the home owner).
- **Fully Rebrandable** — All companion names, tab titles, copy, bundle IDs, and App Groups live in one file: [`ios/DreamLanding/Models/AppBranding.swift`](./ios/DreamLanding/Models/AppBranding.swift).

---

## Architecture

```text
iPhone (SwiftUI + WidgetKit + HealthKit + Vision OCR)
        │  HTTPS / Tailscale / LAN (Bearer Token)
        ▼
Self-Hosted Python Server (stdlib only, SQLite)
        ├── /api/state/summary  ──► Any AI Agent / Bot / Chat Client
        ├── /api/note           ◄── Companion leaves a note
        ├── /api/parcels        ◄── macOS chat.db watcher / iOS Shortcut / Agent
        └── /api/extensions/smarthome ──► Optional Home Assistant (HASS)
```

---

## Quick Start

### 1. Server (Python 3 stdlib, no pip dependencies)

```bash
cd server
cp config.example.json config.json
```

Edit `server/config.json`:
- Replace `bearer_token` with a strong random token.
- Adjust `host` / `port` (default `0.0.0.0:8795`).
- Optional: configure `hass` if you use Home Assistant, or leave `"enabled": false`.
- Optional: configure `sms_watcher` if running on a Mac with iPhone Text Message Forwarding enabled (requires Full Disk Access for your Python binary).

Run tests and start the server:

```bash
python3 test_server.py
./run.sh
```

### 2. iOS App (Xcode)

1. Open `ios/DreamLanding.xcodeproj` in Xcode.
2. Customize names, copy, Bundle ID, and App Group ID in `ios/DreamLanding/Models/AppBranding.swift` (and update the matching identifiers in `Info.plist` / entitlements / Xcode Signing & Capabilities).
3. Replace the placeholder PNGs in `ios/DreamLanding/Assets.xcassets` and `ios/DreamLandingWidget/Assets.xcassets` with your own artwork.
4. Build and install to your iPhone (free personal Apple ID supports 7-day signing; paid developer account supports 1 year).
5. In the app Settings, enter your server base URL and `bearer_token`.

---

## Privacy & Security Notes

- `server/config.json`, SQLite databases, logs, and tokens are excluded via `.gitignore`.
- All API routes except `/health` require `Authorization: Bearer <token>`.
- Smart home write actions are **deny-by-default**: sensitive domains (`lock`, `alarm_control_panel`, `camera`, `cover`, `climate`, `switch`, etc.) are blocked unless explicitly allowlisted in `config.json`.
- Never commit personal tokens, real addresses, or private database files.

---

## Credits & License

- Core perception envelope validation and semantic diff design (`ok` / `no_data` / `denied` / `unavailable`) references [`teleport-computer/perceptkit`](https://github.com/teleport-computer/perceptkit) (Apache-2.0) for design inspiration only (no source code copied).
- Android notification-listener concept noted in `docs/PLATFORM_DIFFERENCES_IOS_ANDROID.md` references [`sloth-express`](https://github.com/topics/sloth-express) for design inspiration only (no source code copied).
- All server and iOS code in this repository is standalone, created by **Mengmengstar**, and licensed under the [PolyForm Noncommercial License 1.0.0](./LICENSE) (**non-commercial use only**; attribution and license notice required when reusing or redistributing).
- Personal avatars/chibi assets in `Assets.xcassets` have been replaced with neutral placeholder images, and screenshots in `docs/screenshots/` have location information removed.
