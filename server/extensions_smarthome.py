"""Optional Home Assistant (HASS) smart home extension adapter (stdlib only).

All entity allowlists, denylists, arrival light switches, and keyword matchers
are read from ``config["hass"]`` so no device IDs or local paths are hardcoded.
"""

from __future__ import annotations

import json
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

_TOKEN_RE = re.compile(r"eyJ[A-Za-z0-9_\-\.]+")

# Default conservative write guardrail (deny-by-default; denylist always wins).
_DEFAULT_DENY_PATTERNS = (
    r"^lock\.",
    r"^alarm_control_panel\.",
    r"^camera\.",
    r"^cover\.",
    r"^climate\.",
    r"^switch\.",
    r"^number\.",
    r"^select\.",
    r"^text\.",
    r"^button\.",
    r"^notify\.",
    r"^tts\.",
    r"^script\.",
    r"^automation\.",
    r"^homeassistant\.",
)
_DEFAULT_ALLOW_DOMAINS = ("light", "media_player", "vacuum")
_DEFAULT_ALLOW_SWITCH_SERVICES = ("turn_on", "turn_off", "toggle")
_DEFAULT_ALLOW_SERVICES = (
    "turn_on",
    "turn_off",
    "toggle",
    "set_brightness",
    "set_color_temp",
    "set_color",
    "set_hs",
    "set_effect",
    "media_play",
    "media_pause",
    "media_stop",
    "volume_set",
    "volume_mute",
    "press",
    "start",
    "stop",
    "return_to_base",
)
_DEFAULT_VACUUM_REMINDER_DAYS = 7
_DEFAULT_LITTER_KEYWORDS = ("litter", "cat_toilet", "pet_toilet")
_DEFAULT_DOORBELL_KEYWORDS = ("doorbell", "entry_cam")

DEFAULT_PREVIEW_SLOTS: List[Dict[str, Any]] = [
    {
        "entity_id": "light.living_room",
        "name": "客厅主灯",
        "domain": "light",
        "state": "reserved",
        "unit": "",
        "icon": "lightbulb.fill",
    },
    {
        "entity_id": "climate.bedroom",
        "name": "卧室空调",
        "domain": "climate",
        "state": "reserved",
        "unit": "°C",
        "icon": "thermometer.medium",
    },
    {
        "entity_id": "scene.back_home",
        "name": "回家模式",
        "domain": "scene",
        "state": "reserved",
        "unit": "",
        "icon": "sparkles",
    },
]


def _hass_cfg(config: Optional[Dict[str, Any]]) -> Dict[str, Any]:
    if not isinstance(config, dict):
        return {}
    raw = config.get("hass")
    return raw if isinstance(raw, dict) else {}


def _str_tuple(raw: Any, default: tuple[str, ...]) -> tuple[str, ...]:
    if isinstance(raw, (list, tuple)):
        items = tuple(str(x).strip() for x in raw if str(x).strip())
        return items
    return default


def _entry_light_switches(config: Optional[Dict[str, Any]]) -> List[tuple[str, str]]:
    """Read arrival light switches from hass.entry_light_switches.

    Supports either ``[{"name": "Hallway", "entity_id": "switch.xxx"}]``
    or ``[["Hallway", "switch.xxx"]]``.
    """
    raw = _hass_cfg(config).get("entry_light_switches")
    out: List[tuple[str, str]] = []
    if not isinstance(raw, list):
        return out
    for item in raw:
        if isinstance(item, dict):
            eid = str(item.get("entity_id") or "").strip()
            name = str(item.get("name") or eid).strip()
            if eid:
                out.append((name, eid))
        elif isinstance(item, (list, tuple)) and len(item) >= 2:
            name = str(item[0] or "").strip()
            eid = str(item[1] or "").strip()
            if eid:
                out.append((name or eid, eid))
    return out


