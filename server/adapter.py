"""perceptkit envelope validation, semantic diff, and clean state summary."""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Tuple

from sleep_tracker import compute_sleep_status, record_report_activity
from storage import DreamStorage
from weather import fetch_weather, weather_summary_line

VALID_STATUSES = {"ok", "no_data", "denied", "unavailable"}
REQUIRED_ENVELOPE_KEYS = ("schema_version", "report_id", "device_id", "ts", "trigger_reason", "signals")


class EnvelopeError(ValueError):
    pass


def validate_envelope(payload: Dict[str, Any]) -> Dict[str, Any]:
    if not isinstance(payload, dict):
        raise EnvelopeError("payload must be a JSON object")
    for k in REQUIRED_ENVELOPE_KEYS:
        if k not in payload:
            raise EnvelopeError(f"missing required field: {k}")
    if payload["schema_version"] != "1.0":
        raise EnvelopeError(f"unsupported schema_version: {payload['schema_version']}")
    signals = payload["signals"]
    if not isinstance(signals, dict):
        raise EnvelopeError("signals must be an object")

    cleaned_signals: Dict[str, Dict[str, Any]] = {}
    for key, sig in signals.items():
        if not isinstance(sig, dict):
            raise EnvelopeError(f"signal '{key}' must be an object")
        status = sig.get("status")
        if status not in VALID_STATUSES:
            raise EnvelopeError(f"signal '{key}' has invalid status '{status}'")
        # Privacy guard: strip any accidental raw GPS coordinates, keep coarse approx coords for weather
        val = sig.get("value")
        if isinstance(val, dict):
            cleaned_val = {}
            for vk, vv in val.items():
                if vk in ("lat", "lng", "latitude", "longitude"):
                    continue
                if vk in ("lat_approx", "lon_approx"):
                    try:
                        if not isinstance(vv, bool) and vv is not None:
                            cleaned_val[vk] = round(float(vv), 2)
                    except (TypeError, ValueError):
                        continue
                else:
                    cleaned_val[vk] = vv
            val = cleaned_val
        cleaned_signals[key] = {
            "status": status,
            "value": val if status == "ok" else None,
            "observed_at": sig.get("observed_at") or payload["ts"],
        }

    return {
        "schema_version": "1.0",
        "report_id": str(payload["report_id"]),
        "device_id": str(payload["device_id"]),
        "ts": str(payload["ts"]),
        "trigger_reason": str(payload["trigger_reason"]),
        "signals": cleaned_signals,
    }


def _match_pending_parcel_station(
    storage: Optional[DreamStorage],
    place_name: str,
    poi: str,
    district: str,
) -> Optional[Dict[str, Any]]:
    """检查当前位置/驿站名称是否匹配待取快递（status=pending）。"""
    if storage is None:
        return None
    try:
        pending = storage.list_parcels(status="pending")
    except Exception:
        return None
    if not pending:
        return None
    candidates = [x.strip() for x in (place_name, poi, district) if x and x.strip() and x.strip() not in {"家", "外出中", "未知", "未定位"}]
    if not candidates:
        return None
    matched = []
    for p in pending:
        st_name = str(p.get("station_name") or "").strip()
        if not st_name:
            continue
        for c in candidates:
            if c == st_name or (len(c) >= 2 and c in st_name) or (len(st_name) >= 2 and st_name in c):
                matched.append(p)
                break
    if not matched:
        return None
    first_st = str(matched[0].get("station_name") or candidates[0]).strip()
    return {"station_name": first_st, "count": len(matched)}


