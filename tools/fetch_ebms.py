#!/usr/bin/env python3
"""Regenerate app/src/main/assets/bus_lines.json from the official HCMC bus API.

Source: https://apicms.ebms.vn - the city bus-management API used by the
SaiGonBusMap app. Endpoints:
  /businfo/getstopsinbounds/{lng1}/{lat1}/{lng2}/{lat2}  stops (route numbers seen)
  /businfo/getroutebyid/{routeId}        route info (RouteIds are sparse -> scan)
  /businfo/getvarsbyroute/{routeId}      variations (directions)
  /businfo/getstopsbyvar/{routeId}/{var} ordered stops of one variation

Run from the repo root:  python tools/fetch_ebms.py
The stops-in-bounds dump is cached at tools/cache/allstops.json (gitignored).
"""
import argparse
import json
import math
import os
import subprocess
import sys
import time
import urllib.request
from datetime import date

BASE = "https://apicms.ebms.vn"
UA = {"User-Agent": "hcmc-bus-tracker/1.0 (personal offline data build)"}
# HCMC bbox for the stops dump: lng1, lat1, lng2, lat2
STOPS_BBOX = (106.40, 10.30, 106.95, 10.90)
# Verified active suburban routes (Cu Chi / Tay Ninh corridor) whose stops fall
# outside the bbox above; kept even though no in-bbox stop lists their number.
EXTRA_KEEP = {"100", "107", "126", "70", "70-1", "70-2", "79", "87"}

# Windows consoles may default to cp1252; force UTF-8 so Vietnamese names print.
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

transport = None


def _get_urllib(url, timeout):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read().decode("utf-8", errors="replace")


def _get_curl(url, timeout):
    out = subprocess.run(
        ["curl", "-s", "--max-time", str(timeout), "-A", "hcmc-bus-tracker/1.0", url],
        capture_output=True, timeout=timeout + 10,
    )
    if out.returncode != 0:
        raise RuntimeError(f"curl exit {out.returncode}")
    return out.stdout.decode("utf-8", errors="replace")


def pick_transport():
    global transport
    url = BASE + "/businfo/getroutebyid/1"
    try:
        if _get_urllib(url, 20).strip():
            transport = _get_urllib
            return
    except Exception:
        pass
    try:
        if _get_curl(url, 20).strip():
            transport = _get_curl
            return
    except Exception:
        pass
    sys.exit("ERROR: no working HTTP transport (urllib and curl both failed)")


def get_json(path, retries=4, timeout=25):
    url = BASE + path
    last = None
    for attempt in range(retries):
        try:
            body = transport(url, timeout)
            return json.loads(body) if body.strip() else None
        except Exception as e:
            last = e
            time.sleep(1.0 + attempt)
    raise RuntimeError(f"GET {path} failed after {retries} tries: {last}")


def load_allstops(path, refresh=False):
    """Stops-in-bounds dump: load from disk, or fetch and cache it."""
    if not refresh:
        try:
            with open(path, encoding="utf-8") as f:
                return json.load(f)
        except (OSError, ValueError):
            pass
    lng1, lat1, lng2, lat2 = STOPS_BBOX  # all four bounds, in (lng1, lat1, lng2, lat2) order
    print(f"fetching stops dump -> {path}")
    data = get_json(f"/businfo/getstopsinbounds/{lng1}/{lat1}/{lng2}/{lat2}", timeout=120)
    if not isinstance(data, list):
        sys.exit("ERROR: stops dump fetch failed")
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    return data


def route_numbers(stops):
    nums = set()
    for s in stops:
        for r in (s.get("Routes") or "").split(","):
            r = r.strip()
            if r:
                nums.add(r)
    return nums


def haversine_m(lat1, lon1, lat2, lon2):
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = p2 - p1
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    a = max(0.0, min(1.0, a))  # clamp floating-point drift out of asin/sqrt domain
    return 2 * r * math.asin(math.sqrt(a))


def build_stops(raw):
    """Ordered stop list; drops null coords and collapses consecutive
    near-duplicates so 'stops to go' stays honest:
      - < 25 m apart: always collapsed (coordinate jitter on the same stop),
      - same name < 100 m apart: collapsed (same stop listed twice).
    Distinct stops that merely share a generic name (>= 100 m apart) are kept."""
    out = []
    for s in raw:
        if not isinstance(s, dict):
            continue
        lat, lon = s.get("Lat"), s.get("Lng")
        if lat is None or lon is None:
            continue
        name = (s.get("Name") or s.get("Code") or "").strip() or "Stop"
        if out:
            p = out[-1]
            d = haversine_m(p["lat"], p["lon"], lat, lon)
            if d < 25 or (p["name"] == name and d < 100):
                continue
        out.append({"name": name, "lat": round(float(lat), 6), "lon": round(float(lon), 6)})
    return out