def guard_write(
    entity_id: str,
    service: str,
    config: Optional[Dict[str, Any]] = None,
) -> tuple[bool, str]:
    """Write-action guardrail (denylist always wins over allowlist)."""
    eid = (entity_id or "").strip()
    if not eid:
        return False, "deny: empty entity_id"

    hass = _hass_cfg(config)
    deny_patterns = _str_tuple(hass.get("deny_write_patterns"), _DEFAULT_DENY_PATTERNS)
    allow_domains = _str_tuple(hass.get("allow_write_domains"), _DEFAULT_ALLOW_DOMAINS)
    allow_entities = _str_tuple(hass.get("allow_write_entities"), ())
    allow_switch_entities = _str_tuple(hass.get("allow_write_switch_entities"), ())
    allow_services = _str_tuple(hass.get("allow_write_services"), _DEFAULT_ALLOW_SERVICES)
    allow_switch_services = _str_tuple(
        hass.get("allow_write_switch_services"), _DEFAULT_ALLOW_SWITCH_SERVICES
    )

    for pattern in deny_patterns:
        # Allow explicitly whitelisted entities to bypass the broad ^switch\. / ^button\. rule.
        if eid in allow_switch_entities and pattern == r"^switch\.":
            continue
        if eid in allow_entities and pattern == r"^button\.":
            continue
        if re.search(pattern, eid, re.IGNORECASE):
            return False, f"deny: pattern {pattern}"

    if service and service not in allow_services:
        return False, f"deny: service '{service}' not allowed"
    if eid in allow_switch_entities and service and service not in allow_switch_services:
        return False, f"deny: service '{service}' not allowed for switch entity"

    dom = eid.split(".", 1)[0]
    if dom in allow_domains or eid in allow_entities or eid in allow_switch_entities:
        return True, "allow"
    return False, f"deny: domain '{dom}' not in allowlist"


def _resolve_token(hass: Dict[str, Any]) -> str:
    """Resolve HASS token from config or external token_file (zero hardcoded secrets)."""
    tok = str(hass.get("token", "")).strip()
    if tok:
        return tok
    tf = str(hass.get("token_file", "")).strip()
    if tf:
        try:
            text = Path(tf).expanduser().read_text(encoding="utf-8")
        except OSError:
            return ""
        m = _TOKEN_RE.search(text)
        return m.group(0) if m else ""
    return ""


def _now_iso() -> str:
    return datetime.now().isoformat(timespec="seconds")


def home_snapshot(config: Dict[str, Any]) -> Dict[str, Any]:
    """Read-only home state snapshot for context awareness. Never raises."""
    if not is_hass_configured(config):
        return {"ok": False, "error": "hass_not_configured"}
    hass = _hass_cfg(config)
    base_url = str(hass["base_url"]).strip()
    token = _resolve_token(hass)
    try:
        states = _hass_request(base_url, token, "/api/states", method="GET")
    except (HTTPError, URLError, TimeoutError, ValueError) as exc:
        return {"ok": False, "error": f"hass_unreachable: {exc}"}
    if not isinstance(states, list):
        return {"ok": False, "error": "unexpected_states_payload"}

    by_id = {str(s.get("entity_id", "")): s for s in states if isinstance(s, dict)}
    litter_keywords = tuple(
        k.lower() for k in _str_tuple(hass.get("pet_litter_keywords"), _DEFAULT_LITTER_KEYWORDS)
    )
    doorbell_keywords = tuple(
        k.lower() for k in _str_tuple(hass.get("doorbell_keywords"), _DEFAULT_DOORBELL_KEYWORDS)
    )
    try:
        reminder_days = int(hass.get("vacuum_reminder_days", _DEFAULT_VACUUM_REMINDER_DAYS))
    except (TypeError, ValueError):
        reminder_days = _DEFAULT_VACUUM_REMINDER_DAYS

    def _st(eid: str) -> Any:
        s = by_id.get(eid)
        return None if s is None else s.get("state")

    def _fg(eid: str) -> Any:
        s = by_id.get(eid)
        if not s:
            return None
        a = s.get("attributes") if isinstance(s.get("attributes"), dict) else {}
        return a.get("friendly_name")

    lights_on: List[str] = []
    lights_total = 0
    for eid, s in by_id.items():
        if not eid.startswith("light."):
            continue
        fn = str((s.get("attributes") or {}).get("friendly_name") or "")
        if "指示灯" in fn or "_indicator" in eid.lower() or "_s_3_indicator" in eid.lower():
            continue
        lights_total += 1
        if str(s.get("state")) == "on":
            lights_on.append(fn or eid)

    snapshot: Dict[str, Any] = {
        "ok": True,
        "generated_at": _now_iso(),
        "lights": {"total": lights_total, "on": len(lights_on), "on_names": lights_on[:10]},
        "counts": {
            "switches_on": sum(
                1 for e in by_id if e.startswith("switch.") and str(by_id[e].get("state")) == "on"
            ),
            "sensors": sum(1 for e in by_id if e.startswith("sensor.")),
        },
    }
    sun_attrs = ((by_id.get("sun.sun") or {}).get("attributes") or {}) if by_id.get("sun.sun") else {}
    snapshot["sun"] = {
        "state": _st("sun.sun"),
        "next_rising": sun_attrs.get("next_rising"),
        "next_setting": sun_attrs.get("next_setting"),
    }

    for eid in by_id:
        if eid.startswith("media_player.") and (
            "tv" in eid.lower() or "电视" in str(_fg(eid) or eid)
        ):
            snapshot["tv"] = {"entity_id": eid, "name": _fg(eid), "state": _st(eid)}
            break

    for eid in by_id:
        if eid.startswith("vacuum."):
            snapshot["vacuum"] = {"entity_id": eid, "name": _fg(eid), "state": _st(eid)}
            snapshot["vacuum"].update(_vacuum_clean_info(by_id, reminder_days))
            break

    pets: Dict[str, Any] = {}
    for eid, s in by_id.items():
        low = eid.lower()
        if any(k in low for k in litter_keywords) and (
            low.startswith("sensor.") or low.startswith("binary_sensor.")
        ):
            pets[eid] = {
                "name": _fg(eid),
                "state": str(s.get("state")),
                "unit": ((s.get("attributes") or {}).get("unit_of_measurement") or ""),
            }
    if pets:
        snapshot["petkit"] = pets
        snapshot["petkit_summary"] = _petkit_summary(pets)

    windows_info, curtains_info = _covers_summary(by_id)
    if windows_info["total"] > 0:
        snapshot["windows"] = windows_info
    if curtains_info["total"] > 0:
        snapshot["curtains"] = curtains_info

    doorbell: Dict[str, Any] = {}
    doorbell_battery: Optional[int] = None
    doorbell_sd: Optional[str] = None
    for eid, s in by_id.items():
        low = eid.lower()
        if any(k in low for k in doorbell_keywords) and (
            low.startswith("event.") or low.startswith("sensor.")
        ):
            unit = ((s.get("attributes") or {}).get("unit_of_measurement") or "")
            st_val = str(s.get("state"))
            doorbell[eid] = {"name": _fg(eid), "state": st_val, "unit": unit}
            if "battery_level" in low or "battery" in low:
                try:
                    doorbell_battery = int(round(float(st_val)))
                except (TypeError, ValueError):
                    pass
            elif "sdcard_status" in low or "sd_status" in low:
                doorbell_sd = st_val
    if doorbell:
        snapshot["doorbell"] = doorbell
    if doorbell_battery is not None or doorbell_sd is not None:
        snapshot["doorbell_summary"] = {
            "battery": doorbell_battery,
            "sd_status": doorbell_sd,
        }
    return snapshot


