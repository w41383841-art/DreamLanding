#!/usr/bin/env python3
"""Bidirectional sync between Mac mini DreamLanding (8795) and Linux qinganew-host.

1. Drains any pending JSONL commands from Linux inbox.jsonl (shifts, todos, notes, periods)
   and applies them to local DreamLanding http://127.0.0.1:8795.
2. Fetches the full read-only snapshot from DreamLanding and pushes it atomically to
   Linux ~/.local/share/dreamlanding/state.json (shared by both QINGANEW and calebGA).
"""

from __future__ import annotations

import json
import subprocess
import sys
import urllib.request
from typing import Any, Dict, List

CONFIG_PATH = "/Users/yanghongyan/.gemini/antigravity/scratch/DreamLanding/server/config.json"
BASE_URL = "http://127.0.0.1:8795"
REMOTE_HOST = "odyssey@100.127.244.36"
REMOTE_DIR = "/home/odyssey/.local/share/dreamlanding"
REMOTE_STATE = f"{REMOTE_DIR}/state.json"
REMOTE_INBOX = f"{REMOTE_DIR}/inbox.jsonl"
SSH_KEY = "/Users/yanghongyan/.ssh/id_ed25519"


def _api(token: str, method: str, path: str, body: Any = None) -> Any:
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req = urllib.request.Request(f"{BASE_URL}{path}", data=data, method=method)
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", "application/json")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=8) as resp:
        raw = resp.read().decode("utf-8")
        return json.loads(raw) if raw else {}


def _ssh(cmd: str, input_bytes: bytes | None = None, timeout: int = 12) -> bytes:
    args = [
        "ssh",
        "-o", "BatchMode=yes",
        "-o", "ConnectTimeout=5",
        "-i", SSH_KEY,
        REMOTE_HOST,
        cmd,
    ]
    res = subprocess.run(args, input=input_bytes, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout)
    if res.returncode != 0:
        raise RuntimeError(res.stderr.decode("utf-8", errors="ignore").strip() or f"ssh exit {res.returncode}")
    return res.stdout


def drain_inbox(token: str) -> int:
    """Atomically fetch and clear inbox.jsonl on Linux, then apply commands to 8795."""
    script = (
        f"mkdir -p {REMOTE_DIR} && "
        f"if [ -s {REMOTE_INBOX} ]; then "
        f"mv {REMOTE_INBOX} {REMOTE_INBOX}.processing && "
        f"cat {REMOTE_INBOX}.processing && rm -f {REMOTE_INBOX}.processing; "
        f"fi"
    )
    raw = _ssh(script).decode("utf-8", errors="ignore").strip()
    if not raw:
        return 0

    applied = 0
    for line in raw.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            cmd = json.loads(line)
            kind = str(cmd.get("type") or "").strip().lower()
            if kind == "shift":
                _api(token, "POST", "/api/shifts", {
                    "shift_date": cmd["shift_date"],
                    "raw_label": cmd["raw_label"],
                    "note": cmd.get("note", ""),
                    "source": cmd.get("source", "wechat"),
                })
                applied += 1
            elif kind == "shifts_bulk":
                _api(token, "POST", "/api/shifts/bulk", {
                    "items": cmd["items"],
                    "source": cmd.get("source", "wechat"),
                })
                applied += 1
            elif kind == "todo":
                _api(token, "POST", "/api/todos", {
                    "title": cmd["title"],
                    "due_date": cmd.get("due_date", ""),
                    "priority": int(cmd.get("priority", 0)),
                })
                applied += 1
            elif kind == "note":
                _api(token, "POST", "/api/note", {
                    "message": cmd["message"],
                })
                applied += 1
            elif kind == "period":
                _api(token, "POST", "/api/periods", {
                    "start_date": cmd["start_date"],
                    "end_date": cmd.get("end_date", ""),
                    "flow": cmd.get("flow", "normal"),
                    "note": cmd.get("note", ""),
                })
                applied += 1
        except Exception as e:
            sys.stderr.write(f"[push_state] inbox item failed ({line[:80]}): {e}\n")
    return applied


