# AGENT_README — DreamLanding Integration Guide

Concise machine-friendly specification for any AI agent / automation script integrating with a self-hosted DreamLanding server.

## 1. Base URL & Authentication

- Default listen address: `http://<host>:8795` (configured in `server/config.json`).
- Public health check: `GET /health` → `200 {"status": "ok", "service": "dreamlanding"}`.
- All `/api/*` endpoints require header:
  ```http
  Authorization: Bearer <bearer_token>
  Content-Type: application/json
  ```
- Missing/invalid token returns `401 {"error": "unauthorized"}`.
- Request body limit: `2 MiB` JSON object.

## 2. Core Endpoints

### Read Unified Context (Recommended First Call)
- `GET /api/state/summary`
  Returns the clean snapshot for companion awareness (latest report/location label, weather, health summary, pending parcels count, open todos, period summary, shift summary, latest companion note, optional smart home summary).

### Reports (Phone → Server)
- `POST /api/report`
  Ingests a validated telemetry envelope (semantic `location.place`, weather, health snapshot). Triggers optional `home_auto_lights` if enabled and arriving home after sunset.

### Companion Note & Mood
- `GET /api/note` → `{"note": ...}`
- `POST /api/note` — Write a short note shown on the Home card & Widget.
- `POST /api/mood` — Update companion mood/status pose.

### Parcels (Pickup Codes)
- `GET /api/parcels[?status=<status>]` → `{"items": [...], "count": N}`
- `POST /api/parcels` — Manually add a parcel.
- `POST /api/parcels/ingest_sms` — Parse raw courier SMS text (`sms_parser.py`) and insert pickup code (filters bank/login OTP codes).
- `PATCH /api/parcels/{id}` — Update status (e.g. picked up / archived).
- `DELETE /api/parcels/{id}`
- `GET /api/sms_watcher` / `POST /api/sms_watcher/poll` — Inspect or trigger the macOS read-only `chat.db` watcher.

### Todos
- `GET /api/todos[?include_done=0|1]` → `{"items": [...], "count": N}`
- `POST /api/todos`
- `PATCH /api/todos/{id}`
- `DELETE /api/todos/{id}`

### Periods (HealthKit Sync)
- `GET /api/periods` → `{"items": [...], "summary": {...}}`
- `POST /api/periods`
- `POST /api/periods/sync` — Batch sync from HealthKit / Health Connect.
- `DELETE /api/periods/{id}`

### Shifts (Work Schedule)
- `GET /api/shifts[?start=YYYY-MM-DD&end=YYYY-MM-DD]`
- `POST /api/shifts`
- `POST /api/shifts/bulk`
  - **Note (customization example):** The bundled shift codes/colors are just an **example modeled on a hospital doctor roster** (e.g., day shift, night shift, off-night, clinic, rest). Everyone works differently — customize your own shift names, colors, and OCR prompt rules in your fork/config to match your schedule. — Body: `{"items": [...]}`
- `DELETE /api/shifts/{YYYY-MM-DD}`

### Station Geofences
- `GET /api/station_fences`
- `POST /api/station_fences`
- `PATCH /api/station_fences/{id}`
- `DELETE /api/station_fences/{id}`

### Optional Smart Home Extension (Home Assistant)
- `GET /api/extensions/smarthome` — Returns reserved preview slots if `hass.enabled` is false, or live entity states if configured.
- `GET /api/extensions/smarthome/rooms` — Room-grouped view of lights, switches, covers, plus optional pet litter box, robot vacuum, and `client_config` (`vacuum_button_prefix`, `vacuum_default_mode`, `watering_entity_id`). Room definitions live in `hass.rooms_file` (see `server/data/smarthome_rooms.example.json`).
- `POST /api/extensions/smarthome/action` — Body: `{"entity_id": "light.living_room", "service": "turn_on", "data": {}}`
  - Returns `501` if HASS is not configured.
  - Returns `403 {"ok": false, "error": "guard_denied", "reason": ...}` if blocked by `guard_write`.
- `POST /api/extensions/smarthome/all_lights_off` — Body: `{"dry_run": false}`. Turns off every active light and `is_light: true` switch listed in `hass.rooms_file` via `guard_write`.

### Sleep Inference (HealthKit-First, Phone Fallback)
- `GET /api/sleep/status` — Returns current sleep state (`awake` / `probably_asleep` / `asleep`), `is_inferred_state`, `state_since_hm`, `silent_minutes`, `last_night` (HealthKit takes priority whenever available), and `summary_line`.
- `POST /api/sleep/signal` — Body: `{"event": "sleep_start|wake_up|charging_start|charging_end|screen_lock|phone_active", "source": "ios|manual|focus|shortcut", "ts": "<optional ISO-8601>", "metadata": {}}`.
  - See `docs/SHORTCUTS_SLEEP.md` for recommended iOS Shortcuts automations and `sleep` config tuning.

## 3. Configuration Keys (`server/config.json`)

```json
{
  "host": "0.0.0.0",
  "port": 8795,
  "bearer_token": "REPLACE_WITH_YOUR_RANDOM_TOKEN",
  "db_path": "data/dreamlanding.db",
  "debounce_seconds": 30,
  "parcel_archive_days": 7,
  "home_auto_lights": false,
  "branding": {
    "app_name": "DreamLanding",
    "companion_name": "Companion",
    "user_name": "User"
  },
  "hass": {
    "enabled": false,
    "base_url": "http://127.0.0.1:8123",
    "token": "REPLACE_WITH_HASS_LONG_LIVED_TOKEN",
    "entities": [],
    "rooms_file": "data/smarthome_rooms.json",
    "vacuum_keyword": "",
    "vacuum_button_prefix": "",
    "vacuum_default_mode": "",
    "watering_entity_id": "",
    "allow_write_domains": ["light", "media_player", "vacuum"],
    "allow_write_entities": [],
    "allow_write_switch_entities": [],
    "entry_light_switches": [],
    "pet_litter_keywords": ["petkit", "litter"],
    "doorbell_keywords": ["doorbell", "entry_cam"],
    "vacuum_reminder_days": 7
  },
  "sms_watcher": {
    "enabled": true,
    "poll_seconds": 12,
    "initial_lookback_hours": 48
  }
}
```

## 4. Prompt / Hook Context Framing (Avoid Model Confusion)

When injecting `GET /api/state/summary` (and `GET /api/sleep/status`) into an AI companion's system prompt or message hook, **always label whose state it is explicitly** so the LLM does not confuse the user's status/location/note with its own:

```text
[User Current State — NOT your own state]
The following telemetry belongs to <user_name> (read-only snapshot from DreamLanding):
- Location: ...
- Weather: ...
- Sleep: ... (source: healthkit | phone_inferred | manual)
- Shifts / Todos / Parcels: ...
- Last note left BY <companion_name> TO <user_name> (updated at <timestamp>): "..."
Do not speak as if you are physically at <user_name>'s location or experiencing their sleep/shift state.
```

## 5. Agent Behavior Guardrails

- Poll `GET /api/state/summary` before replying to time/location/parcel/schedule questions; do not guess stale state.
- Never bypass `guard_write` or add sensitive domains (`lock`, `alarm_control_panel`, `camera`) to allowlists without explicit user consent.
- Keep `bearer_token` and `hass.token` in local `config.json` (gitignored); never print or commit them.
- For iOS branding customization, edit `ios/DreamLanding/Models/AppBranding.swift` instead of scattering hardcoded names across views.
- Verify server changes with `python3 server/test_server.py`.
