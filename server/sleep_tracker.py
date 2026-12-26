"""Phone-based sleep/wake inference engine for DreamLanding (stdlib only).

Priority order:
1. HealthKit watch/phone sleep (`health.sleep` / `sleep.last_night`) always wins when present.
2. Explicit manual/focus events (`sleep_start` / `wake_up`) stored in SQLite.
3. Inferred sleep from phone silence / charging / morning active events, always labeled "推测".
"""

from __future__ import annotations

import uuid
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, List, Optional, Tuple

from storage import DreamStorage

VALID_SLEEP_EVENTS = {
    "sleep_start",
    "wake_up",
    "phone_active",
    "charging_start",
    "charging_end",
    "screen_lock",
}

ACTIVE_TRIGGER_REASONS = {"app_active", "manual", "home_manual", "shortcut_active"}

DEFAULT_SLEEP_CONFIG: Dict[str, Any] = {
    "enabled": True,
    "night_start_hour": 22,
    "night_start_minute": 30,
    "night_end_hour": 5,
    "night_end_minute": 0,
    "inactivity_minutes": 45,
    "brief_wake_max_minutes": 15,
    "min_session_minutes": 60,
    "max_open_session_hours": 20,
    "recent_lookback_hours": 36,
}


def resolve_sleep_config(config: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    cfg = dict(DEFAULT_SLEEP_CONFIG)
    raw_cfg = config or {}
    raw = raw_cfg.get("sleep") if isinstance(raw_cfg.get("sleep"), dict) else raw_cfg.get("sleep_inference")
    if isinstance(raw, dict):
        for k in DEFAULT_SLEEP_CONFIG:
            if k in raw and raw[k] is not None:
                cfg[k] = raw[k]
    return cfg


def _local_tz():
    return datetime.now().astimezone().tzinfo or timezone.utc


def parse_ts_local(ts: Optional[str]) -> datetime:
    if not ts:
        return datetime.now().astimezone()
    s = str(ts).strip()
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    dt = datetime.fromisoformat(s)
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=_local_tz())
    return dt.astimezone(_local_tz())


def to_iso(dt: datetime) -> str:
    return dt.astimezone(_local_tz()).isoformat(timespec="seconds")


def fmt_hm(ts: Optional[str]) -> str:
    if not ts:
        return ""
    try:
        return parse_ts_local(ts).strftime("%H:%M")
    except Exception:
        return ""


def _minutes_of_day(dt: datetime) -> int:
    return dt.hour * 60 + dt.minute


def is_night_time(dt: datetime, cfg: Dict[str, Any]) -> bool:
    cur = _minutes_of_day(dt)
    start = int(cfg["night_start_hour"]) * 60 + int(cfg["night_start_minute"])
    end = int(cfg["night_end_hour"]) * 60 + int(cfg["night_end_minute"])
    if start > end:
        return cur >= start or cur < end
    return start <= cur < end


def _hours_between(start_dt: datetime, end_dt: datetime) -> float:
    secs = max(0.0, (end_dt - start_dt).total_seconds())
    return round(secs / 3600.0, 1)


def _healthkit_sleep(signals: Optional[Dict[str, Dict[str, Any]]]) -> Optional[Dict[str, Any]]:
    if not signals:
        return None
    sig = signals.get("health.sleep") or signals.get("sleep.last_night")
    if not sig or sig.get("status") != "ok":
        return None
    val = sig.get("value") or {}
    raw_hours = val.get("hours")
    if raw_hours is None:
        return None
    try:
        hours = float(raw_hours)
    except (TypeError, ValueError):
        return None
    if hours <= 0:
        return None
    return {
        "hours": round(hours, 1),
        "start_at": None,
        "end_at": sig.get("observed_at"),
        "source": "healthkit",
        "is_inferred": False,
        "label": "健康/手表",
        "wakes_count": 0,
        "wake_times": [],
        "confidence": "high",
    }