def _extract_wake_events(
    prev_signals: Dict[str, Dict[str, Any]],
    new_signals: Dict[str, Dict[str, Any]],
    storage: Optional[DreamStorage] = None,
    trigger_reason: str = "",
) -> List[Dict[str, Any]]:
    events: List[Dict[str, Any]] = []

    # 1. 位置语义变化：白名单拆分为 到家/离家/跨城/路过有待取快递驿站；其余保持 place_changed（仅记录不快醒）
    if "location.place" in new_signals and new_signals["location.place"]["status"] == "ok":
        new_val = new_signals["location.place"].get("value") or {}
        old_val = (prev_signals.get("location.place") or {}).get("value") or {}
        new_place = str(new_val.get("place_name") or "").strip()
        old_place = str(old_val.get("place_name") or "").strip()
        new_is_home = bool(new_val.get("is_home")) or (new_place == "家")
        old_is_home = bool(old_val.get("is_home")) or (old_place == "家")
        new_city = str(new_val.get("city") or "").strip()
        old_city = str(old_val.get("city") or "").strip()
        new_poi = str(new_val.get("poi") or "").strip()
        new_district = str(new_val.get("district") or "").strip()

        if new_place and new_place != old_place:
            if old_val and new_is_home and not old_is_home:
                events.append({
                    "signal_key": "location.place",
                    "event_type": "arrived_home",
                    "summary": f"到家了（从{old_place or '外面'}回到家）",
                    "prev": old_place,
                    "new": new_place,
                })
            elif old_val and old_is_home and not new_is_home:
                events.append({
                    "signal_key": "location.place",
                    "event_type": "left_home",
                    "summary": f"出门了（离开家 -> {new_place}）",
                    "prev": old_place,
                    "new": new_place,
                })
            else:
                events.append({
                    "signal_key": "location.place",
                    "event_type": "place_changed",
                    "summary": f"位置变更：{old_place or '未知'} -> {new_place}",
                    "prev": old_place,
                    "new": new_place,
                })

        if old_city and new_city and new_city != old_city:
            events.append({
                "signal_key": "location.place",
                "event_type": "city_changed",
                "summary": f"跨城移动：{old_city} -> {new_city}",
                "prev": old_city,
                "new": new_city,
            })

        # 路过有待取快递的驿站（位置改变或明确 geofence_enter 时触发）
        if (new_place != old_place) or (trigger_reason == "geofence_enter"):
            hit = _match_pending_parcel_station(storage, new_place, new_poi, new_district)
            if hit:
                events.append({
                    "signal_key": "location.place",
                    "event_type": "near_parcel_station",
                    "summary": f"路过待取快递点「{hit['station_name']}」，还有 {hit['count']} 件待取",
                    "prev": old_place or None,
                    "new": hit["station_name"],
                })

    # 2. 锻炼结束（health.workout 出现新一次锻炼记录）
    if "health.workout" in new_signals and new_signals["health.workout"]["status"] == "ok":
        new_w = new_signals["health.workout"].get("value") or {}
        old_w = (prev_signals.get("health.workout") or {}).get("value") or {}
        new_sig = (str(new_w.get("type") or "").strip(), str(new_w.get("date") or "").strip())
        old_sig = (str(old_w.get("type") or "").strip(), str(old_w.get("date") or "").strip())
        if new_sig[0] and new_sig[1] and old_w and new_sig != old_sig:
            mins = new_w.get("minutes")
            dur_str = f" {mins} 分钟" if mins else ""
            events.append({
                "signal_key": "health.workout",
                "event_type": "workout_finished",
                "summary": f"刚完成锻炼：{new_sig[0]}{dur_str}",
                "prev": f"{old_sig[0]} {old_sig[1]}".strip(),
                "new": f"{new_sig[0]} {new_sig[1]}".strip(),
            })

    # 3. 睡眠结束（昨晚睡眠从无数据变为有有效时长）
    if "health.sleep" in new_signals and new_signals["health.sleep"]["status"] == "ok":
        new_s = new_signals["health.sleep"].get("value") or {}
        old_s_rec = prev_signals.get("health.sleep") or {}
        old_s_status = old_s_rec.get("status")
        old_s = old_s_rec.get("value") or {}
        new_h = new_s.get("hours")
        old_h = old_s.get("hours") if old_s_status == "ok" else None
        if isinstance(new_h, (int, float)) and new_h > 0 and (old_h is None or abs(new_h - old_h) >= 0.5):
            events.append({
                "signal_key": "health.sleep",
                "event_type": "sleep_finished",
                "summary": f"昨晚睡眠数据已同步：约 {new_h} 小时",
                "prev": old_h,
                "new": new_h,
            })

    # 4. 低电量告警（保留事件记录，但不列入主动快醒白名单）
    if "device.battery" in new_signals and new_signals["device.battery"]["status"] == "ok":
        new_bat = new_signals["device.battery"].get("value") or {}
        old_bat = (prev_signals.get("device.battery") or {}).get("value") or {}
        new_pct = new_bat.get("percent")
        if new_pct is None and isinstance(new_bat.get("level"), (int, float)):
            new_pct = round(new_bat["level"] * 100) if new_bat["level"] <= 1 else round(new_bat["level"])
        old_pct = old_bat.get("percent")
        if old_pct is None and isinstance(old_bat.get("level"), (int, float)):
            old_pct = round(old_bat["level"] * 100) if old_bat["level"] <= 1 else round(old_bat["level"])
        if isinstance(new_pct, (int, float)) and new_pct <= 15 and (old_pct is None or old_pct > 15):
            events.append({
                "signal_key": "device.battery",
                "event_type": "low_battery",
                "summary": f"手机电量低于 {new_pct}%",
                "prev": old_pct,
                "new": new_pct,
            })

    return events

