"""Open-Meteo weather fetcher with coarse-coordinate caching for DreamLanding."""

from __future__ import annotations

import json
import threading
import time
from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import urlencode
from urllib.request import Request, urlopen

OPEN_METEO_URL = "https://api.open-meteo.com/v1/forecast"
CACHE_TTL_SECONDS = 20 * 60  # 20 minutes
HTTP_TIMEOUT_SECONDS = 6.0

_cache_lock = threading.Lock()
_weather_cache: Dict[Tuple[float, float], Tuple[float, Dict[str, Any]]] = {}

# WMO Weather interpretation codes -> (Chinese label, SF Symbol day, SF Symbol night)
_WMO_MAP: Dict[int, Tuple[str, str, str]] = {
    0: ("晴", "sun.max.fill", "moon.stars.fill"),
    1: ("大致晴朗", "sun.max.fill", "moon.stars.fill"),
    2: ("多云", "cloud.sun.fill", "cloud.moon.fill"),
    3: ("阴", "cloud.fill", "cloud.fill"),
    45: ("雾", "cloud.fog.fill", "cloud.fog.fill"),
    48: ("冻雾", "cloud.fog.fill", "cloud.fog.fill"),
    51: ("毛毛雨", "cloud.drizzle.fill", "cloud.drizzle.fill"),
    53: ("小毛雨", "cloud.drizzle.fill", "cloud.drizzle.fill"),
    55: ("密毛雨", "cloud.drizzle.fill", "cloud.drizzle.fill"),
    56: ("冻毛雨", "cloud.sleet.fill", "cloud.sleet.fill"),
    57: ("强冻毛雨", "cloud.sleet.fill", "cloud.sleet.fill"),
    61: ("小雨", "cloud.rain.fill", "cloud.rain.fill"),
    63: ("中雨", "cloud.rain.fill", "cloud.rain.fill"),
    65: ("大雨", "cloud.heavyrain.fill", "cloud.heavyrain.fill"),
    66: ("小冻雨", "cloud.sleet.fill", "cloud.sleet.fill"),
    67: ("大冻雨", "cloud.sleet.fill", "cloud.sleet.fill"),
    71: ("小雪", "cloud.snow.fill", "cloud.snow.fill"),
    73: ("中雪", "cloud.snow.fill", "cloud.snow.fill"),
    75: ("大雪", "cloud.snow.fill", "cloud.snow.fill"),
    77: ("米雪", "snowflake", "snowflake"),
    80: ("阵雨", "cloud.sun.rain.fill", "cloud.moon.rain.fill"),
    81: ("中阵雨", "cloud.rain.fill", "cloud.rain.fill"),
    82: ("强阵雨", "cloud.heavyrain.fill", "cloud.heavyrain.fill"),
    85: ("小阵雪", "cloud.snow.fill", "cloud.snow.fill"),
    86: ("大阵雪", "cloud.snow.fill", "cloud.snow.fill"),
    95: ("雷阵雨", "cloud.bolt.rain.fill", "cloud.bolt.rain.fill"),
    96: ("雷雨冰雹", "cloud.bolt.rain.fill", "cloud.bolt.rain.fill"),
    99: ("强雷暴", "cloud.bolt.rain.fill", "cloud.bolt.rain.fill"),
}


def map_wmo(code: Optional[int], is_day: bool = True) -> Tuple[str, str]:
    """Return (chinese_label, sf_symbol) for a WMO weather code."""
    if code is None:
        return ("未知", "cloud.fill")
    label, day_sym, night_sym = _WMO_MAP.get(int(code), ("阴", "cloud.fill", "cloud.fill"))
    return label, (day_sym if is_day else night_sym)


def _round_coord(val: Any, lo: float, hi: float) -> Optional[float]:
    if isinstance(val, bool) or val is None:
        return None
    try:
        f = float(val)
    except (TypeError, ValueError):
        return None
    if not (lo <= f <= hi):
        return None
    return round(f, 2)


def _build_tip(
    temp: Optional[float],
    temp_min: Optional[float],
    temp_max: Optional[float],
    precip_prob: Optional[int],
    code: Optional[int],
    wind_kmh: Optional[float],
) -> str:
    if code is not None and code >= 95:
        return "有雷雨风险，出门记得注意安全、带好伞。"
    if (precip_prob is not None and precip_prob >= 50) or (code is not None and 51 <= code <= 86):
        return "今天可能有雨雪，出门顺手带把伞吧。"
    if temp_min is not None and temp_max is not None and (temp_max - temp_min) >= 10:
        return f"昼夜温差 {round(temp_max - temp_min)}°，早晚记得添件外套。"
    if wind_kmh is not None and wind_kmh >= 28:
        return "今天风有点大，出门注意保暖防风。"
    if temp is not None and temp <= 8:
        return "外面比较冷，记得穿暖和一点。"
    if temp is not None and temp >= 32:
        return "天气偏热，记得多喝水、做好防晒。"
    return "天气挺舒服的，适合安心出门。"