def build_snapshot(token: str) -> Dict[str, Any]:
    summary = _api(token, "GET", "/api/state/summary")
    parcels_res = _api(token, "GET", "/api/parcels?status=pending")
    todos_res = _api(token, "GET", "/api/todos?include_done=0")

    signals = summary.get("signals") or {}
    loc = ((signals.get("location.place") or {}).get("value") or {})
    bat = ((signals.get("device.battery") or {}).get("value") or {})
    steps = ((signals.get("health.steps") or {}).get("value") or {})
    hr = ((signals.get("health.heart_rate") or {}).get("value") or {})
    slp = ((signals.get("health.sleep") or {}).get("value") or {})

    weather = summary.get("weather") or {}
    period = summary.get("period_summary") or {}
    latest_period = period.get("latest") or None
    shift = summary.get("shift_summary") or {}

    parcels: List[Dict[str, str]] = [
        {
            "pickup_code": str(p.get("pickup_code") or ""),
            "station_name": str(p.get("station_name") or ""),
            "courier": str(p.get("courier") or ""),
        }
        for p in (parcels_res.get("items") or [])[:10]
    ]
    todos: List[Dict[str, Any]] = [
        {
            "id": t.get("id"),
            "title": str(t.get("title") or "")[:120],
            "due_date": str(t.get("due_date") or ""),
        }
        for t in (todos_res.get("items") or [])[:15]
    ]

    return {
        "updated_at": summary.get("updated_at"),
        "summary_text": summary.get("summary_text"),
        "location": loc.get("place_name") or "",
        "battery_percent": bat.get("percent"),
        "weather": {
            "condition": weather.get("condition"),
            "temp": weather.get("temp"),
            "feels_like": weather.get("feels_like"),
            "temp_min": weather.get("temp_min"),
            "temp_max": weather.get("temp_max"),
            "tip": weather.get("tip"),
        } if weather else None,
        "health": {
            "steps": steps.get("count"),
            "heart_rate_bpm": hr.get("bpm"),
            "sleep_hours": slp.get("hours"),
        },
        "sleep_status": {
            "state": (summary.get("sleep_status") or {}).get("state"),
            "is_inferred_state": (summary.get("sleep_status") or {}).get("is_inferred_state"),
            "state_since_hm": (summary.get("sleep_status") or {}).get("state_since_hm"),
        },
        "pending_parcels_count": summary.get("pending_parcels_count", 0),
        "parcels": parcels,
        "pending_todos_count": summary.get("pending_todos_count", 0),
        "todos": todos,
        "period_summary": {
            "count": period.get("count", 0),
            "avg_cycle_days": period.get("avg_cycle_days"),
            "predicted_next_start": period.get("predicted_next_start"),
            "latest": {
                "start_date": latest_period.get("start_date"),
                "end_date": latest_period.get("end_date"),
                "flow": latest_period.get("flow"),
                "note": latest_period.get("note"),
            } if isinstance(latest_period, dict) else None,
        },
        "shift_summary": {
            "today": shift.get("today"),
            "tomorrow": shift.get("tomorrow"),
            "upcoming": (shift.get("upcoming") or [])[:7],
        },
        "latest_mood": summary.get("latest_mood"),
        "companion_note": summary.get("companion_note"),
        "home": (summary.get("home") or {}).get("line") or "",
    }


def main() -> None:
    cfg = json.load(open(CONFIG_PATH, "r", encoding="utf-8"))
    token = str(cfg["bearer_token"])
    applied = drain_inbox(token)
    snap = build_snapshot(token)
    raw = json.dumps(snap, ensure_ascii=False, indent=2).encode("utf-8")
    _ssh(
        f"mkdir -p {REMOTE_DIR} && umask 077 && cat > {REMOTE_STATE}.tmp && mv {REMOTE_STATE}.tmp {REMOTE_STATE}",
        input_bytes=raw,
    )
    if applied:
        print(f"applied {applied} inbox command(s), pushed state.json")


if __name__ == "__main__":
    main()