def _petkit_summary(pets: Dict[str, Any]) -> Dict[str, Any]:
    """Summarize smart litter box entities into card/detail-ready fields."""

    def _find_state(*keywords: str, domain: str = "") -> Optional[str]:
        for eid, info in pets.items():
            low = eid.lower()
            if domain and not low.startswith(domain + "."):
                continue
            if all(k in low for k in keywords):
                return str(info.get("state") or "")
        return None

    def _to_int(val: Optional[str]) -> Optional[int]:
        if val is None or val in ("", "unknown", "unavailable", "None"):
            return None
        try:
            return int(round(float(val)))
        except ValueError:
            return None

    err = _find_state("error", domain="sensor")
    if err in ("unknown", "unavailable", "none", "None", "ok", ""):
        err = None
    for eid, info in pets.items():
        if eid.lower().startswith("sensor.") and eid.lower().endswith("_error"):
            st = str(info.get("state") or "")
            err = None if st in ("unknown", "unavailable", "none", "None", "ok", "") else st
            break

    wastebin_filled = _find_state("wastebin_filled", domain="binary_sensor") == "on"
    sand_lack = _find_state("sand_lack", domain="binary_sensor") == "on"
    occupied = _find_state("toilet_occupied", domain="binary_sensor") == "on"
    state = _find_state("max2_state", domain="sensor") or _find_state("_state", domain="sensor")
    litter_level = _to_int(_find_state("litter_level", domain="sensor"))
    litter_weight = _find_state("litter_weight", domain="sensor")
    n50_days = _to_int(_find_state("n50_left_days", domain="sensor"))
    n60_days = _to_int(_find_state("n60_left_days", domain="sensor"))
    last_used_by = _find_state("last_used_by", domain="sensor")
    if last_used_by in ("unknown", "unavailable", "None", ""):
        last_used_by = None
    times_used = _to_int(_find_state("times_used", domain="sensor"))

    alerts: List[str] = []
    if wastebin_filled or (err and "bin is full" in err.lower()):
        alerts.append("集便仓满")
    if sand_lack:
        alerts.append("缺砂")
    if (n50_days is not None and n50_days <= 0) or (n60_days is not None and n60_days <= 0):
        alerts.append("除臭到期")
    elif (n50_days is not None and n50_days <= 3) or (n60_days is not None and n60_days <= 3):
        alerts.append("除臭快到期")
    if err and "bin is full" not in err.lower() and not alerts:
        alerts.append("异常")

    return {
        "state": state,
        "error": err,
        "occupied": occupied,
        "wastebin_filled": wastebin_filled,
        "sand_lack": sand_lack,
        "litter_level": litter_level,
        "litter_weight": litter_weight,
        "n50_days": n50_days,
        "n60_days": n60_days,
        "last_used_by": last_used_by,
        "times_used": times_used,
        "alerts": alerts,
    }