def _parse_open_meteo(raw: Dict[str, Any], lat: float, lon: float) -> Dict[str, Any]:
    cur = raw.get("current") or {}
    daily = raw.get("daily") or {}
    hourly = raw.get("hourly") or {}

    code = int(cur["weather_code"]) if cur.get("weather_code") is not None else None
    is_day = bool(cur.get("is_day", 1))
    condition, icon = map_wmo(code, is_day=is_day)

    temp = round(float(cur["temperature_2m"]), 1) if cur.get("temperature_2m") is not None else None
    feels = round(float(cur["apparent_temperature"]), 1) if cur.get("apparent_temperature") is not None else None
    humidity = int(round(float(cur["relative_humidity_2m"]))) if cur.get("relative_humidity_2m") is not None else None
    wind_kmh = round(float(cur["wind_speed_10m"]), 1) if cur.get("wind_speed_10m") is not None else None

    d_times = daily.get("time") or []
    d_codes = daily.get("weather_code") or []
    d_max = daily.get("temperature_2m_max") or []
    d_min = daily.get("temperature_2m_min") or []
    d_precip = daily.get("precipitation_probability_max") or []

    daily_items: List[Dict[str, Any]] = []
    for i, date_str in enumerate(d_times[:7]):
        dc = int(d_codes[i]) if i < len(d_codes) and d_codes[i] is not None else None
        dl, di = map_wmo(dc, is_day=True)
        tmax = round(float(d_max[i]), 1) if i < len(d_max) and d_max[i] is not None else None
        tmin = round(float(d_min[i]), 1) if i < len(d_min) and d_min[i] is not None else None
        pp = int(round(float(d_precip[i]))) if i < len(d_precip) and d_precip[i] is not None else None
        daily_items.append(
            {
                "date": str(date_str),
                "condition": dl,
                "icon": di,
                "code": dc,
                "temp_max": tmax,
                "temp_min": tmin,
                "precip_prob": pp,
            }
        )

    today_min = daily_items[0]["temp_min"] if daily_items else None
    today_max = daily_items[0]["temp_max"] if daily_items else None
    today_precip = daily_items[0]["precip_prob"] if daily_items else None

    h_times = hourly.get("time") or []
    h_temps = hourly.get("temperature_2m") or []
    h_codes = hourly.get("weather_code") or []
    h_precip = hourly.get("precipitation_probability") or []

    cur_time_str = str(cur.get("time") or "")
    start_idx = 0
    if cur_time_str:
        cur_hour_prefix = cur_time_str[:13]
        for idx, t in enumerate(h_times):
            if str(t)[:13] >= cur_hour_prefix:
                start_idx = idx
                break

    hourly_items: List[Dict[str, Any]] = []
    for i in range(start_idx, min(len(h_times), start_idx + 12)):
        t_str = str(h_times[i])
        hour_label = t_str[11:16] if len(t_str) >= 16 else t_str
        hc = int(h_codes[i]) if i < len(h_codes) and h_codes[i] is not None else None
        hl, hi = map_wmo(hc, is_day=(6 <= int(hour_label[:2]) < 19) if hour_label[:2].isdigit() else True)
        ht = round(float(h_temps[i]), 1) if i < len(h_temps) and h_temps[i] is not None else None
        hp = int(round(float(h_precip[i]))) if i < len(h_precip) and h_precip[i] is not None else None
        hourly_items.append(
            {
                "time": hour_label,
                "temp": ht,
                "condition": hl,
                "icon": hi,
                "code": hc,
                "precip_prob": hp,
            }
        )

    tip = _build_tip(temp, today_min, today_max, today_precip, code, wind_kmh)

    return {
        "ok": True,
        "provider": "open-meteo",
        "lat_approx": lat,
        "lon_approx": lon,
        "updated_at": str(cur.get("time") or ""),
        "timezone": str(raw.get("timezone") or ""),
        "temp": temp,
        "feels_like": feels,
        "humidity": humidity,
        "wind_kmh": wind_kmh,
        "weather_code": code,
        "is_day": is_day,
        "condition": condition,
        "icon": icon,
        "temp_min": today_min,
        "temp_max": today_max,
        "precip_prob": today_precip,
        "tip": tip,
        "hourly": hourly_items,
        "daily": daily_items,
    }


def fetch_weather(lat_raw: Any, lon_raw: Any, force: bool = False) -> Optional[Dict[str, Any]]:
    """Fetch current + hourly + 7-day weather for coarse coordinates with 20-min cache."""
    lat = _round_coord(lat_raw, -90.0, 90.0)
    lon = _round_coord(lon_raw, -180.0, 180.0)
    if lat is None or lon is None:
        return None

    key = (lat, lon)
    now = time.monotonic()

    with _cache_lock:
        cached = _weather_cache.get(key)
        if cached and not force and (now - cached[0]) < CACHE_TTL_SECONDS:
            return cached[1]

    params = {
        "latitude": f"{lat:.2f}",
        "longitude": f"{lon:.2f}",
        "current": "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day",
        "hourly": "temperature_2m,weather_code,precipitation_probability",
        "daily": "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        "timezone": "auto",
        "forecast_days": "7",
    }
    url = f"{OPEN_METEO_URL}?{urlencode(params)}"
    req = Request(url, headers={"User-Agent": "DreamLanding/1.0"})

    try:
        with urlopen(req, timeout=HTTP_TIMEOUT_SECONDS) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
        parsed = _parse_open_meteo(payload, lat, lon)
        with _cache_lock:
            _weather_cache[key] = (time.monotonic(), parsed)
        return parsed
    except Exception:
        # Serve stale cache on transient network error
        if cached:
            return cached[1]
        return None


def weather_summary_line(weather: Optional[Dict[str, Any]]) -> str:
    """Format a compact Chinese weather line for summary_text."""
    if not weather or not weather.get("ok"):
        return ""
    parts: List[str] = []
    cond = weather.get("condition")
    temp = weather.get("temp")
    if cond and temp is not None:
        parts.append(f"{cond} {round(temp)}°")
    elif cond:
        parts.append(str(cond))
    elif temp is not None:
        parts.append(f"{round(temp)}°")

    tmin = weather.get("temp_min")
    tmax = weather.get("temp_max")
    if tmin is not None and tmax is not None:
        parts.append(f"{round(tmin)}°~{round(tmax)}°")

    pp = weather.get("precip_prob")
    if pp is not None and pp >= 30:
        parts.append(f"降水{pp}%")

    return "天气：" + " ".join(parts) if parts else ""
