"""SQLite persistence layer for DreamLanding Mac receiver."""

from __future__ import annotations

import json
import re
import sqlite3
import threading
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


class DreamStorage:
    def __init__(self, db_path: Path) -> None:
        self.db_path = Path(db_path)
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(str(self.db_path), check_same_thread=False)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA journal_mode=WAL;")
        conn.execute("PRAGMA foreign_keys=ON;")
        return conn

    def _init_db(self) -> None:
        with self._lock, self._connect() as conn:
            conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS raw_reports (
                    report_id TEXT PRIMARY KEY,
                    device_id TEXT NOT NULL,
                    schema_version TEXT NOT NULL,
                    client_ts TEXT NOT NULL,
                    received_at TEXT NOT NULL,
                    trigger_reason TEXT NOT NULL,
                    payload_json TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS signal_state (
                    signal_key TEXT PRIMARY KEY,
                    status TEXT NOT NULL,
                    value_json TEXT,
                    observed_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS wake_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    report_id TEXT NOT NULL,
                    signal_key TEXT NOT NULL,
                    event_type TEXT NOT NULL,
                    summary TEXT NOT NULL,
                    prev_value_json TEXT,
                    new_value_json TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS parcels (
                    id TEXT PRIMARY KEY,
                    pickup_code TEXT NOT NULL,
                    station_name TEXT NOT NULL,
                    courier TEXT NOT NULL DEFAULT '',
                    raw_text TEXT NOT NULL DEFAULT '',
                    source TEXT NOT NULL DEFAULT 'ocr',
                    status TEXT NOT NULL DEFAULT 'pending',
                    created_at TEXT NOT NULL,
                    picked_at TEXT
                );

                CREATE TABLE IF NOT EXISTS mood_notes (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    sticker TEXT NOT NULL,
                    note TEXT NOT NULL DEFAULT '',
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS companion_notes (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    message TEXT NOT NULL,
                    agent_id TEXT NOT NULL DEFAULT 'sylus',
                    channel TEXT NOT NULL DEFAULT 'duty',
                    is_read INTEGER NOT NULL DEFAULT 0,
                    created_at TEXT NOT NULL,
                    read_at TEXT
                );

                CREATE TABLE IF NOT EXISTS todos (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT NOT NULL,
                    done INTEGER NOT NULL DEFAULT 0,
                    due_date TEXT NOT NULL DEFAULT '',
                    priority INTEGER NOT NULL DEFAULT 0,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS periods (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    start_date TEXT NOT NULL,
                    end_date TEXT NOT NULL DEFAULT '',
                    flow TEXT NOT NULL DEFAULT 'normal',
                    note TEXT NOT NULL DEFAULT '',
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS station_fences (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    station_name TEXT NOT NULL DEFAULT '',
                    radius_meters REAL NOT NULL DEFAULT 150.0,
                    label_only INTEGER NOT NULL DEFAULT 1,
                    enabled INTEGER NOT NULL DEFAULT 1,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS app_meta (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS shifts (
                    shift_date TEXT PRIMARY KEY,
                    raw_label TEXT NOT NULL,
                    shift_type TEXT NOT NULL DEFAULT 'other',
                    short_label TEXT NOT NULL DEFAULT '',
                    special_tag TEXT NOT NULL DEFAULT '',
                    is_rest INTEGER NOT NULL DEFAULT 0,
                    note TEXT NOT NULL DEFAULT '',
                    source TEXT NOT NULL DEFAULT 'manual',
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS sleep_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    event_type TEXT NOT NULL,
                    event_ts TEXT NOT NULL,
                    source TEXT NOT NULL,
                    metadata TEXT NOT NULL DEFAULT '{}'
                );

                CREATE TABLE IF NOT EXISTS sleep_sessions (
                    id TEXT PRIMARY KEY,
                    start_at TEXT NOT NULL,
                    end_at TEXT,
                    duration_hours REAL,
                    source TEXT NOT NULL,
                    is_inferred INTEGER NOT NULL DEFAULT 0,
                    confidence TEXT NOT NULL DEFAULT 'medium',
                    wakes_count INTEGER NOT NULL DEFAULT 0,
                    wake_times TEXT NOT NULL DEFAULT '[]',
                    end_reason TEXT NOT NULL DEFAULT ''
                );
                """
            )
            # Safe additive migrations for companion_notes (multi-agent duty & mailbox)
            cols = {
                str(r["name"])
                for r in conn.execute("PRAGMA table_info(companion_notes)").fetchall()
            }
            if "agent_id" not in cols:
                conn.execute("ALTER TABLE companion_notes ADD COLUMN agent_id TEXT NOT NULL DEFAULT 'sylus'")
            if "channel" not in cols:
                conn.execute("ALTER TABLE companion_notes ADD COLUMN channel TEXT NOT NULL DEFAULT 'duty'")
            if "is_read" not in cols:
                conn.execute("ALTER TABLE companion_notes ADD COLUMN is_read INTEGER NOT NULL DEFAULT 0")

    def get_meta(self, key: str) -> Optional[str]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT value FROM app_meta WHERE key = ?", (key,)).fetchone()
            return str(row["value"]) if row else None

    def set_meta(self, key: str, value: str) -> None:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                INSERT INTO app_meta (key, value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET
                    value = excluded.value,
                    updated_at = excluded.updated_at
                """,
                (key, str(value), now),
            )

    def has_report(self, report_id: str) -> bool:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT 1 FROM raw_reports WHERE report_id = ?", (report_id,)
            ).fetchone()
            return row is not None

    def save_report_and_signals(
        self,
        report_id: str,
        device_id: str,
        schema_version: str,
        client_ts: str,
        trigger_reason: str,
        payload: Dict[str, Any],
        signals: Dict[str, Dict[str, Any]],
        wake_events: List[Dict[str, Any]],
    ) -> None:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                INSERT INTO raw_reports (
                    report_id, device_id, schema_version, client_ts,
                    received_at, trigger_reason, payload_json
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    report_id,
                    device_id,
                    schema_version,
                    client_ts,
                    now,
                    trigger_reason,
                    json.dumps(payload, ensure_ascii=False),
                ),
            )
            for key, sig in signals.items():
                conn.execute(
                    """
                    INSERT INTO signal_state (signal_key, status, value_json, observed_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(signal_key) DO UPDATE SET
                        status=excluded.status,
                        value_json=excluded.value_json,
                        observed_at=excluded.observed_at,
                        updated_at=excluded.updated_at
                    """,
                    (
                        key,
                        sig["status"],
                        json.dumps(sig.get("value"), ensure_ascii=False)
                        if sig.get("value") is not None
                        else None,
                        sig.get("observed_at") or client_ts,
                        now,
                    ),
                )
            for ev in wake_events:
                conn.execute(
                    """
                    INSERT INTO wake_events (
                        report_id, signal_key, event_type, summary,
                        prev_value_json, new_value_json, created_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        report_id,
                        ev["signal_key"],
                        ev["event_type"],
                        ev["summary"],
                        json.dumps(ev.get("prev"), ensure_ascii=False)
                        if ev.get("prev") is not None
                        else None,
                        json.dumps(ev.get("new"), ensure_ascii=False)
                        if ev.get("new") is not None
                        else None,
                        now,
                    ),
                )

    def get_all_signals(self) -> Dict[str, Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT signal_key, status, value_json, observed_at, updated_at FROM signal_state"
            ).fetchall()
            out: Dict[str, Dict[str, Any]] = {}
            for r in rows:
                out[r["signal_key"]] = {
                    "status": r["status"],
                    "value": json.loads(r["value_json"]) if r["value_json"] is not None else None,
                    "observed_at": r["observed_at"],
                    "updated_at": r["updated_at"],
                }
            return out

    def get_recent_wake_events(self, limit: int = 10) -> List[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT id, signal_key, event_type, summary, created_at FROM wake_events ORDER BY id DESC LIMIT ?",
                (limit,),
            ).fetchall()
            return [dict(r) for r in rows]

    def get_last_report_meta(self) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT report_id, device_id, client_ts, received_at, trigger_reason FROM raw_reports ORDER BY received_at DESC LIMIT 1"
            ).fetchone()
            return dict(row) if row else None

    # ---- Parcels ----
    def list_parcels(self, status: Optional[str] = None, archive_days: int = 7) -> List[Dict[str, Any]]:
        cutoff = (datetime.now(timezone.utc) - timedelta(days=archive_days)).isoformat(timespec="seconds")
        with self._lock, self._connect() as conn:
            if status in ("pending", "picked"):
                rows = conn.execute(
                    """
                    SELECT * FROM parcels
                    WHERE status = ?
                      AND (status = 'pending' OR picked_at >= ?)
                    ORDER BY created_at DESC
                    """,
                    (status, cutoff),
                ).fetchall()
            else:
                rows = conn.execute(
                    """
                    SELECT * FROM parcels
                    WHERE status = 'pending' OR picked_at >= ?
                    ORDER BY CASE status WHEN 'pending' THEN 0 ELSE 1 END, created_at DESC
                    """,
                    (cutoff,),
                ).fetchall()
            return [dict(r) for r in rows]

    def add_parcel_with_flag(
        self,
        pickup_code: str,
        station_name: str,
        courier: str = "",
        raw_text: str = "",
        source: str = "ocr",
        parcel_id: Optional[str] = None,
    ) -> tuple[Dict[str, Any], bool]:
        pid = parcel_id or str(uuid.uuid4())
        now = utc_now_iso()
        code_clean = pickup_code.strip()
        station_clean = re.sub(r"[|｜│丨·•・]+", " ", station_name).strip()
        station_clean = re.sub(r"\s{2,}", " ", station_clean)
        station_key = re.sub(r"[\s|｜│丨/\\·•・,，。.;；:：、!！?？()（）\[\]【】-]+", "", station_clean).lower()
        with self._lock, self._connect() as conn:
            existing_rows = conn.execute(
                "SELECT * FROM parcels WHERE pickup_code = ? AND status = 'pending'",
                (code_clean,),
            ).fetchall()
            for er in existing_rows:
                ekey = re.sub(r"[\s|｜│丨/\\·•・,，。.;；:：、!！?？()（）\[\]【】-]+", "", str(er["station_name"])).lower()
                if ekey == station_key:
                    return dict(er), False
            # Also avoid re-adding the exact same SMS pickup code already picked within last 3 days
            if source in ("sms", "chatdb"):
                recent_cutoff = (datetime.now(timezone.utc) - timedelta(days=3)).isoformat(timespec="seconds")
                recent_picked = conn.execute(
                    """
                    SELECT * FROM parcels
                    WHERE pickup_code = ? AND status = 'picked' AND picked_at >= ?
                    ORDER BY picked_at DESC LIMIT 1
                    """,
                    (code_clean, recent_cutoff),
                ).fetchone()
                if recent_picked:
                    return dict(recent_picked), False
            conn.execute(
                """
                INSERT INTO parcels (id, pickup_code, station_name, courier, raw_text, source, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 'pending', ?)
                """,
                (pid, code_clean, station_clean, courier.strip(), raw_text, source, now),
            )
            row = conn.execute("SELECT * FROM parcels WHERE id = ?", (pid,)).fetchone()
            return dict(row), True

    def add_parcel(
        self,
        pickup_code: str,
        station_name: str,
        courier: str = "",
        raw_text: str = "",
        source: str = "ocr",
        parcel_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        item, _ = self.add_parcel_with_flag(
            pickup_code=pickup_code,
            station_name=station_name,
            courier=courier,
            raw_text=raw_text,
            source=source,
            parcel_id=parcel_id,
        )
        return item

    def update_parcel(
        self,
        parcel_id: str,
        status: Optional[str] = None,
        station_name: Optional[str] = None,
        pickup_code: Optional[str] = None,
        courier: Optional[str] = None,
    ) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM parcels WHERE id = ?", (parcel_id,)).fetchone()
            if not row:
                return None
            new_status = status if status in ("pending", "picked") else row["status"]
            picked_at = utc_now_iso() if new_status == "picked" and row["status"] != "picked" else (None if new_status == "pending" else row["picked_at"])
            conn.execute(
                """
                UPDATE parcels
                SET status = ?, station_name = ?, pickup_code = ?, courier = ?, picked_at = ?
                WHERE id = ?
                """,
                (
                    new_status,
                    station_name.strip() if station_name is not None else row["station_name"],
                    pickup_code.strip() if pickup_code is not None else row["pickup_code"],
                    courier.strip() if courier is not None else row["courier"],
                    picked_at,
                    parcel_id,
                ),
            )
            updated = conn.execute("SELECT * FROM parcels WHERE id = ?", (parcel_id,)).fetchone()
            return dict(updated)

    def delete_parcel(self, parcel_id: str) -> bool:
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM parcels WHERE id = ?", (parcel_id,))
            return cur.rowcount > 0

    # ---- Mood stickers & Companion notes ----
    def add_mood(self, sticker: str, note: str = "") -> Dict[str, Any]:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            cur = conn.execute(
                "INSERT INTO mood_notes (sticker, note, created_at) VALUES (?, ?, ?)",
                (sticker.strip(), note.strip(), now),
            )
            row = conn.execute("SELECT * FROM mood_notes WHERE id = ?", (cur.lastrowid,)).fetchone()
            return dict(row)

    def get_latest_mood(self) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM mood_notes ORDER BY id DESC LIMIT 1").fetchone()
            return dict(row) if row else None

    def set_companion_note(
        self,
        message: str,
        agent_id: str = "sylus",
        channel: str = "duty",
    ) -> Dict[str, Any]:
        now = utc_now_iso()
        aid = (agent_id or "sylus").strip().lower()
        ch = "mailbox" if channel == "mailbox" else "duty"
        is_read = 1 if ch == "duty" else 0
        with self._lock, self._connect() as conn:
            cur = conn.execute(
                "INSERT INTO companion_notes (message, agent_id, channel, is_read, created_at) VALUES (?, ?, ?, ?, ?)",
                (message.strip(), aid, ch, is_read, now),
            )
            row = conn.execute("SELECT * FROM companion_notes WHERE id = ?", (cur.lastrowid,)).fetchone()
            return dict(row)

    def get_latest_companion_note(
        self,
        agent_id: Optional[str] = None,
        channel: Optional[str] = "duty",
    ) -> Optional[Dict[str, Any]]:
        clauses = []
        params: List[Any] = []
        if channel:
            clauses.append("channel = ?")
            params.append(channel)
        if agent_id:
            clauses.append("agent_id = ?")
            params.append(agent_id.strip().lower())
        where = f"WHERE {' AND '.join(clauses)}" if clauses else ""
        with self._lock, self._connect() as conn:
            row = conn.execute(
                f"SELECT * FROM companion_notes {where} ORDER BY id DESC LIMIT 1",
                tuple(params),
            ).fetchone()
            return dict(row) if row else None

    def list_mailbox_notes(
        self,
        unread_only: bool = False,
        agent_id: Optional[str] = None,
        limit: int = 30,
    ) -> List[Dict[str, Any]]:
        clauses = ["channel = 'mailbox'"]
        params: List[Any] = []
        if unread_only:
            clauses.append("is_read = 0")
        if agent_id:
            clauses.append("agent_id = ?")
            params.append(agent_id.strip().lower())
        params.append(max(1, min(int(limit), 100)))
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                f"SELECT * FROM companion_notes WHERE {' AND '.join(clauses)} ORDER BY id DESC LIMIT ?",
                tuple(params),
            ).fetchall()
            return [dict(r) for r in rows]

    def count_unread_mailbox(self, agent_id: Optional[str] = None) -> int:
        clauses = ["channel = 'mailbox'", "is_read = 0"]
        params: List[Any] = []
        if agent_id:
            clauses.append("agent_id = ?")
            params.append(agent_id.strip().lower())
        with self._lock, self._connect() as conn:
            row = conn.execute(
                f"SELECT COUNT(*) AS cnt FROM companion_notes WHERE {' AND '.join(clauses)}",
                tuple(params),
            ).fetchone()
            return int(row["cnt"]) if row else 0

    def mark_mailbox_read(
        self,
        note_id: Optional[int] = None,
        agent_id: Optional[str] = None,
    ) -> int:
        now = utc_now_iso()
        clauses = ["channel = 'mailbox'", "is_read = 0"]
        params: List[Any] = [now]
        if note_id is not None:
            clauses.append("id = ?")
            params.append(int(note_id))
        if agent_id:
            clauses.append("agent_id = ?")
            params.append(agent_id.strip().lower())
        with self._lock, self._connect() as conn:
            cur = conn.execute(
                f"UPDATE companion_notes SET is_read = 1, read_at = ? WHERE {' AND '.join(clauses)}",
                tuple(params),
            )
            return int(cur.rowcount or 0)

    # ---- Multi-character duty rotation (odd/even day + today-only override) ----
    @staticmethod
    def _scheduled_agent_for_day(day_obj: Any) -> str:
        # Odd day -> sylus (秦彻), Even day -> caleb (夏以昼)
        return "sylus" if (day_obj.day % 2 == 1) else "caleb"

    def get_duty_status(self, today_str: Optional[str] = None) -> Dict[str, Any]:
        from datetime import date as _date

        today = _date.fromisoformat(today_str) if today_str else _date.today()
        t_str = today.isoformat()
        scheduled = self._scheduled_agent_for_day(today)
        ov_date = self.get_meta("duty_override_date")
        ov_agent = (self.get_meta("duty_override_agent") or "").strip().lower()
        is_override = (ov_date == t_str) and (ov_agent in ("sylus", "caleb"))
        on_duty = ov_agent if is_override else scheduled
        return {
            "today": t_str,
            "on_duty": on_duty,
            "scheduled": scheduled,
            "is_override": is_override,
            "rule": "odd_sylus_even_caleb",
            "agents": {
                "sylus": {"id": "sylus", "name": "秦彻", "short": "彻"},
                "caleb": {"id": "caleb", "name": "夏以昼", "short": "昼"},
            },
            "mailbox_unread": self.count_unread_mailbox(),
        }

    def set_duty_override(self, agent_id: Optional[str], today_str: Optional[str] = None) -> Dict[str, Any]:
        from datetime import date as _date

        today = _date.fromisoformat(today_str) if today_str else _date.today()
        t_str = today.isoformat()
        aid = (agent_id or "").strip().lower()
        if aid in ("", "auto", "none", "clear"):
            self.set_meta("duty_override_date", "")
            self.set_meta("duty_override_agent", "")
        elif aid in ("sylus", "caleb"):
            self.set_meta("duty_override_date", t_str)
            self.set_meta("duty_override_agent", aid)
        else:
            raise ValueError("agent_id must be 'sylus', 'caleb', or 'auto'")
        return self.get_duty_status(today_str=t_str)

    # ---- Todos ----
    @staticmethod
    def _normalize_todo(row: sqlite3.Row | Dict[str, Any]) -> Dict[str, Any]:
        d = dict(row)
        done_bool = bool(d.get("done", 0))
        due_text = str(d.get("due_date") or "")
        prio = int(d.get("priority") or 0)
        updated_at = str(d.get("updated_at") or "")
        return {
            "id": int(d["id"]),
            "title": str(d["title"]),
            "done": done_bool,
            "due_text": due_text,
            "due_date": due_text,
            "prio": prio,
            "priority": prio,
            "created_at": str(d.get("created_at") or ""),
            "updated_at": updated_at,
            "done_at": updated_at if done_bool else None,
        }

    def list_todos(self, include_done: bool = True) -> List[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            if include_done:
                rows = conn.execute(
                    "SELECT * FROM todos ORDER BY done ASC, priority DESC, id DESC"
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT * FROM todos WHERE done = 0 ORDER BY priority DESC, id DESC"
                ).fetchall()
            return [self._normalize_todo(r) for r in rows]

    def add_todo(self, title: str, due_date: str = "", priority: int = 0) -> Dict[str, Any]:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            cur = conn.execute(
                """
                INSERT INTO todos (title, done, due_date, priority, created_at, updated_at)
                VALUES (?, 0, ?, ?, ?, ?)
                """,
                (title.strip(), due_date.strip(), int(priority), now, now),
            )
            row = conn.execute("SELECT * FROM todos WHERE id = ?", (cur.lastrowid,)).fetchone()
            return self._normalize_todo(row)

    def update_todo(
        self,
        todo_id: int,
        title: Optional[str] = None,
        done: Optional[bool] = None,
        due_date: Optional[str] = None,
        priority: Optional[int] = None,
    ) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM todos WHERE id = ?", (todo_id,)).fetchone()
            if not row:
                return None
            sets: List[str] = []
            params: List[Any] = []
            if title is not None:
                sets.append("title = ?")
                params.append(title.strip())
            if done is not None:
                sets.append("done = ?")
                params.append(1 if done else 0)
            if due_date is not None:
                sets.append("due_date = ?")
                params.append(due_date.strip())
            if priority is not None:
                sets.append("priority = ?")
                params.append(int(priority))
            if not sets:
                return self._normalize_todo(row)
            sets.append("updated_at = ?")
            params.append(utc_now_iso())
            params.append(todo_id)
            conn.execute(f"UPDATE todos SET {', '.join(sets)} WHERE id = ?", params)
            updated = conn.execute("SELECT * FROM todos WHERE id = ?", (todo_id,)).fetchone()
            return self._normalize_todo(updated) if updated else None

    def delete_todo(self, todo_id: int) -> bool:
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM todos WHERE id = ?", (todo_id,))
            return cur.rowcount > 0

    @staticmethod
    def _normalize_station_fence(row: sqlite3.Row | Dict[str, Any]) -> Dict[str, Any]:
        d = dict(row)
        d["id"] = int(d["id"])
        d["name"] = str(d.get("name") or d.get("station_name") or "")
        d["station_name"] = str(d.get("station_name") or d.get("name") or "")
        d["radius_meters"] = float(d.get("radius_meters") or 150.0)
        d["label_only"] = bool(d.get("label_only", 1))
        d["enabled"] = bool(d.get("enabled", 1))
        return d

    # ---- Station Fences ----
    def list_station_fences(self) -> List[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM station_fences ORDER BY id DESC"
            ).fetchall()
            return [self._normalize_station_fence(r) for r in rows]

    def add_station_fence(
        self,
        station_name: str,
        radius_meters: float = 120.0,
        enabled: bool = True,
    ) -> Dict[str, Any]:
        now = utc_now_iso()
        name = station_name.strip()
        radius = max(30.0, float(radius_meters))
        with self._lock, self._connect() as conn:
            existing = conn.execute(
                "SELECT * FROM station_fences WHERE station_name = ?", (name,)
            ).fetchone()
            if existing:
                conn.execute(
                    "UPDATE station_fences SET radius_meters = ?, enabled = ?, updated_at = ? WHERE id = ?",
                    (radius, 1 if enabled else 0, now, existing["id"]),
                )
                row = conn.execute(
                    "SELECT * FROM station_fences WHERE id = ?", (existing["id"],)
                ).fetchone()
                return self._normalize_station_fence(row)
            cur = conn.execute(
                """
                INSERT INTO station_fences (name, station_name, radius_meters, enabled, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (name, name, radius, 1 if enabled else 0, now, now),
            )
            row = conn.execute("SELECT * FROM station_fences WHERE id = ?", (cur.lastrowid,)).fetchone()
            return self._normalize_station_fence(row)

    def update_station_fence(
        self,
        fence_id: int,
        station_name: Optional[str] = None,
        radius_meters: Optional[float] = None,
        enabled: Optional[bool] = None,
    ) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM station_fences WHERE id = ?", (fence_id,)).fetchone()
            if not row:
                return None
            sets: List[str] = []
            params: List[Any] = []
            if station_name is not None:
                clean_name = station_name.strip()
                sets.append("name = ?")
                params.append(clean_name)
                sets.append("station_name = ?")
                params.append(clean_name)
            if radius_meters is not None:
                sets.append("radius_meters = ?")
                params.append(max(30.0, float(radius_meters)))
            if enabled is not None:
                sets.append("enabled = ?")
                params.append(1 if enabled else 0)
            if not sets:
                return dict(row)
            sets.append("updated_at = ?")
            params.append(utc_now_iso())
            params.append(fence_id)
            conn.execute(f"UPDATE station_fences SET {', '.join(sets)} WHERE id = ?", params)
            updated = conn.execute("SELECT * FROM station_fences WHERE id = ?", (fence_id,)).fetchone()
            return self._normalize_station_fence(updated) if updated else None

    def delete_station_fence(self, fence_id: int) -> bool:
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM station_fences WHERE id = ?", (fence_id,))
            return cur.rowcount > 0

    # ---- Periods ----
    def list_periods(self) -> List[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            rows = conn.execute("SELECT * FROM periods ORDER BY start_date DESC, id DESC").fetchall()
            return [dict(r) for r in rows]

    def add_period(self, start_date: str, end_date: str = "", flow: str = "normal", note: str = "") -> Dict[str, Any]:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            cur = conn.execute(
                """
                INSERT INTO periods (start_date, end_date, flow, note, created_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                (start_date.strip(), end_date.strip(), flow.strip() or "normal", note.strip(), now),
            )
            row = conn.execute("SELECT * FROM periods WHERE id = ?", (cur.lastrowid,)).fetchone()
            return dict(row)

    def delete_period(self, period_id: int) -> bool:
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM periods WHERE id = ?", (period_id,))
            return cur.rowcount > 0

    def sync_periods(self, items: List[Dict[str, Any]]) -> Dict[str, Any]:
        """Idempotently merge synced period entries (e.g. from Apple HealthKit) by start_date."""
        now = utc_now_iso()
        inserted = 0
        updated = 0
        with self._lock, self._connect() as conn:
            for raw in items:
                sd = str(raw.get("start_date") or "").strip()[:10]
                if len(sd) != 10:
                    continue
                ed = str(raw.get("end_date") or "").strip()[:10]
                flow = str(raw.get("flow") or "normal").strip() or "normal"
                note = str(raw.get("note") or "").strip()
                existing = conn.execute(
                    "SELECT * FROM periods WHERE substr(start_date, 1, 10) = ? ORDER BY id DESC LIMIT 1",
                    (sd,),
                ).fetchone()
                if existing:
                    new_ed = existing["end_date"] or ""
                    if ed and (not new_ed or ed > new_ed):
                        new_ed = ed
                    new_flow = flow if (not existing["flow"] or existing["flow"] == "normal") and flow != "normal" else existing["flow"]
                    new_note = existing["note"] or note
                    if new_ed != (existing["end_date"] or "") or new_flow != existing["flow"] or new_note != (existing["note"] or ""):
                        conn.execute(
                            "UPDATE periods SET end_date = ?, flow = ?, note = ? WHERE id = ?",
                            (new_ed, new_flow, new_note, existing["id"]),
                        )
                        updated += 1
                else:
                    conn.execute(
                        """
                        INSERT INTO periods (start_date, end_date, flow, note, created_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        (sd, ed, flow, note, now),
                    )
                    inserted += 1
        return {
            "inserted": inserted,
            "updated": updated,
            "items": self.list_periods(),
            "summary": self.get_period_summary(),
        }

    def get_period_summary(self) -> Dict[str, Any]:
        periods = self.list_periods()
        if not periods:
            return {"count": 0, "latest": None, "avg_cycle_days": None, "predicted_next_start": None}
        latest = periods[0]
        avg_cycle: Optional[int] = None
        predicted_next: Optional[str] = None
        if len(periods) >= 2:
            from datetime import date
            deltas: List[int] = []
            for i in range(len(periods) - 1):
                try:
                    d1 = date.fromisoformat(periods[i]["start_date"][:10])
                    d2 = date.fromisoformat(periods[i + 1]["start_date"][:10])
                    diff = (d1 - d2).days
                    if 15 <= diff <= 60:
                        deltas.append(diff)
                except Exception:
                    continue
            if deltas:
                avg_cycle = round(sum(deltas) / len(deltas))
                try:
                    d_latest = date.fromisoformat(latest["start_date"][:10])
                    from datetime import timedelta
                    predicted_next = (d_latest + timedelta(days=avg_cycle)).isoformat()
                except Exception:
                    predicted_next = None
        return {
            "count": len(periods),
            "latest": latest,
            "avg_cycle_days": avg_cycle,
            "predicted_next_start": predicted_next,
        }

    # --- Shifts (排班表) ---

    @staticmethod
    def classify_shift(raw_label: str) -> Dict[str, Any]:
        """Classify a raw hospital shift cell into normalized type/short_label/special_tag/is_rest."""
        text = (raw_label or "").strip().replace("\n", "")
        compact = "".join(text.split())
        if not compact:
            return {
                "shift_type": "other",
                "short_label": "",
                "special_tag": "",
                "is_rest": False,
            }

        special_tag = ""
        if "早孕" in compact or "门诊早" in compact:
            special_tag = "early_pregnancy"
        elif "内分泌" in compact:
            special_tag = "endocrine"

        rest_tokens = ("休", "补休", "调休", "元旦", "国庆", "中秋", "春1", "春2", "春3", "春4", "春5", "春6", "春7", "5.1", "5.2", "5.3", "五一", "清明", "端午", "劳动")
        if any(tok in compact for tok in rest_tokens) or (compact.startswith("春") and len(compact) <= 3):
            short = compact if len(compact) <= 4 else "休"
            return {
                "shift_type": "rest",
                "short_label": short,
                "special_tag": "",
                "is_rest": True,
            }

        if "门手" in compact or "门诊手术" in compact:
            return {
                "shift_type": "surgery",
                "short_label": "门手",
                "special_tag": special_tag,
                "is_rest": False,
            }

        if "门诊" in compact:
            if special_tag == "early_pregnancy":
                short = "门诊早"
            elif special_tag == "endocrine":
                short = "内分泌"
            else:
                short = "门诊"
            return {
                "shift_type": "outpatient",
                "short_label": short,
                "special_tag": special_tag,
                "is_rest": False,
            }

        if compact.startswith("值") or "夜班" in compact:
            return {
                "shift_type": "night",
                "short_label": "值",
                "special_tag": special_tag,
                "is_rest": False,
            }

        if compact.startswith("查"):
            return {
                "shift_type": "post_night",
                "short_label": "查",
                "special_tag": special_tag,
                "is_rest": False,
            }

        if compact.startswith("主"):
            short = compact if len(compact) <= 2 else "主"
            return {
                "shift_type": "main",
                "short_label": short,
                "special_tag": special_tag,
                "is_rest": False,
            }

        return {
            "shift_type": "other",
            "short_label": compact[:4],
            "special_tag": special_tag,
            "is_rest": False,
        }

    def _row_to_shift(self, row: sqlite3.Row) -> Dict[str, Any]:
        return {
            "shift_date": str(row["shift_date"]),
            "raw_label": str(row["raw_label"]),
            "shift_type": str(row["shift_type"]),
            "short_label": str(row["short_label"]),
            "special_tag": str(row["special_tag"]),
            "is_rest": bool(row["is_rest"]),
            "note": str(row["note"]),
            "source": str(row["source"]),
            "updated_at": str(row["updated_at"]),
        }

    def list_shifts(self, start_date: Optional[str] = None, end_date: Optional[str] = None) -> List[Dict[str, Any]]:
        clauses: List[str] = []
        params: List[Any] = []
        if start_date:
            clauses.append("shift_date >= ?")
            params.append(start_date[:10])
        if end_date:
            clauses.append("shift_date <= ?")
            params.append(end_date[:10])
        where = f"WHERE {' AND '.join(clauses)}" if clauses else ""
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                f"SELECT * FROM shifts {where} ORDER BY shift_date ASC",
                tuple(params),
            ).fetchall()
        return [self._row_to_shift(r) for r in rows]

    def upsert_shift(
        self,
        shift_date: str,
        raw_label: str,
        note: str = "",
        source: str = "manual",
        is_rest: Optional[bool] = None,
        shift_type: Optional[str] = None,
        short_label: Optional[str] = None,
        special_tag: Optional[str] = None,
    ) -> Dict[str, Any]:
        sd = str(shift_date or "").strip()[:10]
        if len(sd) != 10:
            raise ValueError("shift_date must be YYYY-MM-DD")
        raw = str(raw_label or "").strip().replace("\n", "")
        if not raw:
            raise ValueError("raw_label is required")
        info = self.classify_shift(raw)
        final_type = (shift_type or info["shift_type"]).strip() or "other"
        final_short = (short_label if short_label is not None else info["short_label"]).strip()
        final_special = (special_tag if special_tag is not None else info["special_tag"]).strip()
        final_rest = int(info["is_rest"] if is_rest is None else bool(is_rest))
        if final_rest and not shift_type:
            final_type = "rest"
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                INSERT INTO shifts (shift_date, raw_label, shift_type, short_label, special_tag, is_rest, note, source, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(shift_date) DO UPDATE SET
                    raw_label = excluded.raw_label,
                    shift_type = excluded.shift_type,
                    short_label = excluded.short_label,
                    special_tag = excluded.special_tag,
                    is_rest = excluded.is_rest,
                    note = excluded.note,
                    source = excluded.source,
                    updated_at = excluded.updated_at
                """,
                (sd, raw, final_type, final_short, final_special, final_rest, str(note or "").strip(), str(source or "manual").strip(), now),
            )
            row = conn.execute("SELECT * FROM shifts WHERE shift_date = ?", (sd,)).fetchone()
        return self._row_to_shift(row)

    def bulk_upsert_shifts(self, items: List[Dict[str, Any]], source: str = "manual") -> Dict[str, Any]:
        saved: List[Dict[str, Any]] = []
        skipped = 0
        for item in items:
            if not isinstance(item, dict):
                skipped += 1
                continue
            sd = str(item.get("shift_date") or item.get("date") or "").strip()[:10]
            raw = str(item.get("raw_label") or item.get("label") or "").strip()
            if len(sd) != 10 or not raw:
                skipped += 1
                continue
            saved.append(
                self.upsert_shift(
                    shift_date=sd,
                    raw_label=raw,
                    note=str(item.get("note") or ""),
                    source=str(item.get("source") or source or "manual"),
                    is_rest=item.get("is_rest") if isinstance(item.get("is_rest"), bool) else None,
                    shift_type=item.get("shift_type") if isinstance(item.get("shift_type"), str) else None,
                    short_label=item.get("short_label") if isinstance(item.get("short_label"), str) else None,
                    special_tag=item.get("special_tag") if isinstance(item.get("special_tag"), str) else None,
                )
            )
        return {
            "saved_count": len(saved),
            "skipped_count": skipped,
            "items": saved,
            "summary": self.get_shift_summary(),
        }

    def delete_shift(self, shift_date: str) -> bool:
        sd = str(shift_date or "").strip()[:10]
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM shifts WHERE shift_date = ?", (sd,))
            return cur.rowcount > 0

    def get_shift_summary(self, today_str: Optional[str] = None) -> Dict[str, Any]:
        from datetime import date, timedelta
        today_d = date.fromisoformat(today_str[:10]) if today_str else date.today()
        t_iso = today_d.isoformat()
        tm_iso = (today_d + timedelta(days=1)).isoformat()
        end_iso = (today_d + timedelta(days=6)).isoformat()
        with self._lock, self._connect() as conn:
            total_row = conn.execute("SELECT COUNT(*) AS cnt, MAX(shift_date) AS latest FROM shifts").fetchone()
            today_row = conn.execute("SELECT * FROM shifts WHERE shift_date = ?", (t_iso,)).fetchone()
            tm_row = conn.execute("SELECT * FROM shifts WHERE shift_date = ?", (tm_iso,)).fetchone()
            up_rows = conn.execute(
                "SELECT * FROM shifts WHERE shift_date >= ? AND shift_date <= ? ORDER BY shift_date ASC",
                (t_iso, end_iso),
            ).fetchall()
        return {
            "total_count": int(total_row["cnt"]) if total_row else 0,
            "latest_date": str(total_row["latest"]) if (total_row and total_row["latest"]) else None,
            "today": self._row_to_shift(today_row) if today_row else None,
            "tomorrow": self._row_to_shift(tm_row) if tm_row else None,
            "upcoming": [self._row_to_shift(r) for r in up_rows],
        }

    @staticmethod
    def _row_to_sleep_event(row: sqlite3.Row) -> Dict[str, Any]:
        d = dict(row)
        try:
            d["metadata"] = json.loads(d.get("metadata") or "{}")
        except Exception:
            d["metadata"] = {}
        return d

    @staticmethod
    def _row_to_sleep_session(row: sqlite3.Row) -> Dict[str, Any]:
        d = dict(row)
        d["is_inferred"] = bool(d.get("is_inferred"))
        try:
            wt = json.loads(d.get("wake_times") or "[]")
            d["wake_times"] = wt if isinstance(wt, list) else []
        except Exception:
            d["wake_times"] = []
        return d

    def add_sleep_event(self, event_type: str, event_ts: str, source: str, metadata: Dict[str, Any]) -> Dict[str, Any]:
        with self._lock, self._connect() as conn:
            conn.execute(
                "INSERT INTO sleep_events (event_type, event_ts, source, metadata) VALUES (?, ?, ?, ?)",
                (event_type, event_ts, source, json.dumps(metadata, ensure_ascii=False)),
            )
            row = conn.execute("SELECT * FROM sleep_events WHERE id = last_insert_rowid()").fetchone()
            return self._row_to_sleep_event(row)

    def list_sleep_events(self, since_iso: str, limit: int = 100) -> List[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM sleep_events WHERE event_ts >= ? ORDER BY event_ts ASC LIMIT ?",
                (since_iso, limit),
            ).fetchall()
            return [self._row_to_sleep_event(r) for r in rows]

    def get_open_sleep_session(self) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM sleep_sessions WHERE end_at IS NULL ORDER BY start_at DESC LIMIT 1").fetchone()
            return self._row_to_sleep_session(row) if row else None

    def get_latest_closed_sleep_session(self) -> Optional[Dict[str, Any]]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM sleep_sessions WHERE end_at IS NOT NULL ORDER BY end_at DESC LIMIT 1").fetchone()
            return self._row_to_sleep_session(row) if row else None

    def upsert_sleep_session(
        self, session_id: str, start_at: str, end_at: Optional[str], duration_hours: Optional[float],
        source: str, is_inferred: bool, confidence: str, wakes_count: int, wake_times: List[str], end_reason: str
    ) -> None:
        with self._lock, self._connect() as conn:
            conn.execute(
                """INSERT OR REPLACE INTO sleep_sessions 
                   (id, start_at, end_at, duration_hours, source, is_inferred, confidence, wakes_count, wake_times, end_reason)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                (session_id, start_at, end_at, duration_hours, source, int(is_inferred), confidence, wakes_count, json.dumps(wake_times), end_reason),
            )

    def close_sleep_session(self, session_id: str, end_at: str, duration_hours: float, end_reason: str) -> None:
        with self._lock, self._connect() as conn:
            conn.execute(
                "UPDATE sleep_sessions SET end_at = ?, duration_hours = ?, end_reason = ? WHERE id = ?",
                (end_at, duration_hours, end_reason, session_id),
            )