def ingest_report(
    storage: DreamStorage,
    raw_payload: Dict[str, Any],
    config: Optional[Dict[str, Any]] = None,
) -> Tuple[bool, Dict[str, Any]]:
    env = validate_envelope(raw_payload)
    if storage.has_report(env["report_id"]):
        return True, {"report_id": env["report_id"], "deduplicated": True, "wake_events": []}

    prev = storage.get_all_signals()
    wake_events = _extract_wake_events(prev, env["signals"], storage=storage, trigger_reason=env.get("trigger_reason", ""))
    # Phase4②: 到家且已日落 → 自适应开玄关灯组（已开的跳过，不重复操作）
    # 可选开关：config 中设置 home_auto_lights=true 时，到家且已日落自动开玄关灯
    if config and config.get("home_auto_lights") is True and any(ev.get("event_type") == "arrived_home" for ev in wake_events):
        try:
            from extensions_smarthome import auto_lights_on_arrival
            light_res = auto_lights_on_arrival(config)
            result_bits: List[str] = []
            if light_res.get("turned_on"):
                result_bits.append("已开" + "、".join(light_res["turned_on"]))
            if light_res.get("already_on"):
                result_bits.append("本来就开着" + "、".join(light_res["already_on"]))
            if light_res.get("failed"):
                result_bits.append(f"未开成{len(light_res['failed'])}个")
            if light_res.get("skipped"):
                result_bits.append("未触发开灯：" + str(light_res["skipped"]))
            if not result_bits and light_res.get("error"):
                result_bits.append("开灯失败：" + str(light_res["error"]))
            for ev in wake_events:
                if ev.get("event_type") == "arrived_home":
                    ev["home_lights"] = light_res
                    if result_bits:
                        ev["summary"] = ev.get("summary", "") + "；回家灯：" + "，".join(result_bits)
        except Exception:
            pass
    storage.save_report_and_signals(
        report_id=env["report_id"],
        device_id=env["device_id"],
        schema_version=env["schema_version"],
        client_ts=env["ts"],
        trigger_reason=env["trigger_reason"],
        payload=raw_payload,
        signals=env["signals"],
        wake_events=wake_events,
    )
    try:
        record_report_activity(
            storage,
            env["signals"],
            trigger_reason=env.get("trigger_reason", ""),
            client_ts=env.get("ts"),
            config=config,
        )
    except Exception:
        pass
    return False, {"report_id": env["report_id"], "deduplicated": False, "wake_events": wake_events}


def _extract_battery_percent(bat: Dict[str, Any]) -> Any:
    pct = bat.get("percent")
    if pct is None and "level" in bat and bat.get("level") is not None:
        lvl = bat.get("level")
        if isinstance(lvl, (int, float)) and lvl >= 0:
            pct = round(lvl * 100) if lvl <= 1 else round(lvl)
    return pct


