# iOS Shortcuts Guide: Phone-Based Sleep Inference (No Watch Required)

DreamLanding supports **HealthKit-first, phone-inference fallback** sleep tracking.
When you don't wear an Apple Watch, the server infers your sleep/wake state from:

1. **In-app signals** — Opening DreamLanding automatically sends `phone_active`. Manual quick buttons (**Sleep** / **Wake**) on the Health card send `sleep_start` / `wake_up` with `source: "manual"`.
2. **Nighttime inactivity** — If no phone activity occurs for `inactivity_minutes` (default `45`) inside the configured night window (`22:30`–`05:00`), the server marks your state as `probably_asleep`.
3. **Optional iOS Shortcuts Automations** (recommended for highest accuracy).

---

## Endpoint & Auth

- **URL**: `POST http://<your-server>:8795/api/sleep/signal`
- **Headers**:
  - `Authorization: Bearer <your_bearer_token>`
  - `Content-Type: application/json`
- **Request Body**:
  ```json
  {
    "event": "sleep_start",
    "source": "focus"
  }
  ```

### Supported `event` values

| `event` | Recommended `source` | Meaning |
| --- | --- | --- |
| `sleep_start` | `focus` or `manual` | Starts an explicit sleep session (e.g., Sleep Focus turns ON) |
| `wake_up` | `focus` or `manual` | Closes the sleep session and records duration (e.g., Sleep Focus turns OFF / Morning alarm stopped) |
| `charging_start` | `shortcut` | Phone plugged in — used as a stronger anchor during the night window |
| `charging_end` | `shortcut` | Phone unplugged — treated as wake/activity signal |
| `screen_lock` | `shortcut` | Screen locked (optional) |
| `phone_active` | `ios` or `shortcut` | Any phone usage; brief wakes (`<= brief_wake_max_minutes`, default `15 min`) won't break a sleep session |

> Optional fields: `"ts"` (ISO-8601 timestamp string) and `"metadata"` (JSON object).

---

## Recommended Automations (iOS Shortcuts App)

Open **Shortcuts → Automation → + → Create Personal Automation** and configure **Run Immediately** (disable "Ask Before Running"):

1. **When Sleep Focus turns ON**
   - Action: **Get Contents of URL**
   - Method: `POST`
   - URL: `http://<your-server>:8795/api/sleep/signal`
   - Headers: `Authorization: Bearer <token>`, `Content-Type: application/json`
   - Body (JSON): `{"event": "sleep_start", "source": "focus"}`

2. **When Sleep Focus turns OFF** *(or "When Wake-Up Alarm is Stopped")*
   - Same URL & headers
   - Body (JSON): `{"event": "wake_up", "source": "focus"}`

3. *(Optional)* **When Charger is Connected**
   - Body (JSON): `{"event": "charging_start", "source": "shortcut"}`

4. *(Optional)* **When Charger is Disconnected**
   - Body (JSON): `{"event": "charging_end", "source": "shortcut"}`

---

## Check Current Sleep Status

```bash
curl -H "Authorization: Bearer <token>" \
  http://<your-server>:8795/api/sleep/status
```

Response includes `state` (`awake` / `probably_asleep` / `asleep`), `is_inferred_state`, `state_since_hm`, `silent_minutes`, `last_night` (HealthKit takes priority whenever available), and `summary_line`.

---

## Tuning (`server/config.json`)

```json
"sleep": {
  "enabled": true,
  "night_start_hour": 22,
  "night_start_minute": 30,
  "night_end_hour": 5,
  "night_end_minute": 0,
  "inactivity_minutes": 45,
  "brief_wake_max_minutes": 15,
  "min_session_minutes": 60,
  "max_open_session_hours": 20,
  "recent_lookback_hours": 36
}
```