def _covers_summary(by_id: Dict[str, Any]) -> tuple[Dict[str, Any], Dict[str, Any]]:
    """Split cover.* entities into window openers and curtains."""
    win_items: List[Dict[str, Any]] = []
    win_open_names: List[str] = []
    cur_items: List[Dict[str, Any]] = []
    cur_unavail_names: List[str] = []

    def _clean_name(raw: str) -> str:
        return " ".join(str(raw).split()).replace(" 开窗器", "").replace(" 窗帘", "").strip()

    for eid, s in by_id.items():
        if not eid.startswith("cover."):
            continue
        attrs = s.get("attributes") or {}
        fn = str(attrs.get("friendly_name") or eid)
        st = str(s.get("state") or "")
        pos = attrs.get("current_position")
        name = _clean_name(fn)
        item = {"entity_id": eid, "name": name, "state": st, "position": pos}
        low = eid.lower()
        if "window" in low or "开窗器" in fn:
            win_items.append(item)
            if st in ("open", "opening") or (
                isinstance(pos, (int, float)) and pos > 0 and st != "unavailable"
            ):
                win_open_names.append(name)
        else:
            cur_items.append(item)
            if st == "unavailable":
                cur_unavail_names.append(name)

    return (
        {
            "total": len(win_items),
            "open": len(win_open_names),
            "open_names": win_open_names,
            "items": win_items,
        },
        {
            "total": len(cur_items),
            "unavailable": len(cur_unavail_names),
            "unavailable_names": cur_unavail_names,
            "items": cur_items,
        },
    )


