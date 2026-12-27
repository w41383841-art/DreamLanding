"""DreamLanding Mac local HTTP receiver (stdlib ThreadingHTTPServer, port 8795)."""

from __future__ import annotations

import hmac
import json
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Dict, Optional
from urllib.parse import parse_qs, urlparse

from adapter import EnvelopeError, build_clean_summary, ingest_report
from chatdb_watcher import ChatDBWatcher
from extensions_smarthome import (
    all_lights_off,
    get_smarthome_rooms,
    get_smarthome_state,
    trigger_smarthome_action,
)
from sleep_tracker import compute_sleep_status, record_sleep_event
from sms_parser import parse_pickup_sms
from storage import DreamStorage

BASE_DIR = Path(__file__).resolve().parent


def load_config(config_path: Optional[Path] = None) -> Dict[str, Any]:
    path = config_path or (BASE_DIR / "config.json")
    if not path.exists():
        raise FileNotFoundError(
            f"Missing {path}. Copy config.example.json to config.json and set bearer_token."
        )
    return json.loads(path.read_text(encoding="utf-8"))


class DreamHandler(BaseHTTPRequestHandler):
    server_version = "DreamLanding/1.0"

    @property
    def ctx(self) -> Dict[str, Any]:
        return self.server.app_ctx  # type: ignore[attr-defined]

    def log_message(self, format: str, *args: Any) -> None:
        sys.stderr.write(f"[DreamLanding] {self.address_string()} - {format % args}\n")

    def _send_json(self, status: int, data: Any) -> None:
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self) -> Dict[str, Any]:
        length = int(self.headers.get("Content-Length", "0"))
        if length <= 0 or length > 2 * 1024 * 1024:
            raise ValueError("invalid Content-Length")
        raw = self.rfile.read(length)
        obj = json.loads(raw.decode("utf-8"))
        if not isinstance(obj, dict):
            raise ValueError("JSON body must be an object")
        return obj

    def _identify_caller(self) -> Optional[tuple[str, Optional[str]]]:
        auth = self.headers.get("Authorization", "")
        if not auth.startswith("Bearer "):
            return None
        got = auth[7:].strip()
        if not got:
            return None
        # Owner / full bearer token (backward compatible)
        expected = self.ctx["token"]
        if hmac.compare_digest(got, expected):
            return ("owner", None)
        # Optional per-agent tokens: {"sylus": "...", "caleb": "..."}
        agent_tokens = self.ctx.get("agent_tokens") or {}
        for aid, tok in agent_tokens.items():
            tok_s = str(tok or "").strip()
            if tok_s and hmac.compare_digest(got, tok_s):
                return ("agent", str(aid).strip().lower())
        return None

    def _authorized(self) -> bool:
        return self._identify_caller() is not None

    def _require_auth(self) -> bool:
        if not self._authorized():
            self._send_json(401, {"error": "unauthorized"})
            return False
        return True

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path
        if path == "/health":
            self._send_json(200, {"status": "ok", "service": "dreamlanding"})
            return
        if not self._require_auth():
            return

        storage: DreamStorage = self.ctx["storage"]
        archive_days = int(self.ctx["config"].get("parcel_archive_days", 7))

        if path == "/api/state/summary":
            self._send_json(200, build_clean_summary(storage, archive_days=archive_days, config=self.ctx["config"]))
        elif path == "/api/parcels":
            qs = parse_qs(parsed.query)
            status = (qs.get("status") or [None])[0]
            items = storage.list_parcels(status=status, archive_days=archive_days)
            self._send_json(200, {"items": items, "count": len(items)})
        elif path == "/api/note":
            duty = storage.get_duty_status()
            self._send_json(
                200,
                {
                    "note": storage.get_latest_companion_note(agent_id=duty["on_duty"], channel="duty"),
                    "duty": duty,
                    "mailbox_unread_count": duty["mailbox_unread"],
                },
            )
        elif path == "/api/duty":
            self._send_json(200, storage.get_duty_status())
        elif path == "/api/mailbox":
            qs = parse_qs(parsed.query)
            unread_only = (qs.get("unread_only") or ["0"])[0] in ("1", "true", "yes")
            aid = (qs.get("agent_id") or [None])[0]
            items = storage.list_mailbox_notes(unread_only=unread_only, agent_id=aid)
            self._send_json(
                200,
                {
                    "items": items,
                    "count": len(items),
                    "unread_count": storage.count_unread_mailbox(agent_id=aid),
                },
            )
        elif path == "/api/todos":
            qs = parse_qs(parsed.query)
            inc = (qs.get("include_done") or ["1"])[0] != "0"
            items = storage.list_todos(include_done=inc)
            self._send_json(200, {"items": items, "count": len(items)})
        elif path == "/api/periods":
            items = storage.list_periods()
            self._send_json(200, {"items": items, "summary": storage.get_period_summary()})
        elif path == "/api/shifts":
            qs = parse_qs(parsed.query)
            sd = (qs.get("start") or qs.get("start_date") or [None])[0]
            ed = (qs.get("end") or qs.get("end_date") or [None])[0]
            items = storage.list_shifts(start_date=sd, end_date=ed)
            self._send_json(200, {"items": items, "count": len(items), "summary": storage.get_shift_summary()})
        elif path == "/api/station_fences":
            items = storage.list_station_fences()
            self._send_json(200, {"items": items, "count": len(items)})
        elif path == "/api/sms_watcher":
            watcher: Optional[ChatDBWatcher] = self.ctx.get("watcher")
            if watcher is None:
                self._send_json(200, {"enabled": False, "status": "disabled"})
            else:
                self._send_json(200, watcher.get_status())
        elif path == "/api/extensions/smarthome":
            self._send_json(200, get_smarthome_state(self.ctx["config"]))
        elif path == "/api/extensions/smarthome/rooms":
            self._send_json(200, get_smarthome_rooms(self.ctx["config"]))
        elif path == "/api/sleep/status":
            signals = storage.get_all_signals()
            self._send_json(200, compute_sleep_status(storage, signals=signals, config=self.ctx["config"]))
        else:
            self._send_json(404, {"error": "not_found"})

    def do_POST(self) -> None:
        if not self._require_auth():
            return
        path = urlparse(self.path).path
        storage: DreamStorage = self.ctx["storage"]
        try:
            body = self._read_json()
        except Exception as e:
            self._send_json(400, {"error": f"bad_json: {e}"})
            return

        if path == "/api/report":
            try:
                dedup, info = ingest_report(storage, body, config=self.ctx["config"])
                self._send_json(200, {"ok": True, **info})
            except EnvelopeError as e:
                self._send_json(422, {"error": str(e)})
        elif path == "/api/parcels":
            code = str(body.get("pickup_code", "")).strip()
            station = str(body.get("station_name", "")).strip()
            if not code:
                self._send_json(422, {"error": "pickup_code is required"})
                return
            item = storage.add_parcel(
                pickup_code=code,
                station_name=station,
                courier=str(body.get("courier", "")),
                raw_text=str(body.get("raw_text", "")),
                source=str(body.get("source", "ocr")),
                parcel_id=body.get("id"),
            )
            self._send_json(201, {"ok": True, "item": item})
        elif path == "/api/parcels/ingest_sms":
            text = str(body.get("text") or body.get("raw_text") or "").strip()
            if not text:
                self._send_json(422, {"error": "text is required"})
                return
            source = str(body.get("source") or "sms_shortcut").strip() or "sms_shortcut"
            candidates = parse_pickup_sms(text)
            items = []
            created_count = 0
            for cand in candidates:
                saved, created = storage.add_parcel_with_flag(
                    pickup_code=cand["pickup_code"],
                    station_name=cand["station_name"],
                    courier=cand["courier"],
                    raw_text=cand["raw_text"],
                    source=source,
                )
                items.append(saved)
                if created:
                    created_count += 1
            self._send_json(
                200,
                {
                    "ok": True,
                    "matched": len(candidates),
                    "created": created_count,
                    "items": items,
                },
            )
        elif path == "/api/sms_watcher/poll":
            watcher = self.ctx.get("watcher")
            if watcher is None:
                self._send_json(200, {"enabled": False, "status": "disabled"})
            else:
                self._send_json(200, watcher.poll_once())
        elif path == "/api/mood":
            sticker = str(body.get("sticker", "")).strip()
            if not sticker:
                self._send_json(422, {"error": "sticker is required"})
                return
            saved = storage.add_mood(sticker=sticker, note=str(body.get("note", "")))
            self._send_json(201, {"ok": True, "mood": saved})
        elif path == "/api/note":
            msg = str(body.get("message", "")).strip()
            if not msg:
                self._send_json(422, {"error": "message is required"})
                return
            caller = self._identify_caller()
            if caller and caller[0] == "agent" and caller[1]:
                agent_id = caller[1]
            else:
                raw_aid = str(body.get("agent_id") or body.get("from_agent") or "sylus").strip().lower()
                agent_id = raw_aid if raw_aid in ("sylus", "caleb") else "sylus"
            duty = storage.get_duty_status()
            channel = "duty" if agent_id == duty["on_duty"] else "mailbox"
            saved = storage.set_companion_note(msg, agent_id=agent_id, channel=channel)
            self._send_json(
                201,
                {
                    "ok": True,
                    "note": saved,
                    "routed_to": channel,
                    "duty": storage.get_duty_status(),
                },
            )
        elif path == "/api/duty/override":
            raw_aid = body.get("agent_id")
            try:
                duty = storage.set_duty_override(str(raw_aid) if raw_aid is not None else "auto")
                self._send_json(200, {"ok": True, "duty": duty})
            except ValueError as e:
                self._send_json(422, {"error": str(e)})
        elif path == "/api/mailbox/read":
            note_id = body.get("id")
            aid = body.get("agent_id")
            updated = storage.mark_mailbox_read(
                note_id=int(note_id) if note_id is not None else None,
                agent_id=str(aid) if aid else None,
            )
            self._send_json(
                200,
                {
                    "ok": True,
                    "marked_read": updated,
                    "unread_count": storage.count_unread_mailbox(),
                },
            )
        elif path == "/api/todos":
            title = str(body.get("title", "")).strip()
            if not title:
                self._send_json(422, {"error": "title is required"})
                return
            due_date = str(body.get("due_date") or body.get("due_text") or "").strip()
            raw_prio = body.get("priority") if body.get("priority") is not None else body.get("prio", 0)
            item = storage.add_todo(
                title=title,
                due_date=due_date,
                priority=int(raw_prio or 0),
            )
            self._send_json(201, {"ok": True, "item": item})
        elif path == "/api/periods":
            start_date = str(body.get("start_date", "")).strip()
            if not start_date:
                self._send_json(422, {"error": "start_date is required"})
                return
            item = storage.add_period(
                start_date=start_date,
                end_date=str(body.get("end_date", "")),
                flow=str(body.get("flow", "normal")),
                note=str(body.get("note", "")),
            )
            self._send_json(201, {"ok": True, "item": item, "summary": storage.get_period_summary()})
        elif path == "/api/periods/sync":
            raw_items = body.get("items")
            if not isinstance(raw_items, list):
                self._send_json(422, {"error": "items list is required"})
                return
            merged = storage.sync_periods(raw_items)
            self._send_json(200, {"ok": True, **merged})
        elif path == "/api/shifts":
            shift_date = str(body.get("shift_date") or body.get("date") or "").strip()
            raw_label = str(body.get("raw_label") or body.get("label") or "").strip()
            if not shift_date or not raw_label:
                self._send_json(422, {"error": "shift_date and raw_label are required"})
                return
            try:
                item = storage.upsert_shift(
                    shift_date=shift_date,
                    raw_label=raw_label,
                    note=str(body.get("note", "")),
                    source=str(body.get("source", "manual")),
                    is_rest=body.get("is_rest") if isinstance(body.get("is_rest"), bool) else None,
                    shift_type=body.get("shift_type") if isinstance(body.get("shift_type"), str) else None,
                    short_label=body.get("short_label") if isinstance(body.get("short_label"), str) else None,
                    special_tag=body.get("special_tag") if isinstance(body.get("special_tag"), str) else None,
                )
            except ValueError as e:
                self._send_json(422, {"error": str(e)})
                return
            self._send_json(200, {"ok": True, "item": item, "summary": storage.get_shift_summary()})
        elif path == "/api/shifts/bulk":
            raw_items = body.get("items")
            if not isinstance(raw_items, list):
                self._send_json(422, {"error": "items list is required"})
                return
            source = str(body.get("source", "manual")).strip() or "manual"
            res = storage.bulk_upsert_shifts(raw_items, source=source)
            self._send_json(200, {"ok": True, **res})
        elif path == "/api/station_fences":
            station_name = str(body.get("station_name", "")).strip()
            if not station_name:
                self._send_json(422, {"error": "station_name is required"})
                return
            item = storage.add_station_fence(
                station_name=station_name,
                radius_meters=float(body.get("radius_meters", 120.0) or 120.0),
                enabled=bool(body.get("enabled", True)),
            )
            self._send_json(201, {"ok": True, "item": item})
        elif path == "/api/extensions/smarthome/action":
            code, payload = trigger_smarthome_action(self.ctx["config"], body)
            self._send_json(code, payload)
        elif path == "/api/extensions/smarthome/all_lights_off":
            code, payload = all_lights_off(
                self.ctx["config"], dry_run=bool(body.get("dry_run"))
            )
            self._send_json(code, payload)
        elif path == "/api/sleep/signal":
            event_type = str(body.get("event") or body.get("event_type") or "").strip().lower()
            source = str(body.get("source") or "ios").strip()
            raw_ts = body.get("ts") if isinstance(body.get("ts"), str) else body.get("timestamp")
            ts = raw_ts if isinstance(raw_ts, str) else None
            meta = body.get("metadata") if isinstance(body.get("metadata"), dict) else {}
            try:
                res = record_sleep_event(
                    storage,
                    event_type=event_type,
                    ts=ts,
                    source=source,
                    metadata=meta,
                    config=self.ctx["config"],
                )
                self._send_json(200, {"ok": True, **res})
            except ValueError as e:
                self._send_json(422, {"error": str(e)})
        else:
            self._send_json(404, {"error": "not_found"})

    def do_PATCH(self) -> None:
        if not self._require_auth():
            return
        path = urlparse(self.path).path
        try:
            body = self._read_json()
        except Exception as e:
            self._send_json(400, {"error": f"bad_json: {e}"})
            return

        storage: DreamStorage = self.ctx["storage"]
        if path.startswith("/api/parcels/"):
            parcel_id = path[len("/api/parcels/"):].strip("/")
            if not parcel_id:
                self._send_json(400, {"error": "missing parcel_id"})
                return
            updated = storage.update_parcel(
                parcel_id=parcel_id,
                status=body.get("status"),
                station_name=body.get("station_name"),
                pickup_code=body.get("pickup_code"),
                courier=body.get("courier"),
            )
            if not updated:
                self._send_json(404, {"error": "parcel_not_found"})
                return
            self._send_json(200, {"ok": True, "item": updated})
        elif path.startswith("/api/todos/"):
            todo_id_str = path[len("/api/todos/"):].strip("/")
            try:
                todo_id = int(todo_id_str)
            except ValueError:
                self._send_json(400, {"error": "invalid todo_id"})
                return
            due_val = body.get("due_date") if "due_date" in body else body.get("due_text")
            prio_val = body.get("priority") if "priority" in body else body.get("prio")
            updated = storage.update_todo(
                todo_id=todo_id,
                title=body.get("title"),
                done=body.get("done"),
                due_date=due_val,
                priority=prio_val,
            )
            if not updated:
                self._send_json(404, {"error": "todo_not_found"})
                return
            self._send_json(200, {"ok": True, "item": updated})
        elif path.startswith("/api/station_fences/"):
            fence_id_str = path[len("/api/station_fences/"):].strip("/")
            try:
                fence_id = int(fence_id_str)
            except ValueError:
                self._send_json(400, {"error": "invalid fence_id"})
                return
            updated = storage.update_station_fence(
                fence_id=fence_id,
                station_name=body.get("station_name"),
                radius_meters=body.get("radius_meters"),
                enabled=body.get("enabled"),
            )
            if not updated:
                self._send_json(404, {"error": "fence_not_found"})
                return
            self._send_json(200, {"ok": True, "item": updated})
        else:
            self._send_json(404, {"error": "not_found"})

    def do_DELETE(self) -> None:
        if not self._require_auth():
            return
        path = urlparse(self.path).path
        storage: DreamStorage = self.ctx["storage"]
        if path.startswith("/api/parcels/"):
            parcel_id = path[len("/api/parcels/"):].strip("/")
            ok = storage.delete_parcel(parcel_id)
            if not ok:
                self._send_json(404, {"error": "parcel_not_found"})
                return
            self._send_json(200, {"ok": True, "deleted": parcel_id})
        elif path.startswith("/api/todos/"):
            try:
                todo_id = int(path[len("/api/todos/"):].strip("/"))
            except ValueError:
                self._send_json(400, {"error": "invalid todo_id"})
                return
            if not storage.delete_todo(todo_id):
                self._send_json(404, {"error": "todo_not_found"})
                return
            self._send_json(200, {"ok": True, "deleted": todo_id})
        elif path.startswith("/api/periods/"):
            try:
                period_id = int(path[len("/api/periods/"):].strip("/"))
            except ValueError:
                self._send_json(400, {"error": "invalid period_id"})
                return
            if not storage.delete_period(period_id):
                self._send_json(404, {"error": "period_not_found"})
                return
            self._send_json(200, {"ok": True, "deleted": period_id})
        elif path.startswith("/api/shifts/"):
            shift_date = path[len("/api/shifts/"):].strip("/")
            if not storage.delete_shift(shift_date):
                self._send_json(404, {"error": "shift_not_found"})
                return
            self._send_json(200, {"ok": True, "deleted": shift_date})
        elif path.startswith("/api/station_fences/"):
            try:
                fence_id = int(path[len("/api/station_fences/"):].strip("/"))
            except ValueError:
                self._send_json(400, {"error": "invalid fence_id"})
                return
            if not storage.delete_station_fence(fence_id):
                self._send_json(404, {"error": "fence_not_found"})
                return
            self._send_json(200, {"ok": True, "deleted": fence_id})
        else:
            self._send_json(404, {"error": "not_found"})


