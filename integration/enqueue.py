#!/usr/bin/env python3
"""Enqueue a DreamLanding write-back command on qinganew-host.

Mac mini's launchd job (com.dreamlanding.pushstate) drains inbox.jsonl every 30s
and applies each command to local DreamLanding (http://127.0.0.1:8795).

Examples:
  python3 ~/.local/share/dreamlanding/enqueue.py shift 2026-12-28 白班 "早起"
  python3 ~/.local/share/dreamlanding/enqueue.py todo "买牛奶" 2026-12-28
  python3 ~/.local/share/dreamlanding/enqueue.py note "今晚早点睡"
  python3 ~/.local/share/dreamlanding/enqueue.py period 2026-12-27 "" normal
"""

from __future__ import annotations

import json
import os
import sys

INBOX = os.path.expanduser("~/.local/share/dreamlanding/inbox.jsonl")


def main() -> None:
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    kind = sys.argv[1].strip().lower()
    args = sys.argv[2:]
    if kind == "shift":
        obj = {"type": "shift", "shift_date": args[0], "raw_label": args[1], "note": args[2] if len(args) > 2 else "", "source": "wechat"}
    elif kind == "todo":
        obj = {"type": "todo", "title": args[0], "due_date": args[1] if len(args) > 1 else ""}
    elif kind == "note":
        obj = {"type": "note", "message": args[0]}
    elif kind == "period":
        obj = {"type": "period", "start_date": args[0], "end_date": args[1] if len(args) > 1 else "", "flow": args[2] if len(args) > 2 else "normal"}
    else:
        sys.exit(f"unknown kind: {kind}")

    os.makedirs(os.path.dirname(INBOX), exist_ok=True)
    with open(INBOX, "a", encoding="utf-8") as f:
        f.write(json.dumps(obj, ensure_ascii=False) + "\n")
    print("ENQUEUED:", json.dumps(obj, ensure_ascii=False))


if __name__ == "__main__":
    main()
