"""Standalone DreamLanding state bridge plugin for QINGANEW & calebGA (zero core edits).

Reads the shared read-only DreamLanding full snapshot from
~/.local/share/dreamlanding/state.json (<1ms, zero network latency)
and injects it cleanly into messages during llm_before with explicit
non-confusion framing. Skips group turns for privacy.
"""

from __future__ import annotations

import json
import os
import sys
from typing import Any, Dict

from plugins.hooks import register

_PLUGIN_DIR = os.path.dirname(os.path.abspath(__file__))
_CONFIG_PATH = os.path.join(_PLUGIN_DIR, "dreamlanding_bridge_config.json")
_SHARED_STATE_FILE = os.path.expanduser("~/.local/share/dreamlanding/state.json")
_FALLBACK_STATE_FILE = os.path.join(_PLUGIN_DIR, "dreamlanding_state.json")
_TAG = "[宁儿的实时状态 — 只读，不是你自己的状态]"

_cache_block: str = ""
_cfg_mtime: float = 0.0
_cfg_data: Dict[str, Any] = {}
_state_mtime: float = 0.0
_state_path_used: str = ""


def _load_config() -> Dict[str, Any]:
    global _cfg_mtime, _cfg_data
    try:
        st = os.stat(_CONFIG_PATH)
        if st.st_mtime != _cfg_mtime:
            with open(_CONFIG_PATH, "r", encoding="utf-8") as f:
                _cfg_data = json.load(f)
            _cfg_mtime = st.st_mtime
    except Exception:
        return {}
    return _cfg_data if isinstance(_cfg_data, dict) else {}


def _is_group_turn(ctx: Dict[str, Any]) -> bool:
    for key in ("is_group", "group_mode"):
        if ctx.get(key):
            return True
    handler = ctx.get("handler")
    if handler is not None:
        session = getattr(handler, "session_id", "") or ""
        if "group" in str(session).lower():
            return True
    return False


def _format_snapshot(d: Dict[str, Any]) -> str:
    lines = [
        _TAG,
        "以下来自 DreamLanding 的宁儿手机与生活实时全量快照（只读，不要当作你自己的状态）：",
    ]
    if d.get("summary_text"):
        lines.append(f"- 总览：{d['summary_text']}")
    else:
        parts = []
        if d.get("location"):
            parts.append(f"位置：{d['location']}")
        if d.get("battery_percent") is not None:
            parts.append(f"电量：{d['battery_percent']}%")
        if parts:
            lines.append("- " + " | ".join(parts))

    h = d.get("health") or {}
    hbits = []
    if h.get("steps") is not None:
        hbits.append(f"步数 {h['steps']}")
    if h.get("heart_rate_bpm") is not None:
        hbits.append(f"心率 {h['heart_rate_bpm']}bpm")
    if h.get("sleep_hours") is not None:
        hbits.append(f"昨晚睡眠 {h['sleep_hours']}小时")
    if hbits:
        lines.append("- 手环健康：" + " / ".join(hbits))

    parcels = d.get("parcels") or []
    if parcels:
        p_txt = "；".join(
            f"{p.get('station_name') or '驿站'} {p.get('pickup_code')}"
            for p in parcels[:6]
        )
        lines.append(f"- 待取包裹（{d.get('pending_parcels_count', len(parcels))}）：{p_txt}")

    todos = d.get("todos") or []
    if todos:
        t_txt = "；".join(str(t.get("title") or "")[:40] for t in todos[:8])
        lines.append(f"- 未完成待办（{d.get('pending_todos_count', len(todos))}）：{t_txt}")

    shift = d.get("shift_summary") or {}
    sbits = []
    if isinstance(shift.get("today"), dict) and shift["today"].get("raw_label"):
        sbits.append(f"今日 {shift['today']['raw_label']}")
    if isinstance(shift.get("tomorrow"), dict) and shift["tomorrow"].get("raw_label"):
        sbits.append(f"明日 {shift['tomorrow']['raw_label']}")
    upcoming = shift.get("upcoming") or []
    if not sbits and upcoming:
        sbits = [f"{x.get('shift_date','')[5:]} {x.get('raw_label','')}" for x in upcoming[:5]]
    if sbits:
        lines.append("- 排班：" + " / ".join(sbits))

    period = d.get("period_summary") or {}
    if period.get("count"):
        latest = period.get("latest") or {}
        pmsg = f"已记录{period['count']}次"
        if period.get("avg_cycle_days"):
            pmsg += f"，平均周期{period['avg_cycle_days']}天"
        if period.get("predicted_next_start"):
            pmsg += f"，预计下次{period['predicted_next_start']}"
        if latest.get("start_date"):
            pmsg += f"，最近一次 {latest['start_date']}"
            if latest.get("end_date"):
                pmsg += f"~{latest['end_date']}"
            if latest.get("note"):
                pmsg += f"（{latest['note']}）"
        lines.append(f"- 经期：{pmsg}")

    note = d.get("companion_note")
    if isinstance(note, dict) and note.get("message"):
        lines.append(f"- 上次留给宁儿的小纸条：「{note['message']}」")

    updated = str(d.get("updated_at") or "").strip()
    if updated:
        lines.append(f"- 快照时间：{updated[:19].replace('T', ' ')}")
    return "\n".join(lines)


def fetch_state_block(force: bool = False) -> str:
    global _cache_block, _state_mtime, _state_path_used
    cfg = _load_config()
    if cfg and not cfg.get("enabled", True):
        return ""

    candidates = [
        str(cfg.get("state_file") or "").strip(),
        _SHARED_STATE_FILE,
        _FALLBACK_STATE_FILE,
    ]
    path = next((p for p in candidates if p and os.path.exists(p)), "")
    if not path:
        return ""

    try:
        st = os.stat(path)
        if force or st.st_mtime != _state_mtime or path != _state_path_used or not _cache_block:
            with open(path, "r", encoding="utf-8") as f:
                payload = json.load(f)
            _cache_block = _format_snapshot(payload)
            _state_mtime = st.st_mtime
            _state_path_used = path
        return _cache_block
    except Exception:
        return ""


@register("llm_before")
def inject_dreamlanding_state(ctx: Dict[str, Any]) -> Dict[str, Any]:
    try:
        cfg = _load_config()
        if not cfg.get("inject_in_groups", False) and _is_group_turn(ctx):
            return ctx
        messages = ctx.get("messages")
        if not isinstance(messages, list):
            return ctx

        block = fetch_state_block()
        if not block:
            return ctx

        for i in range(len(messages) - 1, -1, -1):
            m = messages[i]
            if isinstance(m, dict) and m.get("role") == "system" and _TAG in str(m.get("content") or ""):
                messages.pop(i)

        insert_idx = 1 if (messages and isinstance(messages[0], dict) and messages[0].get("role") == "system") else 0
        messages.insert(insert_idx, {"role": "system", "content": block})
    except Exception as e:
        sys.stderr.write(f"[dreamlanding_bridge] skip: {e}\n")
    return ctx


sys.stderr.write("[dreamlanding_bridge] plugin loaded (shared full snapshot)\n")
