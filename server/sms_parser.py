""" Courier & locker pickup SMS parser for DreamLanding.

Supports Cainiao (菜鸟驿站), Fengchao (丰巢), Tuxi (兔喜生活), Mama Station (妈妈驿站),
KuaiBao/Jitu/SF/JD/YTO/ZTO/STO/YD and generic locker/station notifications.
Filters out bank/login OTP verification codes to avoid false positives.
"""

from __future__ import annotations

import re
from typing import Dict, List

OTP_BLACKLIST = (
    "验证码",
    "校验码",
    "动态码",
    "登录密码",
    "重置密码",
    "找回密码",
    "银行",
    "尾号",
    "消费",
    "账单",
    "授信",
)

PARCEL_CONTEXT_KEYWORDS = (
    "取件",
    "提货",
    "取货",
    "驿站",
    "快递",
    "包裹",
    "丰巢",
    "菜鸟",
    "兔喜",
    "快宝",
    "近邻宝",
    "速递易",
    "熊猫快收",
    "韵达超市",
    "妈妈驿站",
    "快递柜",
    "代收点",
    "货架",
)

COURIER_MAP = [
    ("顺丰", "顺丰"),
    ("京东", "京东"),
    ("中通", "中通"),
    ("圆通", "圆通"),
    ("申通", "申通"),
    ("韵达", "韵达"),
    ("极兔", "极兔"),
    ("邮政", "邮政"),
    ("EMS", "邮政EMS"),
    ("德邦", "德邦"),
    ("丹鸟", "丹鸟"),
    ("天猫超市", "天猫超市"),
]

STATION_PATTERNS = [
    # 【菜鸟驿站】...到「XXX菜鸟驿站」/ 至XXX丰巢快递柜
    re.compile(r"(?:已到|到达|送达|放至|存放在|请到|请至|前往|位于)\s*([A-Za-z0-9\u4e00-\u9fa5·\-（）()]{2,24}?(?:菜鸟驿站|妈妈驿站|兔喜生活|兔喜快递超市|兔喜超市|丰巢快递柜|丰巢智能柜|丰巢柜|快递柜|近邻宝|速递易|快宝驿站|熊猫快收|驿站|代收点|自提点|自提柜|门卫|服务站))"),
    re.compile(r"([A-Za-z0-9\u4e00-\u9fa5·\-]{2,20}?(?:菜鸟驿站|妈妈驿站|兔喜生活|兔喜快递超市|兔喜超市|丰巢快递柜|丰巢智能柜|丰巢柜|近邻宝|速递易|快宝驿站|熊猫快收))"),
    re.compile(r"【([^】]{2,16}?(?:驿站|丰巢|兔喜|近邻宝|速递易|快递柜|快宝|熊猫快收))】"),
]

CODE_PATTERNS = [
    # 明确带「取件码/提货码/取货码/出库码/密码」前缀，允许 12-3-4056 / A1-203 / 849201 等
    re.compile(r"(?:取件码|提货码|取货码|出库码|取件密码|开箱码|凭码|凭取件码|凭提货码)[:：\s为是\[\(【]*([A-Za-z0-9]+(?:-[A-Za-z0-9]+){1,3}|[A-Za-z0-9]{4,12})[\]\)】]?"),
    # 货架号格式（如「凭 3-2-1048 到...」「取件 12-4-502」）
    re.compile(r"(?:凭|请凭|码|编号)[:：\s]*([A-Za-z0-9]{1,4}-[A-Za-z0-9]{1,4}-[A-Za-z0-9]{2,6})"),
    # 独立标准三段货架码
    re.compile(r"(?<![A-Za-z0-9\-])(\d{1,3}-\d{1,3}-\d{3,6})(?![A-Za-z0-9\-])"),
]


def _detect_courier(text: str) -> str:
    for kw, label in COURIER_MAP:
        if kw in text:
            return label
    return ""


def _detect_station(text: str) -> str:
    for pat in STATION_PATTERNS:
        m = pat.search(text)
        if m:
            name = m.group(1).strip(" ，,。！!：:[]【】()")
            # Trim noisy leading verbs/pronouns if accidentally matched
            for prefix in ("您的包裹已到", "包裹已到", "快件已到", "已到", "请到", "请至"):
                if name.startswith(prefix) and len(name) > len(prefix) + 2:
                    name = name[len(prefix):]
            if name:
                return name
    if "丰巢" in text:
        return "丰巢快递柜"
    if "菜鸟" in text:
        return "菜鸟驿站"
    if "兔喜" in text:
        return "兔喜生活"
    if "妈妈驿站" in text:
        return "妈妈驿站"
    if "近邻宝" in text:
        return "近邻宝"
    return "快递驿站"


def _is_valid_code(code: str) -> bool:
    c = code.strip()
    if len(c) < 4 or len(c) > 18:
        return False
    # Reject pure 11-digit phone numbers or 4-digit years like 2026 unless hyphenated
    if c.isdigit() and len(c) >= 11:
        return False
    if not any(ch.isdigit() for ch in c):
        return False
    return True


def parse_parcel_sms(text: str) -> List[Dict[str, str]]:
    """Extract zero or more parcel pickup entries from an SMS/notification string."""
    if not text or not text.strip():
        return []
    cleaned = text.strip()

    # Guard 1: must contain at least one parcel/station context keyword
    if not any(kw in cleaned for kw in PARCEL_CONTEXT_KEYWORDS):
        return []

    # Guard 2: filter pure OTP messages unless explicit pickup code phrase exists
    has_explicit_pickup = any(k in cleaned for k in ("取件码", "提货码", "取货码", "取件密码", "开箱码", "丰巢", "菜鸟驿站", "兔喜"))
    if not has_explicit_pickup and any(bad in cleaned for bad in OTP_BLACKLIST):
        return []

    results: List[Dict[str, str]] = []
    seen_codes: set[str] = set()

    # Split multi-message or multi-line notifications while keeping context
    segments = [seg.strip() for seg in re.split(r"[\r\n]+", cleaned) if seg.strip()]
    whole_station = _detect_station(cleaned)
    whole_courier = _detect_courier(cleaned)

    for seg in segments:
        seg_station = _detect_station(seg)
        if seg_station == "快递驿站" and whole_station != "快递驿站":
            seg_station = whole_station
        seg_courier = _detect_courier(seg) or whole_courier

        for idx, pat in enumerate(CODE_PATTERNS):
            matches = pat.findall(seg)
            for raw_code in matches:
                code = raw_code.strip()
                if not _is_valid_code(code) or code in seen_codes:
                    continue
                seen_codes.add(code)
                results.append(
                    {
                        "pickup_code": code,
                        "station_name": seg_station,
                        "courier": seg_courier,
                        "raw_text": seg,
                    }
                )
            if results and idx == 0:
                break

    return results


# Alias used by HTTP handler
parse_pickup_sms = parse_parcel_sms
