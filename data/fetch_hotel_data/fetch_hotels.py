#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Trip.com（携程国际版 hk.trip.com）酒店数据爬虫
================================================

数据来源（均为真实公开页面）：
  1. 列表页  https://hk.trip.com/hotels/list?city=30&checkIn=...&checkOut=...
     - 页面为 Next.js 流式 SSR，酒店数据内嵌在 self.__next_f.push(...) flight 数据流中
       的 initListData.hotelList 节点（每轮约 12 家）
     - 提取字段：hotelId、中英文名、星级、评分、评论数、一句话点评、价格（含税总额、
       划线价）、商圈、地址、经纬度(BD09)、封面图+组图、特色亮点标签
  2. 详情页  https://hk.trip.com/hotels/detail/?hotelId=xxx&cityId=30&...
     - 详情数据内嵌在 flight 流的 seoSSRData 节点 + travelTypeList 分组
     - 提取字段：住宿须知、FAQ、房型列表（床型/窗户/吸烟/面积/楼层/WiFi/基础
       设施/图片）、出行类型评论统计等

说明：
  - 用户提供的原始链接是移动版 /m/hotels/list，但其列表数据由前端 JS 异步拉取，
    HTML 中不含酒店数据（enableSsrHotelList=F）。桌面版 /hotels/list 同一城市
    同一日期参数，数据 SSR 直出，因此本脚本使用桌面版页面，两者数据同源。
  - city=30 对应深圳（Trip.com 城市表），可通过 --city 换城市。
  - 列表页 SSR 推荐集每次请求有轻微漂移，脚本通过多轮请求 + 参数变体累积
    去重 hotelId 池，再逐个抓取详情页。

合规提示：仅限学习与研究用途，请控制请求频率、遵守站点服务条款与 robots 协议。

用法示例：
  python3 fetch_hotels.py \
      --city 30 --checkin 2026-12-01 --checkout 2026-12-02 \
      --list-rounds 6 --max-detail 15 --delay 3 --outdir hotel_data