def suggest_chibi_pose(
    signals: Dict[str, Dict[str, Any]],
    pending_count: int,
    pending_todos_count: int = 0,
    in_period: bool = False,
) -> str:
    """Pick the companion scene pose for the App home card."""
    bat = (signals.get("device.battery") or {}).get("value") or {}
    pct = _extract_battery_percent(bat)
    if isinstance(pct, (int, float)) and pct <= 15 and bat.get("state") != "charging":
        return "nap"  # 电量告急，趴桌打盹等你充好电
    hour = datetime.now().hour
    place = ((signals.get("location.place") or {}).get("value") or {}).get("place_name", "")
    if hour >= 23 or hour < 5:
        return "nap"  # 深夜趴桌睡着
    if in_period:
        return "snack"  # 生理期贴贴，端热饮和小零食陪着你
    if pending_count > 0:
        return "parcel_wait"  # 抱着快递盒等你回家
    if place == "家":
        return "snack"  # 居家放松，盘腿吃小零食
    if place and place not in ("家", "未知", "在外面"):
        return "busy"  # 出门在外，忙碌中
    if pending_todos_count > 0 and place == "单位":
        return "busy"
    return "waiting"  # 默认日常，坐小凳子乖乖等你


def _home_summary_line(snap: Optional[Dict[str, Any]]) -> str:
    """把家状态快照压成一句中文，给状态感知用（Phase 4）。"""
    if not snap or not snap.get("ok"):
        return ""
    parts: List[str] = []
    lights = snap.get("lights") or {}
    on = int(lights.get("on") or 0)
    if on:
        names = "、".join(str(n) for n in (lights.get("on_names") or [])[:3])
        parts.append(f"灯开着{on}盏" + (f"（{names}）" if names else ""))
    else:
        parts.append("灯全关")
    tv = snap.get("tv") or {}
    if tv.get("state") == "playing":
        parts.append("电视开着")
    vac = snap.get("vacuum") or {}
    if vac.get("state"):
        parts.append(f"扫地机{ {'docked': '在充电座', 'cleaning': '在扫地', 'returning': '回充中', 'idle': '待机', 'error': '报错'}.get(vac['state'], vac['state']) }")
    _days = vac.get("last_clean_days")
    if isinstance(_days, (int, float)):
        parts.append(f"上次打扫{_days}天前")
        if vac.get("clean_overdue"):
            parts.append("已超7天该打扫了（先清杂物）")
    ps = snap.get("petkit_summary") or {}
    if ps:
        alerts = ps.get("alerts") or []
        if ps.get("occupied"):
            parts.append("猫厕所使用中")
        if alerts:
            parts.append("猫厕所" + "·".join(str(a) for a in alerts))
        elif ps.get("state"):
            parts.append("猫厕所正常")
    wins = snap.get("windows") or {}
    if int(wins.get("total") or 0) > 0:
        open_n = int(wins.get("open") or 0)
        if open_n > 0:
            parts.append(f"{open_n}扇窗开着")
        else:
            parts.append("窗户全关")
    db = snap.get("doorbell_summary") or {}
    batt = db.get("battery")
    if isinstance(batt, (int, float)):
        batt_i = int(round(batt))
        parts.append(f"门铃电量低{batt_i}%" if batt_i <= 20 else f"门铃电量{batt_i}%")
    if not parts:
        return ""
    return "家：" + "，".join(parts)