def _vacuum_clean_info(
    by_id: Dict[str, Any], reminder_days: int = _DEFAULT_VACUUM_REMINDER_DAYS
) -> Dict[str, Any]:
    """Calculate days since last vacuum clean using any sensor.*last_clean_end* entity."""
    end_s = None
    for eid, s in by_id.items():
        low = eid.lower()
        if low.startswith("sensor.") and "last_clean_end" in low:
            end_s = str(s.get("state") or "")
            break
    info: Dict[str, Any] = {
        "last_clean_end": None,
        "last_clean_days": None,
        "clean_overdue": False,
    }
    if not end_s:
        return info
    try:
        end_dt = datetime.fromisoformat(end_s.replace("Z", "+00:00"))
    except ValueError:
        return info
    now = datetime.now(timezone.utc)
    days = max(0, int((now - end_dt.astimezone(timezone.utc)).total_seconds() // 86400))
    info.update(
        {
            "last_clean_end": end_s,
            "last_clean_days": days,
            "clean_overdue": days >= reminder_days,
        }
    )
    return info


def auto_lights_on_arrival(config: Dict[str, Any]) -> Dict[str, Any]:
    """Turn on configured entry lights when arriving home after sunset. Never raises."""
    result: Dict[str, Any] = {
        "ok": False,
        "turned_on": [],
        "already_on": [],
        "failed": [],
        "skipped": "",
        "after_sunset": False,
    }
    try:
        if not is_hass_configured(config):
            result["skipped"] = "hass_not_configured"
            return result
        switches = _entry_light_switches(config)
        if not switches:
            result.update({"ok": True, "skipped": "no_entry_lights_configured"})
            return result

        hass = _hass_cfg(config)
        base_url = str(hass["base_url"]).strip()
        token = _resolve_token(hass)
        states = _hass_request(base_url, token, "/api/states", method="GET")
        by_id = {str(s.get("entity_id")): s for s in states if isinstance(s, dict)}
        sun = by_id.get("sun.sun") or {}
        sun_state = str(sun.get("state") or "")
        after_sunset = sun_state == "below_horizon"
        if not after_sunset:
            ns = str((sun.get("attributes") or {}).get("next_setting") or "")
            try:
                after_sunset = bool(ns) and (
                    datetime.fromisoformat(ns.replace("Z", "+00:00")) < datetime.now(timezone.utc)
                )
            except ValueError:
                after_sunset = False
        result["after_sunset"] = after_sunset
        if not after_sunset:
            result.update({"ok": True, "skipped": "before_sunset"})
            return result

        for name, eid in switches:
            state = str((by_id.get(eid) or {}).get("state") or "")
            if state == "on":
                result["already_on"].append(name)
                continue
            allowed, reason = guard_write(eid, "turn_on", config=config)
            if not allowed:
                result["failed"].append(
                    {"name": name, "entity_id": eid, "error": f"guard_denied: {reason}"}
                )
                continue
            try:
                dom = eid.split(".", 1)[0]
                _hass_request(
                    base_url,
                    token,
                    f"/api/services/{dom}/turn_on",
                    method="POST",
                    payload={"entity_id": eid},
                )
                result["turned_on"].append(name)
            except (HTTPError, URLError, TimeoutError, ValueError) as exc:
                result["failed"].append({"name": name, "entity_id": eid, "error": str(exc)})
        result["ok"] = True
        return result
    except (HTTPError, URLError, TimeoutError, ValueError) as exc:
        result["error"] = str(exc)
        return result


def is_hass_configured(config: Dict[str, Any]) -> bool:
    hass = _hass_cfg(config)
    return (
        bool(hass.get("enabled"))
        and bool(str(hass.get("base_url", "")).strip())
        and bool(_resolve_token(hass))
    )


def _hass_request(
    base_url: str,
    token: str,
    path: str,
    method: str = "GET",
    payload: Dict[str, Any] | None = None,
    timeout: float = 5.0,
) -> Any:
    url = base_url.rstrip("/") + path
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
    }
    req = Request(url, data=data, headers=headers, method=method)
    with urlopen(req, timeout=timeout) as resp:
        raw = resp.read().decode("utf-8")
        return json.loads(raw) if raw else {}


def get_smarthome_state(config: Dict[str, Any]) -> Dict[str, Any]:
    if not is_hass_configured(config):
        return {
            "ok": True,
            "provider": "home_assistant",
            "configured": False,
            "status": "reserved",
            "message": "已预留 Home Assistant (HASS) 接口，配置 hass.base_url 与 token 后即可实时同步与控制",
            "devices": DEFAULT_PREVIEW_SLOTS,
        }

    hass = _hass_cfg(config)
    base_url = str(hass["base_url"]).strip()
    token = _resolve_token(hass)
    wanted = hass.get("entities") or []
    wanted_set = {str(x) for x in wanted if str(x).strip()}

    try:
        states = _hass_request(base_url, token, "/api/states", method="GET")
    except (HTTPError, URLError, TimeoutError, ValueError) as exc:
        return {
            "ok": False,
            "provider": "home_assistant",
            "configured": True,
            "status": "unreachable",
            "message": f"Home Assistant 暂未连通: {exc}",
            "devices": [],
        }

    devices: List[Dict[str, Any]] = []
    if isinstance(states, list):
        for item in states:
            if not isinstance(item, dict):
                continue
            eid = str(item.get("entity_id", ""))
            if wanted_set and eid not in wanted_set:
                continue
            if not wanted_set and not eid.startswith(
                ("light.", "switch.", "climate.", "sensor.", "scene.")
            ):
                continue
            attrs = item.get("attributes") if isinstance(item.get("attributes"), dict) else {}
            domain = eid.split(".", 1)[0] if "." in eid else "device"
            devices.append(
                {
                    "entity_id": eid,
                    "name": str(attrs.get("friendly_name") or eid),
                    "domain": domain,
                    "state": str(item.get("state", "unknown")),
                    "unit": str(attrs.get("unit_of_measurement", "")),
                    "icon": _icon_for_domain(domain),
                }
            )
            if not wanted_set and len(devices) >= 12:
                break

    return {
        "ok": True,
        "provider": "home_assistant",
        "configured": True,
        "status": "connected",
        "message": f"已连接 Home Assistant（{len(devices)} 个设备）",
        "devices": devices,
    }


def trigger_smarthome_action(
    config: Dict[str, Any], body: Dict[str, Any]
) -> tuple[int, Dict[str, Any]]:
    entity_id = str(body.get("entity_id", "")).strip()
    service = str(body.get("service", "")).strip() or "toggle"
    if not entity_id or "." not in entity_id:
        return 422, {"ok": False, "error": "entity_id (e.g. light.living_room) is required"}

    if not is_hass_configured(config):
        return 501, {
            "ok": False,
            "configured": False,
            "status": "reserved",
            "error": "hass_not_configured",
            "message": "智能家居接口已预留，尚未配置 Home Assistant (hass.base_url / token)",
        }

    allowed, reason = guard_write(entity_id, service, config=config)
    if not allowed:
        return 403, {
            "ok": False,
            "error": "guard_denied",
            "reason": reason,
            "entity_id": entity_id,
            "service": service,
        }

    domain = entity_id.split(".", 1)[0]
    hass = _hass_cfg(config)
    base_url = str(hass["base_url"]).strip()
    token = _resolve_token(hass)
    service_data = body.get("data") if isinstance(body.get("data"), dict) else {}
    payload = {"entity_id": entity_id, **service_data}

    try:
        res = _hass_request(
            base_url,
            token,
            f"/api/services/{domain}/{service}",
            method="POST",
            payload=payload,
        )
        return 200, {"ok": True, "entity_id": entity_id, "service": service, "result": res}
    except (HTTPError, URLError, TimeoutError, ValueError) as exc:
        return 502, {"ok": False, "error": f"hass_call_failed: {exc}"}


_ROOMS_CACHE: Dict[str, Any] = {"path": "", "mtime": 0.0, "data": None}


def _resolve_rooms_file(config: Dict[str, Any]) -> Optional[Path]:
    hass = _hass_cfg(config)
    raw = str(hass.get("rooms_file", "")).strip()
    if not raw:
        return None
    p = Path(raw).expanduser()
    if not p.is_absolute():
        p = Path(__file__).resolve().parent / p
    return p


def _load_rooms_doc(config: Dict[str, Any]) -> Dict[str, Any]:
    path = _resolve_rooms_file(config)
    if path is None or not path.exists():
        return {"version": 0, "rooms": []}
    try:
        mt = path.stat().st_mtime
    except OSError:
        return {"version": 0, "rooms": []}
    if (
        _ROOMS_CACHE["data"] is None
        or _ROOMS_CACHE["path"] != str(path)
        or _ROOMS_CACHE["mtime"] != mt
    ):
        try:
            doc = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return {"version": 0, "rooms": []}
        if not isinstance(doc, dict) or not isinstance(doc.get("rooms"), list):
            return {"version": 0, "rooms": []}
        _ROOMS_CACHE["path"] = str(path)
        _ROOMS_CACHE["mtime"] = mt
        _ROOMS_CACHE["data"] = doc
    return _ROOMS_CACHE["data"]


def _fetch_states(config: Dict[str, Any]) -> Optional[Dict[str, Dict[str, Any]]]:
    hass = _hass_cfg(config)
    base_url = str(hass.get("base_url", "")).strip()
    token = _resolve_token(hass)
    try:
        states = _hass_request(base_url, token, "/api/states")
    except (HTTPError, URLError, TimeoutError, ValueError):
        return None
    if not isinstance(states, list):
        return None
    return {
        str(s.get("entity_id")): s
        for s in states
        if isinstance(s, dict) and s.get("entity_id")
    }


def _ent_state(states: Dict[str, Dict[str, Any]], eid: str) -> str:
    s = states.get(eid) or {}
    return str(s.get("state", "unavailable"))


def get_smarthome_rooms(config: Dict[str, Any]) -> Dict[str, Any]:
    """Return per-room lights/switches/covers plus optional pet litter & vacuum summary."""
    if not is_hass_configured(config):
        return {
            "ok": False,
            "configured": False,
            "status": "reserved",
            "error": "hass_not_configured",
            "message": "Smart home rooms endpoint is ready; configure hass.base_url / token in config.json.",
            "rooms": [],
        }
    states = _fetch_states(config)
    if states is None:
        return {"ok": False, "configured": True, "error": "hass_unreachable", "rooms": []}

    hass = _hass_cfg(config)
    doc = _load_rooms_doc(config)
    rooms_out: List[Dict[str, Any]] = []
    lights_on_total = 0
    lights_total = 0
    for room in doc.get("rooms", []):
        if not isinstance(room, dict):
            continue
        lights = []
        for it in room.get("lights", []) or []:
            eid = str(it.get("entity_id", ""))
            st = _ent_state(states, eid)
            lights.append({
                "entity_id": eid,
                "name": it.get("name", eid),
                "state": st,
                "on": st == "on",
                "available": st not in ("unavailable", "unknown"),
            })
        keys = []
        for it in room.get("keys", []) or []:
            eid = str(it.get("entity_id", ""))
            st = _ent_state(states, eid)
            keys.append({
                "entity_id": eid,
                "name": it.get("name", eid),
                "state": st,
                "on": st == "on",
                "is_light": bool(it.get("is_light")),
                "available": st not in ("unavailable", "unknown"),
            })
        covers = []
        for it in room.get("covers", []) or []:
            eid = str(it.get("entity_id", ""))
            s = states.get(eid) or {}
            attrs = s.get("attributes") or {}
            st = str(s.get("state", "unavailable"))
            pos = attrs.get("current_position")
            if it.get("kind") in ("window_opener", "curtain"):
                kind = str(it.get("kind"))
            elif attrs.get("device_class") == "window" or "window_opener" in eid.lower():
                kind = "window_opener"
            else:
                kind = "curtain"
            covers.append({
                "entity_id": eid,
                "name": it.get("name", eid),
                "state": st,
                "kind": kind,
                "position": pos,
                "available": st not in ("unavailable", "unknown"),
            })
        for l_item in lights:
            lights_total += 1
            if l_item["on"]:
                lights_on_total += 1
        rooms_out.append({
            "name": str(room.get("name", "")),
            "lights": lights,
            "keys": keys,
            "covers": covers,
        })

    # Optional pet litter box buttons & sensors matched by config["hass"]["pet_litter_keywords"]
    pet_keywords = [
        k.lower()
        for k in _str_tuple(hass.get("pet_litter_keywords"), ("petkit", "litter"))
        if k
    ]
    petkit: List[Dict[str, Any]] = []
    maintenance_active = False
    for eid in states:
        low = eid.lower()
        if not pet_keywords or not any(kw in low for kw in pet_keywords):
            continue
        if not eid.startswith("button."):
            continue
        nm = str((states[eid].get("attributes") or {}).get("friendly_name") or eid)
        st = _ent_state(states, eid)
        if "maintenance_exit" in low:
            # HA button entities report "unknown" when ready-to-press (before first press) and "unavailable" when disabled.
            maintenance_active = st.strip().lower() not in ("", "unavailable", "none")
        petkit.append({"entity_id": eid, "name": nm, "state": st})

    # Optional robot vacuum matched by config["hass"]["vacuum_keyword"] (or first vacuum.* entity)
    vac_kw = str(hass.get("vacuum_keyword", "")).strip().lower()
    vacuum: Optional[Dict[str, Any]] = None
    for eid, s in states.items():
        if not eid.startswith("vacuum."):
            continue
        if vac_kw and vac_kw not in eid.lower():
            continue
        attrs = s.get("attributes") or {}
        vacuum = {
            "entity_id": eid,
            "state": str(s.get("state", "unknown")),
            "battery": attrs.get("battery_level"),
            "friendly_name": str(attrs.get("friendly_name") or eid),
        }
        break
    vac_room = None
    if vacuum:
        vac_slug = vacuum["entity_id"].split(".", 1)[1].lower()
        match_key = vac_kw or vac_slug
        for eid, s in states.items():
            low = eid.lower()
            if eid.startswith("sensor.") and match_key in low and low.endswith("_current_room"):
                vac_room = str(s.get("state", ""))
                break
        if vacuum.get("battery") is None:
            for eid, s in states.items():
                low = eid.lower()
                if eid.startswith("sensor.") and match_key in low and low.endswith("_battery"):
                    try:
                        vacuum["battery"] = int(float(s.get("state", "")))
                    except (TypeError, ValueError):
                        pass
                    break

    pet_sensors: Dict[str, Any] = {}
    for eid, s in states.items():
        low = eid.lower()
        if not low.startswith(("sensor.", "binary_sensor.")):
            continue
        if not pet_keywords or not any(kw in low for kw in pet_keywords):
            continue
        val = str(s.get("state", "unknown"))
        if low.endswith("_litter_level"):
            try:
                pet_sensors["litter_level"] = int(float(val))
            except (TypeError, ValueError):
                pet_sensors["litter_level"] = val
        elif low.endswith("_litter_weight"):
            try:
                pet_sensors["litter_weight"] = float(val)
            except (TypeError, ValueError):
                pet_sensors["litter_weight"] = val
        elif low.endswith("_sand_lack"):
            pet_sensors["sand_lack"] = val == "on"
        elif low.endswith("_wastebin_filled"):
            pet_sensors["wastebin_filled"] = val == "on"
        elif low.endswith("_toilet_occupied"):
            pet_sensors["toilet_occupied"] = val == "on"
        elif low.endswith("_weight_error"):
            pet_sensors["weight_error"] = val == "on"
        elif low.endswith("_odor_eliminator_n50_left_days"):
            try:
                pet_sensors["n50_days"] = int(float(val))
            except (TypeError, ValueError):
                pass
        elif low.endswith("_odor_eliminator_n60_left_days"):
            try:
                pet_sensors["n60_days"] = int(float(val))
            except (TypeError, ValueError):
                pass
        elif low.endswith("_times_used"):
            try:
                pet_sensors["times_used"] = int(float(val))
            except (TypeError, ValueError):
                pass
        elif low.endswith("_last_used_by"):
            if val not in ("unknown", "unavailable", "none", ""):
                pet_sensors["last_used_by"] = val
        elif low.endswith("_error"):
            if val not in ("unknown", "unavailable", "none", "ok", ""):
                pet_sensors["error"] = val

    watering_eid = str(hass.get("watering_entity_id", "")).strip()
    watering_state = _ent_state(states, watering_eid) if watering_eid else None

    return {
        "ok": True,
        "configured": True,
        "generated_at": doc.get("generated_at"),
        "rooms": rooms_out,
        "summary": {"lights_total": lights_total, "lights_on": lights_on_total},
        "petkit": {"maintenance": maintenance_active, "buttons": petkit, "sensors": pet_sensors},
        "vacuum": vacuum,
        "vacuum_current_room": vac_room,
        "client_config": {
            "vacuum_button_prefix": str(hass.get("vacuum_button_prefix", "")).strip() or None,
            "vacuum_default_mode": str(hass.get("vacuum_default_mode", "")).strip() or None,
            "watering_entity_id": watering_eid or None,
            "watering_state": watering_state,
        },
    }


def _do_action(
    config: Dict[str, Any],
    entity_id: str,
    service: str,
    data: Optional[Dict[str, Any]] = None,
) -> tuple[bool, str]:
    """Single write action gated by guard_write -> HA service call."""
    allowed, reason = guard_write(entity_id, service, config=config)
    if not allowed:
        return False, f"guard_denied: {reason}"
    domain = entity_id.split(".", 1)[0]
    hass = _hass_cfg(config)
    base_url = str(hass.get("base_url", "")).strip()
    token = _resolve_token(hass)
    payload = {"entity_id": entity_id, **(data or {})}
    try:
        _hass_request(
            base_url,
            token,
            f"/api/services/{domain}/{service}",
            method="POST",
            payload=payload,
        )
        return True, ""
    except (HTTPError, URLError, TimeoutError, ValueError) as exc:
        return False, f"hass_call_failed: {exc}"


def all_lights_off(
    config: Dict[str, Any], dry_run: bool = False
) -> tuple[int, Dict[str, Any]]:
    """Turn off every active light and is_light switch in rooms_file via guard_write."""
    if not is_hass_configured(config):
        return 501, {"ok": False, "configured": False, "error": "hass_not_configured"}
    states = _fetch_states(config)
    if states is None:
        return 502, {"ok": False, "error": "hass_unreachable"}
    doc = _load_rooms_doc(config)
    targets: List[str] = []
    for room in doc.get("rooms", []):
        if not isinstance(room, dict):
            continue
        for it in room.get("lights", []) or []:
            eid = str(it.get("entity_id", ""))
            if eid and _ent_state(states, eid) == "on":
                targets.append(eid)
        for it in room.get("keys", []) or []:
            eid = str(it.get("entity_id", ""))
            if eid and it.get("is_light") and _ent_state(states, eid) == "on":
                targets.append(eid)
    seen: set[str] = set()
    targets = [e for e in targets if not (e in seen or seen.add(e))]
    if dry_run:
        return 200, {
            "ok": True,
            "dry_run": True,
            "candidates": len(targets),
            "entities": targets,
        }
    turned_off: List[str] = []
    failed: List[Dict[str, str]] = []
    skipped: List[str] = []
    for eid in targets:
        ok, reason = _do_action(config, eid, "turn_off")
        if ok:
            turned_off.append(eid)
        elif reason.startswith("guard_denied"):
            skipped.append(eid)
            failed.append({"entity_id": eid, "error": reason})
        else:
            failed.append({"entity_id": eid, "error": reason})
    return 200, {
        "ok": True,
        "turned_off": len(turned_off),
        "entities": turned_off,
        "skipped": skipped,
        "failed": failed,
        "candidates": len(targets),
    }


def _icon_for_domain(domain: str) -> str:
    return {
        "light": "lightbulb.fill",
        "switch": "power",
        "climate": "thermometer.medium",
        "sensor": "waveform.path.ecg",
        "scene": "sparkles",
    }.get(domain, "house.fill")