"""

import argparse
import csv
import json
import random
import re
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote_plus

import requests

# ---------------------------------------------------------------- 常量

BASE = "https://hk.trip.com"
UA = ("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
LANG = "zh-HK,zh;q=0.9,en;q=0.8"

LIST_VARIANTS = [
    "",                                # 默认推荐排序
    "&sort=PriceLowToHigh",
    "&sort=PriceHighToLow",
    "&sort=ScoreHighToLow",
]

# ---------------------------------------------------------------- HTTP

def build_session() -> requests.Session:
    s = requests.Session()
    s.headers.update({
        "User-Agent": UA,
        "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language": LANG,
        "Accept-Encoding": "gzip, deflate",
        "Connection": "keep-alive",
    })
    return s


def fetch_html(session: requests.Session, url: str, retries: int = 3,
               timeout: int = 30) -> str:
    """带退避重试的 GET。403/429/5xx 指数退避，网络错误同样重试。"""
    last_err = None
    for attempt in range(retries):
        try:
            r = session.get(url, timeout=timeout)
            if r.status_code == 200:
                r.encoding = "utf-8"
                return r.text
            last_err = f"HTTP {r.status_code}"
            if r.status_code in (403, 429) or r.status_code >= 500:
                backoff = (2 ** attempt) * 5 + random.uniform(0, 3)
                log(f"  [warn] {last_err}, 退避 {backoff:.1f}s 后重试 ({attempt+1}/{retries})")
                time.sleep(backoff)
                continue
            r.raise_for_status()
        except requests.RequestException as e:
            last_err = f"{type(e).__name__}: {e}"
            backoff = (2 ** attempt) * 5 + random.uniform(0, 3)
            log(f"  [warn] {last_err}, 退避 {backoff:.1f}s 后重试 ({attempt+1}/{retries})")
            time.sleep(backoff)
    raise RuntimeError(f"请求失败(重试{retries}次): {url} -> {last_err}")

# ---------------------------------------------------------------- flight 数据流解析

_ESC_RE = re.compile(r"\\u[0-9a-fA-F]{4}|\\x[0-9a-fA-F]{2}|\\.")
_ESC_MAP = {'n': '\n', 't': '\t', 'r': '\r', 'b': '\b', 'f': '\f',
            '"': '"', "'": "'", '\\': '\\', '/': '/'}


def _unescape_repl(m: "re.Match") -> str:
    e = m.group(0)
    if e.startswith("\\u") or e.startswith("\\x"):
        try:
            return chr(int(e[2:], 16))
        except ValueError:
            return e
    return _ESC_MAP.get(e[1], e[1])


def js_unescape(s: str) -> str:
    """反转义 __next_f.push 中的 JS 字符串字面量。"""
    return _ESC_RE.sub(_unescape_repl, s)


_FLIGHT_RE = re.compile(r'self\.__next_f\.push\(\[1,"(.*?)"\]\)', re.S)


def flight_text(html: str) -> str:
    """把页面里所有 flight 分块反转义后拼接成大字符串。"""
    return "".join(js_unescape(c) for c in _FLIGHT_RE.findall(html))


def extract_balanced(text: str, key: str, opener: str = "{", closer: str = "}") -> "object | None":
    """在 text 中定位 key，截取其后第一个配对的 JSON 值并解析返回。"""
    i = text.find(key)
    if i < 0:
        return None
    j = text.find(opener, i)
    if j < 0:
        return None
    depth = 0
    in_str = False
    esc = False
    for k in range(j, len(text)):
        ch = text[k]
        if in_str:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
            elif ch == opener:
                depth += 1
            elif ch == closer:
                depth -= 1
                if depth == 0:
                    try:
                        return json.loads(text[j:k + 1])
                    except json.JSONDecodeError:
                        return None
    return None

# ---------------------------------------------------------------- 列表页解析

def _first_pos(map_coordinate: list) -> dict:
    """从 mapCoordinate 数组中取 WGS84/GCJ/BD09 第一组合法坐标。"""
    for c in map_coordinate or []:
        lat, lon = c.get("latitude"), c.get("longitude")
        if lat and lon:
            return {"latitude": float(lat), "longitude": float(lon),
                    "coord_type": c.get("gcoordType")}
    return {"latitude": None, "longitude": None, "coord_type": None}


def _clean_count(raw: str) -> "int | None":
    if not raw:
        return None
    m = re.search(r"([\d,]+)", str(raw))
    if m:
        try:
            return int(m.group(1).replace(",", ""))
        except ValueError:
            return None
    return None


def parse_list_page(html: str, source_tag: str, checkin: str, checkout: str) -> list:
    """从列表页 flight 提取规范化酒店条目。"""
    text = flight_text(html)
    init = extract_balanced(text, '"initListData"')
    if not (isinstance(init, dict) and init.get("hotelList")):
        init = extract_balanced(text, '"hotelList"')
        hotel_list = init if isinstance(init, list) else []
    else:
        hotel_list = init["hotelList"]

    items = []
    for h in hotel_list:
        try:
            info = h.get("hotelInfo") or {}
            summary = info.get("summary") or {}
            name_info = info.get("nameInfo") or {}
            comment = info.get("commentInfo") or {}
            room0 = (h.get("roomInfo") or [{}])[0] if h.get("roomInfo") else {}
            price = room0.get("priceInfo") or {}
            pos = info.get("positionInfo") or {}
            imgs = info.get("hotelImages") or {}
            highlights = (info.get("highlightsModule") or {}).get("highlightsItemList") or []
            star = info.get("hotelStar") or {}
            coord = _first_pos(pos.get("mapCoordinate"))

            items.append({
                "hotel_id": str(summary.get("hotelId") or ""),
                "master_hotel_id": str(summary.get("masterHotelId") or ""),
                "name": name_info.get("name"),
                "name_en": name_info.get("enName"),
                "star": star.get("star"),
                "score": comment.get("commentScore"),
                "score_desc": comment.get("commentDescription"),
                "comment_count": _clean_count(comment.get("commenterNumber")),
                "ugc_sentence": comment.get("ugcSentence"),
                "price": price.get("price"),
                "currency": price.get("currency"),
                "display_price": price.get("displayPrice"),
                "strike_price": price.get("deletePrice"),
                "total_price_note": price.get("priceExplanation"),
                "city_id": pos.get("cityId"),
                "city_name": pos.get("cityName"),
                "zone": " | ".join(pos.get("zoneNames") or []) or None,
                "address": pos.get("address"),
                "position_desc": " | ".join(pos.get("positionDescs") or []) or None,
                "latitude": coord["latitude"],
                "longitude": coord["longitude"],
                "coord_type": coord["coord_type"],
                "cover_image": imgs.get("url"),
                "images": [im.get("url") for im in (imgs.get("multiImgs") or []) if im.get("url")],
                "highlights": [{"title": x.get("title"), "desc": x.get("desc")}
                               for x in highlights if x.get("title")],
                "is_ad": bool((info.get("advertiseInfo") or {}).get("isAdHotel")),
                "source_tag": source_tag,
                "list_url": f"{BASE}/hotels/detail/?hotelId={summary.get('hotelId')}"
                            f"&checkIn={checkin}&checkOut={checkout}",
                "scraped_at": _now(),
            })
        except Exception as e:  # 单条解析失败不阻塞整体
            log(f"  [warn] 列表条目解析失败: {e}")
    return [it for it in items if it["hotel_id"]]

# ---------------------------------------------------------------- 详情页解析

def _pick_text(d) -> "str | None":
    """从 {contentList:[...]}/{desc}/{name} 等结构中提取人读文本。"""
    if d is None:
        return None
    if not isinstance(d, dict):
        return str(d)
    cl = d.get("contentList") or d.get("list")
    if isinstance(cl, list) and cl and not isinstance(cl[0], (dict, list)):
        return ", ".join(str(x) for x in cl)
    for k in ("desc", "content", "name", "text", "title"):
        v = d.get(k)
        if v:
            return str(v)
    cp = d.get("cpxBedInfo")
    if isinstance(cp, dict):
        parts = []
        for x in cp.get("bedDetail") or []:
            parts.extend(str(s) for s in (x.get("detail") or []))
        if parts:
            return ", ".join(parts)
    return None


def _fac_name(f) -> "str | None":
    if isinstance(f, dict):
        for k in ("name", "facilityName", "title", "content", "desc", "text"):
            if f.get(k):
                return str(f[k])
    elif isinstance(f, str):
        return f
    return None


def _room_summary(room: dict) -> dict:
    pics = room.get("pictureInfo") or []
    facilities = room.get("newFacilityList") or []
    return {
        "room_id": room.get("id"),
        "name": room.get("name"),
        "capacity": room.get("person"),
        "children": room.get("children"),
        "bed": _pick_text(room.get("bedInfo")),
        "window": _pick_text(room.get("windowInfo")),
        "smoking": _pick_text(room.get("smokeInfo")),
        "area": _pick_text(room.get("areaInfo")),
        "floor": _pick_text(room.get("floorInfo")),
        "wifi": _pick_text(room.get("wifiInfo")),
        "base_facilities": [n for n in (_fac_name(f) for f in (room.get("baseFacilityInfo") or [])) if n],
        "facilities": [n for n in (_fac_name(f) for f in facilities) if n],
        "pictures": [p.get("url") for p in pics if isinstance(p, dict) and p.get("url")],
    }


def parse_detail_page(html: str, hotel_id: str, checkin: str, checkout: str) -> "dict | None":
    """从详情页 flight 提取 seoSSRData 与评论分组统计。"""
    text = flight_text(html)
    ssr = extract_balanced(text, '"seoSSRData"')
    if not isinstance(ssr, dict):
        return None
    travel_types = extract_balanced(text, '"travelTypeList"', "[", "]") or []

    seo = ssr.get("seoInfo") or {}
    rooms_map = (ssr.get("seoHotelRooms") or {}).get("physicRoomMap") or {}

    return {
        "hotel_id": hotel_id,
        "detail_url": f"{BASE}/hotels/detail/?hotelId={hotel_id}"
                      f"&checkIn={checkin}&checkOut={checkout}",
        "name": seo.get("hotelName"),
        "name_en": seo.get("hotelEnName"),
        "star": seo.get("star"),
        "city_name": seo.get("cityName"),
        "city_en_name": seo.get("cityEnName"),
        "about_list": (seo.get("hotelInfo") or {}).get("list") or [],
        "faq": [{"question": q.get("title"), "answer": q.get("answer")}
                for q in (ssr.get("FAQ") or {}).get("list", []) if q.get("title")],
        "travel_type_stats": [{"id": t.get("id"), "name": t.get("name"),
                               "comment_count": t.get("commentCount")}
                              for t in travel_types if isinstance(t, dict)],
        "rooms": [_room_summary(r) for r in rooms_map.values()],
        "scraped_at": _now(),
    }

# ---------------------------------------------------------------- 采集流程

def collect_list(session, city, checkin, checkout, rounds, keywords, delay) -> list:
    """多轮请求列表页变体，累积去重酒店条目。"""
    base_url = (f"{BASE}/hotels/list?city={city}&checkIn={checkin}&checkOut={checkout}"
                f"&crn=1&adult=2&children=0&barCurr=HKD")
    variants = []
    for tpl in LIST_VARIANTS:
        variants.append(("default" if not tpl else tpl.strip("&").split("=")[1],
                         base_url + tpl))
    for kw in keywords:
        variants.append((f"keyword:{kw}", base_url + f"&keyword={quote_plus(kw)}"))

    merged: "dict[str, dict]" = {}
    stale_rounds = 0
    for rd in range(1, rounds + 1):
        round_before = len(merged)
        for tag, url in variants:
            try:
                html = fetch_html(session, url)
                items = parse_list_page(html, tag, checkin, checkout)
                new = 0
                for it in items:
                    if it["hotel_id"] not in merged:
                        merged[it["hotel_id"]] = it
                        new += 1
                log(f"[list {rd}/{rounds}] {tag}: +{new}/{len(items)} 累计 {len(merged)}")
            except Exception as e:
                log(f"[list {rd}/{rounds}] {tag}: 失败 {e}")
            time.sleep(delay * random.uniform(0.7, 1.4))
        if len(merged) == round_before:
            stale_rounds += 1
            if stale_rounds >= 2:
                log(f"[list] 连续 {stale_rounds} 轮无新增，提前结束")
                break
        else:
            stale_rounds = 0
    return list(merged.values())


def collect_details(session, hotel_ids, city, checkin, checkout, max_detail,
                    delay, outdir: Path) -> list:
    """逐个抓取详情页并保存。"""
    ids = hotel_ids[:max_detail] if max_detail else hotel_ids
    details, failed = [], []
    detail_dir = outdir / "hotel_details"
    detail_dir.mkdir(parents=True, exist_ok=True)

    for i, hid in enumerate(ids, 1):
        url = (f"{BASE}/hotels/detail/?hotelId={hid}&cityId={city}"
               f"&checkIn={checkin}&checkOut={checkout}&crn=1&adult=2&children=0&barCurr=HKD")
        try:
            html = fetch_html(session, url)
            data = parse_detail_page(html, hid, checkin, checkout)
            if data is None:
                raise RuntimeError("未找到 seoSSRData（页面结构变化或被反爬）")
            out_file = detail_dir / f"{hid}.json"
            out_file.write_text(json.dumps(data, ensure_ascii=False, indent=2),
                                encoding="utf-8")
            details.append(data)
            log(f"[detail {i}/{len(ids)}] {hid} '{(data.get('name') or '?')[:24]}' "
                f"房型{len(data['rooms'])} FAQ{len(data['faq'])} -> {out_file.name}")
        except Exception as e:
            failed.append({"hotel_id": hid, "error": str(e)})
            log(f"[detail {i}/{len(ids)}] {hid} 失败: {e}")
        time.sleep(delay * random.uniform(0.7, 1.4))
    return details, failed

# ---------------------------------------------------------------- 输出

CSV_FIELDS = ["hotel_id", "name", "name_en", "star", "score", "score_desc",
              "comment_count", "price", "currency", "display_price", "strike_price",
              "total_price_note", "zone", "address", "position_desc",
              "latitude", "longitude", "coord_type", "city_name",
              "ugc_sentence", "source_tag"]


def write_csv(items, path: Path):
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=CSV_FIELDS, extrasaction="ignore")
        w.writeheader()
        for it in items:
            w.writerow(it)


def write_report(outdir, args, hotels, details, failed):
    report = {
        "run_at": _now(),
        "args": {k: (str(v) if isinstance(v, Path) else v) for k, v in vars(args).items()},
        "list_items": len(hotels),
        "detail_ok": len(details),
        "detail_failed": failed,
        "outputs": {
            "list_json": "hotels_list.json",
            "list_csv": "hotels_summary.csv",
            "details_dir": "hotel_details/",
            "details_all": "hotel_details_all.json",
        },
    }
    (outdir / "run_report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

# ---------------------------------------------------------------- 工具

def log(msg: str):
    print(f"[{datetime.now().strftime('%H:%M:%S')}] {msg}", flush=True)


def _now() -> str:
    return datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds")

# ---------------------------------------------------------------- main

def main():
    ap = argparse.ArgumentParser(description="Trip.com 酒店列表+详情页爬虫（SSR flight 数据流版）")
    ap.add_argument("--city", default="30", help="Trip.com 城市 ID（30=深圳）")
    ap.add_argument("--checkin", default="2026-12-01")
    ap.add_argument("--checkout", default="2026-12-02")
    ap.add_argument("--adult", type=int, default=2)
    ap.add_argument("--children", type=int, default=0)
    ap.add_argument("--rooms", type=int, default=1, help="房间数 crn")
    ap.add_argument("--currency", default="HKD")
    ap.add_argument("--list-rounds", type=int, default=4, help="列表页抓取轮数（每轮含多个排序变体）")
    ap.add_argument("--keywords", nargs="*", default=["羅湖", "福田", "南山"],
                    help="扩大酒店集合的关键词变体")
    ap.add_argument("--max-detail", type=int, default=0, help="详情页抓取上限（0=全部）")
    ap.add_argument("--delay", type=float, default=3.0, help="请求基础间隔秒数（随机浮动）")
    ap.add_argument("--outdir", default="hotel_data", help="输出目录")
    args = ap.parse_args()

    outdir = Path(args.outdir)
    outdir.mkdir(parents=True, exist_ok=True)
    session = build_session()

    log(f"开始: city={args.city} {args.checkin}->{args.checkout} 输出 {outdir.resolve()}")
    hotels = collect_list(session, args.city, args.checkin, args.checkout,
                          args.list_rounds, args.keywords, args.delay)
    log(f"列表收集完成: {len(hotels)} 家酒店")
    if not hotels:
        log("[fatal] 列表页未提取到任何酒店，页面结构可能变化")
        sys.exit(2)

    (outdir / "hotels_list.json").write_text(
        json.dumps(hotels, ensure_ascii=False, indent=2), encoding="utf-8")
    write_csv(hotels, outdir / "hotels_summary.csv")

    hotel_ids = [h["hotel_id"] for h in hotels]
    details, failed = collect_details(session, hotel_ids, args.city,
                                      args.checkin, args.checkout,
                                      args.max_detail, args.delay, outdir)
    (outdir / "hotel_details_all.json").write_text(
        json.dumps(details, ensure_ascii=False, indent=2), encoding="utf-8")
    write_report(outdir, args, hotels, details, failed)

    log(f"全部完成: 列表 {len(hotels)} 家 | 详情成功 {len(details)} 失败 {len(failed)}")
    log(f"输出: {outdir.resolve()}")


if __name__ == "__main__":
    main()