def _session_to_last_night(session: Dict[str, Any]) -> Dict[str, Any]:
    src = str(session.get("source") or "inferred")
    is_inferred = bool(session.get("is_inferred", True))
    hours = session.get("duration_hours")
    if hours is None and session.get("start_at") and session.get("end_at"):
        hours = _hours_between(parse_ts_local(session["start_at"]), parse_ts_local(session["end_at"]))
    label = "推测" if is_inferred else "手动"
    return {
        "hours": round(float(hours), 1) if hours is not None else None,
        "start_at": session.get("start_at"),
        "end_at": session.get("end_at"),
        "start_hm": fmt_hm(session.get("start_at")),
        "end_hm": fmt_hm(session.get("end_at")),
        "source": src,
        "is_inferred": is_inferred,
        "label": label,
        "wakes_count": int(session.get("wakes_count") or 0),
        "wake_times": list(session.get("wake_times") or []),
        "wake_hms": [fmt_hm(t) for t in (session.get("wake_times") or []) if fmt_hm(t)],
        "confidence": session.get("confidence") or ("low" if is_inferred else "high"),
    }


def _find_inferred_sleep_start(
    storage: DreamStorage,
    before_dt: datetime,
    cfg: Dict[str, Any],
) -> Optional[Tuple[datetime, str]]:
    """Find the last night activity/lock/charging event before `before_dt` followed by silence."""
    lookback = before_dt - timedelta(hours=16)
    events = storage.list_sleep_events(since_iso=to_iso(lookback), limit=200)
    inactivity = timedelta(minutes=int(cfg["inactivity_minutes"]))
    candidates = [
        ev for ev in events
        if parse_ts_local(ev["event_ts"]) <= before_dt - inactivity
        and ev["event_type"] in ("phone_active", "screen_lock", "charging_start", "sleep_start")
    ]
    if not candidates:
        return None
    # Search backwards for the latest night-time candidate with no later wake/active before before_dt.
    # First pick the latest candidate before (before_dt - inactivity).
    last_ev = candidates[-1]
    last_dt = parse_ts_local(last_ev["event_ts"])
    # Require either the start itself is in night window OR span crosses into night window.
    if not is_night_time(last_dt, cfg):
        # Check if an earlier night-time event exists within 12h with no phone_active after it.
        night_cands = [ev for ev in candidates if is_night_time(parse_ts_local(ev["event_ts"]), cfg)]
        if not night_cands:
            return None
        last_ev = night_cands[-1]
        last_dt = parse_ts_local(last_ev["event_ts"])
    reason = "screen_lock" if last_ev["event_type"] == "screen_lock" else (
        "charging_start" if last_ev["event_type"] == "charging_start" else "phone_active"
    )
    return last_dt, reason


