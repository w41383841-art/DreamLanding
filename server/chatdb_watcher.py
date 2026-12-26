"""macOS Messages (~/Library/Messages/chat.db) read-only watcher for DreamLanding.

When iPhone 'Text Message Forwarding' (短信转发) is enabled to this Mac, incoming
courier SMS/RCS messages land in ~/Library/Messages/chat.db within seconds — even
when the iPhone is away from home on cellular data.

If Full Disk Access (完全磁盘访问权限) has not been granted yet to the Python binary,
this watcher degrades gracefully without crashing and exposes clear status so the
user can toggle Full Disk Access at any time without restarting the server.
"""

from __future__ import annotations

import os
import re
import sqlite3
import sys
import threading
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Optional

from sms_parser import parse_parcel_sms
from storage import DreamStorage

APPLE_EPOCH_OFFSET = 978307200  # Seconds between 1970-01-01 and 2001-01-01


def extract_attributed_body_text(blob: Optional[bytes]) -> str:
    """Extract readable UTF-8 text from macOS Ventura+ NSAttributedString typedstream."""
    if not blob:
        return ""
    try:
        # In Apple typedstream, NSString payload follows 'NSString' marker + length prefix
        marker_idx = blob.find(b"NSString")
        search_buf = blob[marker_idx + 8 :] if marker_idx != -1 else blob
        plus_idx = search_buf.find(b"+")
        if plus_idx != -1 and plus_idx < 16:
            raw = search_buf[plus_idx + 1 :]
            # Length byte(s) precede UTF-8 bytes; strip non-printable framing bytes safely
            end_idx = raw.find(b"\x86")
            if end_idx != -1:
                raw = raw[:end_idx]
            decoded = raw.decode("utf-8", errors="ignore")
            # Strip single leading length char if control/garbled
            decoded = re.sub(r"^[\x00-\x1f]+", "", decoded).strip()
            if len(decoded) >= 4:
                return decoded
        # Fallback: collect longest valid UTF-8 printable segment containing CJK
        text_all = blob.decode("utf-8", errors="ignore")
        candidates = re.findall(r"[\u4e00-\u9fa5A-Za-z0-9【】\[\]()（）：:，,。.\-!\s]{6,}", text_all)
        for cand in sorted(candidates, key=len, reverse=True):
            if any("\u4e00" <= ch <= "\u9fa5" for ch in cand):
                return cand.strip()
    except Exception:
        return ""
    return ""