def sort_key(line_id):
    try:
        return (0, float(line_id), "")
    except ValueError:
        return (1, 0.0, line_id)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="app/src/main/assets/bus_lines.json")
    ap.add_argument("--max-id", type=int, default=600)
    ap.add_argument("--delay", type=float, default=0.15)
    ap.add_argument("--allstops", default="tools/cache/allstops.json")
    ap.add_argument("--refresh", action="store_true", help="ignore the cached stops dump and refetch it")
    args = ap.parse_args()

    pick_transport()
    print(f"transport: {transport.__name__}")

    stops = load_allstops(args.allstops, refresh=args.refresh)
    active_nums = route_numbers(stops)
    print(f"stops dump: {len(stops)} stops, {len(active_nums)} route numbers")

    # 1) scan route ids (sparse, not contiguous). Scan to max-id; only stop
    #    early after 150 consecutive misses so high-id routes are not cut off.
    routes = {}
    misses = 0
    stopped_at = args.max_id
    for rid in range(1, args.max_id + 1):
        try:
            info = get_json(f"/businfo/getroutebyid/{rid}")
        except RuntimeError as e:
            print(f"  route {rid}: FAILED ({e})")
            continue
        if isinstance(info, dict) and info.get("RouteId"):
            routes[rid] = info
            misses = 0
        else:
            misses += 1
            if misses >= 150:
                stopped_at = rid
                print(f"  stopping scan early at id {rid} (150 consecutive misses)")
                break
        time.sleep(args.delay)
    print(f"routes found: {len(routes)} (ids 1..{stopped_at})")
    if not routes:
        sys.exit("ERROR: no routes found - API changed or unreachable")

    # 2) variations + ordered stops per route. The outbound variation becomes
    #    "stops"; a distinct inbound variation (when EBMS provides one) becomes
    #    "reverse" - HCMC has one-way streets where reversing the outbound list
    #    would place stops on the wrong side of the road.
    lines, seen_ids, skipped = [], set(), 0
    for rid in sorted(routes):
        info = routes[rid]
        no = str(info.get("RouteNo") or rid).strip() or str(rid)
        if no not in active_nums and no not in EXTRA_KEEP:
            skipped += 1
            continue
        try:
            vars_ = get_json(f"/businfo/getvarsbyroute/{rid}")
        except RuntimeError as e:
            print(f"  route {rid} ({no}): vars FAILED ({e})")
            continue
        time.sleep(args.delay)
        if not isinstance(vars_, list) or not vars_:
            skipped += 1
            continue
        chosen = next((v for v in vars_ if v.get("Outbound")), vars_[0])
        var_id = chosen.get("RouteVarId")
        if var_id is None:
            skipped += 1
            continue
        try:
            stops_raw = get_json(f"/businfo/getstopsbyvar/{rid}/{var_id}")
        except RuntimeError as e:
            print(f"  route {rid} ({no}): stops FAILED ({e})")
            continue
        time.sleep(args.delay)
        if not isinstance(stops_raw, list):
            skipped += 1
            continue
        stops_list = build_stops(stops_raw)
        if len(stops_list) < 2:
            # 2-stop school shuttles are valid lines; 1-stop stubs are not.
            print(f"  route {rid} ({no}): skipped ({len(stops_list)} usable stops)")
            skipped += 1
            continue

        inbound = next(
            (v for v in vars_
             if v.get("RouteVarId") is not None and v.get("RouteVarId") != var_id and not v.get("Outbound")),
            None,
        )
        reverse_list = []
        if inbound is not None:
            try:
                rev_raw = get_json(f"/businfo/getstopsbyvar/{rid}/{inbound['RouteVarId']}")
            except RuntimeError as e:
                print(f"  route {rid} ({no}): reverse stops FAILED ({e})")
                rev_raw = None
            time.sleep(args.delay)
            if isinstance(rev_raw, list):
                reverse_list = build_stops(rev_raw)

        line_id = no if no not in seen_ids else f"{no}-{rid}"
        seen_ids.add(line_id)
        title = (info.get("RouteName") or "").strip()
        if not title:
            title = f"{chosen.get('StartStop', '?')} - {chosen.get('EndStop', '?')}"
        line = {"id": line_id, "name": f"{line_id} · {title}", "stops": stops_list}
        if len(reverse_list) >= 2 and reverse_list != stops_list:
            line["reverse"] = reverse_list
        lines.append(line)

    lines.sort(key=lambda l: sort_key(l["id"]))
    print(f"lines built: {len(lines)} (skipped {skipped} non-city/incomplete routes)")

    doc = {
        "_comment": (
            "HCMC bus lines derived from apicms.ebms.vn (the official city bus-management "
            "API, same source the SaiGonBusMap app uses). 'stops' is the outbound direction; "
            "'reverse' is the real inbound list when EBMS provides one (the app falls back to "
            "reversing 'stops' otherwise). Regenerate: python tools/fetch_ebms.py"
        ),
        "generated": str(date.today()),
        "lines": lines,
    }
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, indent=1)

    total_stops = sum(len(l["stops"]) for l in lines)
    total_rev = sum(len(l.get("reverse", [])) for l in lines)
    print(f"wrote {args.out}: {len(lines)} lines, {total_stops} stops (+{total_rev} reverse)")

    found = {l["id"] for l in lines}
    missing = sorted(active_nums - found)
    extra = sorted(found - active_nums)
    print(f"coverage: {len(active_nums)} city route numbers; missing: {len(missing)} -> {missing[:40]}")
    print(f"kept beyond city set (suburban): {extra}")


if __name__ == "__main__":
    main()