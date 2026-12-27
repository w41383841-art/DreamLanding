import pathlib
import shutil

p = pathlib.Path("/home/odyssey/.local/lib/qinganew/qin_wxpusher_proactive.py")
bak = p.with_name(p.name + ".bak_before_guichu_20261227")
if not bak.exists():
    shutil.copy2(p, bak)
    print("backed up to", bak)

src = p.read_text(encoding="utf-8")
old = '''def wx_send(cfg: Config, text: str) -> None:
    payload = {"appToken": cfg.wx_token, "content": text, "summary": "秦彻", "contentType": 1, "uids": [cfg.wx_uid]}
    req = urllib.request.Request(
        "https://wxpusher.zjiecode.com/api/send/message",
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        result = json.loads(resp.read().decode("utf-8"))
    if int(result.get("code", -1)) != 1000:
        raise RuntimeError("WxPusher rejected message")'''

new = '''def wx_send(cfg: Config, text: str) -> None:
    # 2026-12-27: Switched from WxPusher to 归处 (DreamLanding) sticky note inbox
    import subprocess
    enqueue_py = "/home/odyssey/.local/share/dreamlanding/enqueue.py"
    res = subprocess.run(
        ["python3", enqueue_py, "note", text],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        timeout=15,
    )
    if res.returncode != 0:
        err = res.stderr.decode("utf-8", errors="ignore")
        raise RuntimeError(f"DreamLanding enqueue failed: {err}")'''

assert old in src, "wx_send target block not found!"
src = src.replace(old, new, 1)
p.write_text(src, encoding="utf-8")
print("PATCHED wx_send -> 归处 enqueue.py note OK")