class MacChatDBWatcher:
    def __init__(
        self,
        storage: DreamStorage,
        chat_db_path: Optional[Path] = None,
        poll_seconds: float = 12.0,
        initial_lookback_hours: int = 48,
        enabled: bool = True,
    ) -> None:
        self.storage = storage
        self.chat_db_path = chat_db_path or Path(os.path.expanduser("~/Library/Messages/chat.db"))
        self.poll_seconds = max(3.0, float(poll_seconds))
        self.initial_lookback_hours = initial_lookback_hours
        self.enabled = enabled and (sys.platform == "darwin")
        self._stop_event = threading.Event()
        self._thread: Optional[threading.Thread] = None
        self._lock = threading.Lock()
        self._status: Dict[str, Any] = {
            "enabled": self.enabled,
            "status": "idle",
            "chat_db_exists": self.chat_db_path.exists(),
            "python_executable": sys.executable,
            "last_rowid": 0,
            "ingested_total": 0,
            "last_checked_at": None,
            "error": None,
            "hint": None,
        }

    def get_status(self) -> Dict[str, Any]:
        with self._lock:
            return dict(self._status)

    def start(self) -> None:
        if sys.platform != "darwin":
            with self._lock:
                self._status["status"] = "unsupported_os"
            return
        if self._thread and self._thread.is_alive():
            return
        self._thread = threading.Thread(target=self._run_loop, name="MacChatDBWatcher", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop_event.set()
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=2.0)

    def poll_once(self) -> Dict[str, Any]:
        """Run one scan cycle; safe to call from unit tests with custom chat_db_path."""
        now_iso = datetime.now(timezone.utc).isoformat(timespec="seconds")
        if not self.chat_db_path.exists():
            with self._lock:
                self._status.update(
                    {
                        "status": "db_not_found",
                        "chat_db_exists": False,
                        "last_checked_at": now_iso,
                        "error": f"{self.chat_db_path} not found",
                    }
                )
            return self.get_status()

        try:
            uri = f"file:{self.chat_db_path}?mode=ro"
            conn = sqlite3.connect(uri, uri=True, timeout=3.0)
            conn.row_factory = sqlite3.Row
        except sqlite3.Error as e:
            err_msg = str(e)
            is_perm = "authorization denied" in err_msg.lower() or "unable to open" in err_msg.lower()
            with self._lock:
                self._status.update(
                    {
                        "status": "permission_denied" if is_perm else "error",
                        "chat_db_exists": True,
                        "last_checked_at": now_iso,
                        "error": err_msg,
                        "hint": (
                            f"请在 Mac「系统设置 → 隐私与安全性 → 完全磁盘访问权限」中添加 {sys.executable} 后自动生效"
                            if is_perm
                            else None
                        ),
                    }
                )
            return self.get_status()

        try:
            with conn:
                saved_cursor = self.storage.get_meta("chatdb_last_rowid")
                if saved_cursor is None:
                    # First time: only scan recent initial_lookback_hours to avoid importing ancient SMS
                    cutoff_unix = time.time() - self.initial_lookback_hours * 3600
                    cutoff_apple_ns = int((cutoff_unix - APPLE_EPOCH_OFFSET) * 1_000_000_000)
                    row = conn.execute(
                        "SELECT COALESCE(MAX(ROWID), 0) AS max_id FROM message WHERE date < ?",
                        (cutoff_apple_ns,),
                    ).fetchone()
                    last_rowid = int(row["max_id"]) if row else 0
                else:
                    last_rowid = int(saved_cursor)

                cols = {r["name"] for r in conn.execute("PRAGMA table_info(message)").fetchall()}
                has_attr = "attributedBody" in cols
                select_sql = (
                    "SELECT ROWID, text, attributedBody, is_from_me FROM message WHERE ROWID > ? ORDER BY ROWID ASC LIMIT 200"
                    if has_attr
                    else "SELECT ROWID, text, NULL AS attributedBody, is_from_me FROM message WHERE ROWID > ? ORDER BY ROWID ASC LIMIT 200"
                )
                rows = conn.execute(select_sql, (last_rowid,)).fetchall()

                new_max = last_rowid
                added_count = 0
                for r in rows:
                    rowid = int(r["ROWID"])
                    if rowid > new_max:
                        new_max = rowid
                    if r["is_from_me"]:
                        continue
                    msg_text = r["text"] or extract_attributed_body_text(r["attributedBody"])
                    if not msg_text:
                        continue
                    parsed_items = parse_parcel_sms(msg_text)
                    for item in parsed_items:
                        _, created = self.storage.add_parcel_with_flag(
                            pickup_code=item["pickup_code"],
                            station_name=item["station_name"],
                            courier=item["courier"],
                            raw_text=item["raw_text"],
                            source="chatdb",
                        )
                        if created:
                            added_count += 1

                if new_max != last_rowid or saved_cursor is None:
                    self.storage.set_meta("chatdb_last_rowid", str(new_max))

                with self._lock:
                    self._status.update(
                        {
                            "status": "ok",
                            "chat_db_exists": True,
                            "last_rowid": new_max,
                            "ingested_total": int(self._status.get("ingested_total", 0)) + added_count,
                            "last_checked_at": now_iso,
                            "error": None,
                            "hint": None,
                        }
                    )
        except Exception as e:
            with self._lock:
                self._status.update(
                    {
                        "status": "error",
                        "last_checked_at": now_iso,
                        "error": str(e),
                    }
                )
        finally:
            conn.close()

        return self.get_status()

    def _run_loop(self) -> None:
        while not self._stop_event.is_set():
            status = self.poll_once()
            wait_sec = 30.0 if status.get("status") == "permission_denied" else self.poll_seconds
            self._stop_event.wait(wait_sec)


ChatDBWatcher = MacChatDBWatcher