def _build_home_snapshot(config: Optional[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    if not config:
        return None
    try:
        from extensions_smarthome import home_snapshot
        return home_snapshot(config)
    except Exception:
        return None


def build_clean_summary(
    storage: DreamStorage,
    archive_days: int = 7,
    config: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    signals = storage.get_all_signals()
    pending = storage.list_parcels(status="pending", archive_days=archive_days)
    latest_mood = storage.get_latest_mood()
    duty_status = storage.get_duty_status()
    on_duty_agent = duty_status["on_duty"]
    latest_note = storage.get_latest_companion_note(agent_id=on_duty_agent, channel="duty")
    mailbox_unread = duty_status["mailbox_unread"]
    mailbox_preview = storage.list_mailbox_notes(unread_only=False, limit=3)
    last_meta = storage.get_last_report_meta()
    todos = storage.list_todos(include_done=True)
    pending_todos_count = sum(1 for t in todos if not t["done"])
    period_summary = storage.get_period_summary()
    shift_summary = storage.get_shift_summary()

    cycle_sig = signals.get("health.cycle") or {}
    cycle_val = cycle_sig.get("value") if cycle_sig.get("status") == "ok" else None
    in_period = bool(isinstance(cycle_val, dict) and cycle_val.get("in_period"))
    # Cross-check persisted period records (including synced HealthKit ranges)
    if not in_period and period_summary.get("latest"):
        try:
            from datetime import date as _date
            today = _date.today()
            latest_p = period_summary["latest"]
            sd = _date.fromisoformat(str(latest_p.get("start_date", ""))[:10])
            ed_str = str(latest_p.get("end_date") or "").strip()[:10]
            if ed_str:
                ed = _date.fromisoformat(ed_str)
                in_period = sd <= today <= ed
            else:
                in_period = 0 <= (today - sd).days <= 5
        except Exception:
            pass
    pose = suggest_chibi_pose(signals, len(pending), pending_todos_count=pending_todos_count, in_period=in_period)

    # Group pending parcels by station
    stations: Dict[str, List[Dict[str, Any]]] = {}
    for p in pending:
        stations.setdefault(p["station_name"], []).append({
            "id": p["id"],
            "pickup_code": p["pickup_code"],
            "courier": p["courier"],
            "created_at": p["created_at"],
        })
    station_pending = {k: len(v) for k, v in stations.items()}

    # Human-readable summary lines (safe for AI companion / LLM context)
    lines: List[str] = []
    place_sig = signals.get("location.place")
    if place_sig and place_sig["status"] == "ok" and place_sig["value"]:
        pv = place_sig["value"]
        loc_parts = [p for p in [pv.get("city"), pv.get("district"), pv.get("poi"), pv.get("place_name")] if p]
        seen = []
        for p in loc_parts:
            if p not in seen:
                seen.append(p)
        lines.append(f"位置：{' · '.join(seen) if seen else '未知'}")
    bat_sig = signals.get("device.battery")
    if bat_sig and bat_sig["status"] == "ok" and bat_sig["value"]:
        b = bat_sig["value"]
        pct = _extract_battery_percent(b)
        lines.append(f"电量：{pct}%（{b.get('state', 'unknown')}）")
    steps_sig = signals.get("activity.steps") or signals.get("health.steps")
    if steps_sig:
        if steps_sig["status"] == "ok" and steps_sig["value"] is not None:
            sv = steps_sig["value"]
            step_val = sv.get("steps") if sv.get("steps") is not None else sv.get("count", 0)
            lines.append(f"今日步数：{step_val}")
        elif steps_sig["status"] == "no_data":
            lines.append("今日步数：暂无数据")
    hr_sig = signals.get("health.heart_rate")
    if hr_sig and hr_sig["status"] == "ok" and hr_sig["value"]:
        bpm = hr_sig["value"].get("bpm")
        if bpm is not None:
            lines.append(f"最近心率：{bpm}bpm")
    act_sig = signals.get("health.activity")
    if act_sig and act_sig["status"] == "ok" and act_sig["value"]:
        av = act_sig["value"]
        parts = []
        if av.get("active_energy_kcal") is not None:
            parts.append(f"{av['active_energy_kcal']}千卡")
        if av.get("exercise_minutes") is not None:
            parts.append(f"锻炼{av['exercise_minutes']}分钟")
        if parts:
            lines.append(f"今日活动：{' · '.join(parts)}")
    workout_sig = signals.get("health.workout")
    if workout_sig and workout_sig["status"] == "ok" and workout_sig["value"]:
        wv = workout_sig["value"]
        w_parts = [p for p in [wv.get("type"), f"{wv['minutes']}分钟" if wv.get("minutes") is not None else None] if p]
        if w_parts:
            date_suffix = f"（{wv['date']}）" if wv.get("date") else ""
            lines.append(f"最近锻炼：{' '.join(w_parts)}{date_suffix}")
    sleep_status = compute_sleep_status(storage, signals=signals, config=config)
    if sleep_status.get("summary_line"):
        lines.append(sleep_status["summary_line"])
    cal_sig = signals.get("calendar.today")
    if cal_sig and cal_sig["status"] == "ok" and cal_sig["value"]:
        events = cal_sig["value"].get("events") or []
        if events:
            lines.append(f"今日日程：{len(events)}项（最近：{events[0].get('title', '未命名')}）")
    if cycle_sig and cycle_sig["status"] == "ok" and isinstance(cycle_val, dict):
        if cycle_val.get("in_period"):
            lines.append("生理期：进行中")
        elif cycle_val.get("last_start"):
            lines.append(f"最近生理期：{cycle_val.get('last_start')}")
    if pending:
        station_str = "、".join(f"{k}({len(v)}件)" for k, v in stations.items())
        lines.append(f"待取快递：{len(pending)}件 [{station_str}]")
    if pending_todos_count > 0:
        lines.append(f"待办未完成：{pending_todos_count}项")
    if latest_mood:
        lines.append(f"心情贴纸：{latest_mood['sticker']}" + (f"（{latest_mood['note']}）" if latest_mood["note"] else ""))
    if shift_summary.get("today"):
        ts = shift_summary["today"]
        t_tag = "" if not ts.get("special_tag") else f"[{ '早孕' if ts['special_tag'] == 'early_pregnancy' else '内分泌' }]"
        lines.append(f"今日排班：{ts.get('short_label') or ts.get('raw_label')}{t_tag}")
    if shift_summary.get("tomorrow"):
        tms = shift_summary["tomorrow"]
        tm_tag = "" if not tms.get("special_tag") else f"[{ '早孕' if tms['special_tag'] == 'early_pregnancy' else '内分泌' }]"
        lines.append(f"明日排班：{tms.get('short_label') or tms.get('raw_label')}{tm_tag}")

    weather_data: Optional[Dict[str, Any]] = None
    if place_sig and place_sig["status"] == "ok" and isinstance(place_sig.get("value"), dict):
        pv = place_sig["value"]
        if pv.get("lat_approx") is not None and pv.get("lon_approx") is not None:
            weather_data = fetch_weather(pv.get("lat_approx"), pv.get("lon_approx"))
    w_line = weather_summary_line(weather_data)
    if w_line:
        lines.append(w_line)

    home_snap = _build_home_snapshot(config)
    home_line = _home_summary_line(home_snap)
    if home_line:
        lines.append(home_line)

    return {
        "updated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "weather": weather_data,
        "home": {
            "ok": bool(home_snap and home_snap.get("ok")),
            "line": home_line,
            "snapshot": {
                k: home_snap.get(k)
                for k in ("lights", "tv", "vacuum", "petkit", "petkit_summary", "windows", "curtains", "doorbell", "doorbell_summary", "sun", "counts")
                if isinstance(home_snap, dict) and home_snap.get(k) is not None
            } if isinstance(home_snap, dict) else None,
        },
        "last_report": last_meta,
        "chibi_pose": pose,
        "signals": signals,
        "pending_parcels_count": len(pending),
        "pending_by_station": stations,
        "station_pending": station_pending,
        "todos": todos,
        "pending_todos_count": pending_todos_count,
        "period_summary": period_summary,
        "shift_summary": shift_summary,
        "latest_mood": latest_mood,
        "sleep_status": sleep_status,
        "duty": duty_status,
        "companion_note": latest_note,
        "mailbox_unread_count": mailbox_unread,
        "mailbox_preview": mailbox_preview,
        "recent_wake_events": storage.get_recent_wake_events(limit=5),
        "summary_text": " | ".join(lines) if lines else "暂无状态上报",
    }