def create_server(config: Dict[str, Any], db_override: Optional[Path] = None) -> ThreadingHTTPServer:
    db_rel = config.get("db_path", "data/dreamlanding.db")
    db_path = db_override or (BASE_DIR / db_rel)
    storage = DreamStorage(db_path)
    watcher_cfg = config.get("sms_watcher") or {}
    watcher_enabled = bool(watcher_cfg.get("enabled", db_override is None))
    watcher: Optional[ChatDBWatcher] = None
    if watcher_enabled:
        db_override_chat = watcher_cfg.get("chat_db_path")
        watcher = ChatDBWatcher(
            storage=storage,
            chat_db_path=Path(db_override_chat).expanduser() if db_override_chat else None,
            poll_seconds=float(watcher_cfg.get("poll_seconds", 12.0)),
            initial_lookback_hours=int(watcher_cfg.get("initial_lookback_hours", 48)),
            enabled=True,
        )
    host = config.get("host", "0.0.0.0")
    port = int(config.get("port", 8795))
    srv = ThreadingHTTPServer((host, port), DreamHandler)
    srv.app_ctx = {  # type: ignore[attr-defined]
        "config": config,
        "token": str(config["bearer_token"]),
        "agent_tokens": config.get("agent_tokens") if isinstance(config.get("agent_tokens"), dict) else {},
        "storage": storage,
        "watcher": watcher,
    }
    return srv


def main() -> None:
    cfg = load_config()
    srv = create_server(cfg)
    watcher: Optional[ChatDBWatcher] = srv.app_ctx.get("watcher")  # type: ignore[attr-defined]
    if watcher is not None:
        watcher.start()
    print(f"DreamLanding server listening on http://{cfg['host']}:{cfg['port']}")
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        if watcher is not None:
            watcher.stop()
        srv.server_close()


if __name__ == "__main__":
    main()