def record_sleep_event(
    storage: DreamStorage,
    event_type: str,
    ts: Optional[str] = None,
    source: str = "ios",
    metadata: Optional[Dict[str, Any]] = None,
    config: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    evt = str(event_type or "").strip().lower()
    if evt not in VALID_SLEEP_EVENTS:
        raise ValueError(f"invalid sleep event: {evt} (allowed: {', '.join(sorted(VALID_SLEEP_EVENTS))})")

    cfg = resolve_sleep_config(config)
    now_dt = parse_ts_local(ts)
    now_iso = to_iso(now_dt)
    clean_source = str(source or "ios").strip()[:32] or "ios"
    meta = metadata if isinstance(metadata, dict) else {}

    event_row = storage.add_sleep_event(
        event_type=evt,
        event_ts=now_iso,
        source=clean_source,
        metadata=meta,
    )

    open_sess = storage.get_open_sleep_session()
    max_open = timedelta(hours=int(cfg["max_open_session_hours"]))
    min_sess_mins = int(cfg["min_session_minutes"])

    # Auto-expire obviously stale open sessions (e.g. user forgot to tap wake_up yesterday).
    if open_sess:
        open_start = parse_ts_local(open_sess["start_at"])
        if now_dt - open_start > max_open:
            storage.close_sleep_session(
                session_id=open_sess["id"],
                end_at=to_iso(open_start + timedelta(hours=8)),
                duration_hours=8.0,
                end_reason="auto_expired",
            )
            open_sess = None

    if evt == "sleep_start":
        is_manual_like = clean_source in ("manual", "shortcut", "focus", "ha")
        if open_sess:
            # Refresh metadata if user explicitly confirms bedtime shortly after.
            pass
        else:
            sess_id = f"slp_{uuid.uuid4().hex[:12]}"
            storage.upsert_sleep_session(
                session_id=sess_id,
                start_at=now_iso,
                end_at=None,
                duration_hours=None,
                source=clean_source,
                is_inferred=not is_manual_like,
                confidence="high" if clean_source in ("manual", "focus") else "medium",
                wakes_count=0,
                wake_times=[],
                end_reason="",
            )

    elif evt == "wake_up":
        if open_sess:
            start_dt = parse_ts_local(open_sess["start_at"])
            hours = _hours_between(start_dt, now_dt)
            storage.close_sleep_session(
                session_id=open_sess["id"],
                end_at=now_iso,
                duration_hours=hours,
                end_reason=f"wake_up:{clean_source}",
            )
        else:
            # Try reconstructing last night's inferred sleep window.
            inferred = _find_inferred_sleep_start(storage, now_dt, cfg)
            if inferred:
                start_dt, reason = inferred
                mins = (now_dt - start_dt).total_seconds() / 60.0
                if mins >= min_sess_mins:
                    sess_id = f"slp_{uuid.uuid4().hex[:12]}"
                    storage.upsert_sleep_session(
                        session_id=sess_id,
                        start_at=to_iso(start_dt),
                        end_at=now_iso,
                        duration_hours=_hours_between(start_dt, now_dt),
                        source=f"inferred:{reason}",
                        is_inferred=True,
                        confidence="medium" if reason in ("screen_lock", "charging_start") else "low",
                        wakes_count=0,
                        wake_times=[],
                        end_reason=f"wake_up:{clean_source}",
                    )

    elif evt == "phone_active":
        if open_sess:
            start_dt = parse_ts_local(open_sess["start_at"])
            elapsed_mins = (now_dt - start_dt).total_seconds() / 60.0
            if not is_night_time(now_dt, cfg) and elapsed_mins >= min_sess_mins:
                # Morning / daytime phone usage ends an open sleep session.
                storage.close_sleep_session(
                    session_id=open_sess["id"],
                    end_at=now_iso,
                    duration_hours=_hours_between(start_dt, now_dt),
                    end_reason="phone_active_morning",
                )
            elif elapsed_mins >= 10:
                # Brief wake during night window (dedup within 2 minutes).
                wake_times = list(open_sess.get("wake_times") or [])
                should_record = True
                if wake_times:
                    last_wake = parse_ts_local(wake_times[-1])
                    if (now_dt - last_wake).total_seconds() < 120:
                        should_record = False
                if should_record:
                    wake_times.append(now_iso)
                    storage.upsert_sleep_session(
                        session_id=open_sess["id"],
                        start_at=open_sess["start_at"],
                        end_at=None,
                        duration_hours=None,
                        source=open_sess.get("source") or "ios",
                        is_inferred=bool(open_sess.get("is_inferred", True)),
                        confidence=open_sess.get("confidence") or "medium",
                        wakes_count=len(wake_times),
                        wake_times=wake_times,
                        end_reason="",
                    )
        else:
            # No open session, but maybe user was silently asleep overnight and just opened phone in the morning.
            if not is_night_time(now_dt, cfg):
                inferred = _find_inferred_sleep_start(storage, now_dt, cfg)
                if inferred:
                    start_dt, reason = inferred
                    mins = (now_dt - start_dt).total_seconds() / 60.0
                    latest_closed = storage.get_latest_closed_sleep_session()
                    already_covered = False
                    if latest_closed and latest_closed.get("end_at"):
                        # Avoid creating duplicate sessions for the same night.
                        lc_start = parse_ts_local(latest_closed["start_at"])
                        if abs((lc_start - start_dt).total_seconds()) < 3 * 3600:
                            already_covered = True
                    if mins >= min_sess_mins and not already_covered:
                        sess_id = f"slp_{uuid.uuid4().hex[:12]}"
                        storage.upsert_sleep_session(
                            session_id=sess_id,
                            start_at=to_iso(start_dt),
                            end_at=now_iso,
                            duration_hours=_hours_between(start_dt, now_dt),
                            source=f"inferred:{reason}",
                            is_inferred=True,
                            confidence="low",
                            wakes_count=0,
                            wake_times=[],
                            end_reason="phone_active_morning",
                        )

    elif evt == "charging_end":
        if open_sess:
            start_dt = parse_ts_local(open_sess["start_at"])
            elapsed_mins = (now_dt - start_dt).total_seconds() / 60.0
            if not is_night_time(now_dt, cfg) and elapsed_mins >= min_sess_mins:
                storage.close_sleep_session(
                    session_id=open_sess["id"],
                    end_at=now_iso,
                    duration_hours=_hours_between(start_dt, now_dt),
                    end_reason="charging_end_morning",
                )

    elif evt in ("screen_lock", "charging_start"):
        if not open_sess and is_night_time(now_dt, cfg):
            sess_id = f"slp_{uuid.uuid4().hex[:12]}"
            storage.upsert_sleep_session(
                session_id=sess_id,
                start_at=now_iso,
                end_at=None,
                duration_hours=None,
                source=f"inferred:{evt}",
                is_inferred=True,
                confidence="medium",
                wakes_count=0,
                wake_times=[],
                end_reason="",
            )

    status = compute_sleep_status(storage, signals=None, config=config, now=now_dt)
    return {"event": event_row, "status": status}


def record_report_activity(
    storage: DreamStorage,
    signals: Dict[str, Dict[str, Any]],
    trigger_reason: str,
    client_ts: Optional[str] = None,
    config: Optional[Dict[str, Any]] = None,
) -> None:
    """Safely derive charging transitions and foreground phone_active from /api/report."""
    cfg = resolve_sleep_config(config)
    if not cfg.get("enabled", True):
        return

    now_iso = to_iso(parse_ts_local(client_ts))
    bat_sig = signals.get("device.battery") or {}
    bat_val = bat_sig.get("value") if bat_sig.get("status") == "ok" else None
    if isinstance(bat_val, dict):
        state = str(bat_val.get("state") or "").lower()
        is_charging = state in ("charging", "full")
        prev_charging = storage.get_meta("sleep_last_charging")
        if prev_charging is not None:
            was_charging = prev_charging == "1"
            if is_charging and not was_charging:
                record_sleep_event(
                    storage,
                    "charging_start",
                    ts=now_iso,
                    source="report",
                    metadata={"battery_state": state},
                    config=config,
                )
            elif not is_charging and was_charging:
                record_sleep_event(
                    storage,
                    "charging_end",
                    ts=now_iso,
                    source="report",
                    metadata={"battery_state": state},
                    config=config,
                )
        storage.set_meta("sleep_last_charging", "1" if is_charging else "0")

    if trigger_reason in ACTIVE_TRIGGER_REASONS:
        record_sleep_event(
            storage,
            "phone_active",
            ts=now_iso,
            source="report",
            metadata={"trigger_reason": trigger_reason},
            config=config,
        )


def compute_sleep_status(
    storage: DreamStorage,
    signals: Optional[Dict[str, Dict[str, Any]]] = None,
    config: Optional[Dict[str, Any]] = None,
    now: Optional[datetime] = None,
) -> Dict[str, Any]:
    cfg = resolve_sleep_config(config)
    now_dt = now.astimezone(_local_tz()) if now else datetime.now().astimezone()
    inactivity = timedelta(minutes=int(cfg["inactivity_minutes"]))
    lookback_iso = to_iso(now_dt - timedelta(hours=int(cfg["recent_lookback_hours"])))

    events = storage.list_sleep_events(since_iso=lookback_iso, limit=100)
    last_active_ev = next((ev for ev in reversed(events) if ev["event_type"] == "phone_active"), None)
    last_lock_ev = next((ev for ev in reversed(events) if ev["event_type"] == "screen_lock"), None)
    last_event = events[-1] if events else None
    open_sess = storage.get_open_sleep_session()
    latest_closed = storage.get_latest_closed_sleep_session()
    hk = _healthkit_sleep(signals)

    # Determine live awake/asleep state.
    state = "awake"
    is_inferred_state = False
    state_since: Optional[str] = None
    silent_minutes: Optional[int] = None

    if open_sess:
        open_dt = parse_ts_local(open_sess["start_at"])
        if now_dt - open_dt <= timedelta(hours=int(cfg["max_open_session_hours"])):
            state = "asleep" if not open_sess.get("is_inferred") else "probably_asleep"
            is_inferred_state = bool(open_sess.get("is_inferred", True))
            state_since = open_sess["start_at"]
            silent_minutes = max(0, int((now_dt - open_dt).total_seconds() // 60))
    else:
        # Check silent night-window inference.
        anchor_ev = None
        for ev in reversed(events):
            if ev["event_type"] in ("phone_active", "screen_lock", "charging_start"):
                anchor_ev = ev
                break
        if anchor_ev:
            anchor_dt = parse_ts_local(anchor_ev["event_ts"])
            gap = now_dt - anchor_dt
            max_infer_gap = timedelta(hours=min(14, int(cfg["max_open_session_hours"])))
            silent_overnight = is_night_time(anchor_dt, cfg) and gap >= inactivity and gap <= max_infer_gap
            if (is_night_time(now_dt, cfg) and gap >= inactivity) or silent_overnight:
                state = "probably_asleep"
                is_inferred_state = True
                state_since = anchor_ev["event_ts"]
                silent_minutes = max(0, int(gap.total_seconds() // 60))
            elif last_active_ev:
                state_since = last_active_ev["event_ts"]
                silent_minutes = max(0, int((now_dt - parse_ts_local(last_active_ev["event_ts"])).total_seconds() // 60))

    # Pick last night sleep summary (HealthKit > manual/inferred session from last 36h).
    last_night: Optional[Dict[str, Any]] = hk
    if last_night is None and latest_closed:
        end_at = latest_closed.get("end_at")
        if end_at:
            age = now_dt - parse_ts_local(end_at)
            if age <= timedelta(hours=int(cfg["recent_lookback_hours"])):
                last_night = _session_to_last_night(latest_closed)

    summary_parts: List[str] = []
    if state == "asleep":
        since_hm = fmt_hm(state_since)
        summary_parts.append(f"睡眠状态：已标记入睡（{since_hm} 起）")
    elif state == "probably_asleep":
        since_hm = fmt_hm(state_since)
        mins_txt = f"，静默{silent_minutes}分钟" if silent_minutes is not None else ""
        summary_parts.append(f"睡眠状态：可能已睡着（推测，自 {since_hm} 起{mins_txt}）")

    if last_night and last_night.get("hours") is not None:
        if last_night.get("source") == "healthkit":
            summary_parts.append(f"昨晚睡眠：{last_night['hours']}小时")
        else:
            tag = "推测" if last_night.get("is_inferred") else "手动"
            span = ""
            if last_night.get("start_hm") and last_night.get("end_hm"):
                span = f"{last_night['start_hm']} → {last_night['end_hm']}"
            wakes = int(last_night.get("wakes_count") or 0)
            wake_txt = ""
            if wakes > 0:
                hms = last_night.get("wake_hms") or []
                wake_txt = f"，中途醒过{wakes}次" + (f"（{'/'.join(hms[:3])}）" if hms else "")
            detail = f"（{span}{wake_txt}）" if (span or wake_txt) else ""
            summary_parts.append(f"昨晚睡眠（{tag}）：{last_night['hours']}小时{detail}")

    return {
        "enabled": bool(cfg.get("enabled", True)),
        "state": state,
        "is_inferred_state": is_inferred_state,
        "state_since": state_since,
        "state_since_hm": fmt_hm(state_since),
        "silent_minutes": silent_minutes,
        "last_active_at": last_active_ev["event_ts"] if last_active_ev else None,
        "last_lock_at": last_lock_ev["event_ts"] if last_lock_ev else None,
        "last_event": last_event,
        "is_charging": storage.get_meta("sleep_last_charging") == "1",
        "open_session": open_sess,
        "last_night": last_night,
        "summary_line": "；".join(summary_parts),
        "config": {
            "night_window": f"{int(cfg['night_start_hour']):02d}:{int(cfg['night_start_minute']):02d}-{int(cfg['night_end_hour']):02d}:{int(cfg['night_end_minute']):02d}",
            "inactivity_minutes": int(cfg["inactivity_minutes"]),
        },
    }
