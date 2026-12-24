#!/usr/bin/env python3
"""Build the offline search database (SQLite + FTS4) for the Point B app.

Inputs (every one except the OSM extract is optional — a missing source is
reported in the stats and the build carries on):

  --pbf        OSM extract clipped to the area (.osm.pbf or .osm)
  --register   civic addresses with postal codes (fetch_nar.py, Statistics Canada)
  --addresses  City of Calgary "Parcel Address" CSV export
  --licences   City of Calgary "Business Licences" CSV export
  --overture   Overture Maps places as GeoJSONSeq (overturemaps download)

Output: a SQLite file with

  poi(id, name, grp, cat, addr, phone, web, hours, lat, lon, rank, src, bld, email)
  poi_fts(name, kw)      contentless FTS4, docid = poi.id
  addr(id, label, lat, lon, tail)      label "800 Macleod Trail SE", tail "Calgary, AB T2G 2M3"
  addr_fts(label)        contentless FTS4, docid = addr.id
  entr(id, bld, lat, lon, kind, brg, label)   building entrances; poi.bld points at the building
  sig(id, lat, lon, brg, kind)   traffic lights; brg = the direction of travel they apply to, -1 = any
  stop(id, lat, lon, brg)        stop signs; brg = the direction of travel that has to stop
  tree(lat, lon, k)              the city's public trees, in millionths of a degree;
                         k = 0..2 a small, medium, large leafy tree, 3..5 the same for a conifer
  bldg(id, lat, lon, kind, name, floors)    what a building is: a point inside it, the OSM kind
                         (apartments, retail...), its name and floors (0 = not known)
  cam(id, lat, lon, kind, dir, name, src)   enforcement cameras; kind red | red+speed | speed,
                         dir = the direction of travel they watch, -1 = unknown
  grp(id, label, color, rank, map)
  meta(key, value)

FTS4 (not FTS5) on purpose: it is compiled into SQLite on every Android version.
New columns are only ever added at the end, so an older app keeps working with a newer pack.
"""

import argparse
import csv
import json
import math
import os
import re
import sqlite3
import sys
import time
import unicodedata
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import categories as C  # noqa: E402
import addressing as A  # noqa: E402
import entrances as E  # noqa: E402
import cameras as K  # noqa: E402

csv.field_size_limit(1 << 30)


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ------------------------------------------------------------- helpers ------

class BBox:
    def __init__(self, text):
        self.w, self.s, self.e, self.n = [float(x) for x in text.split(",")]

    def has(self, lat, lon):
        return self.s <= lat <= self.n and self.w <= lon <= self.e


M_PER_DEG_LAT = 111_320.0


def dist_m(lat1, lon1, lat2, lon2):
    dy = (lat2 - lat1) * M_PER_DEG_LAT
    dx = (lon2 - lon1) * M_PER_DEG_LAT * math.cos(math.radians((lat1 + lat2) / 2))
    return math.hypot(dx, dy)


CELL = 0.002  # ~220 m north-south, ~140 m east-west at Calgary's latitude


def cell_of(lat, lon):
    return int(math.floor(lat / CELL)), int(math.floor(lon / CELL))


def neighbours(cell):
    cy, cx = cell
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            yield cy + dy, cx + dx


_NAME_DROP = {"ltd", "inc", "corp", "co", "the", "limited", "llc", "ltee", "company", "calgary"}
_NON_ALNUM = re.compile(r"[^0-9a-zа-яё]+")


def norm_name(name):
    s = unicodedata.normalize("NFKD", name)
    s = "".join(ch for ch in s if not unicodedata.combining(ch))
    s = s.lower().replace("&", " and ").replace("'", "").replace("\u2019", "")
    toks = [t for t in _NON_ALNUM.split(s) if t and t not in _NAME_DROP]
    return " ".join(toks)


def clean(s, limit=300):
    if s is None:
        return ""
    s = str(s).replace("\r", " ").replace("\n", " ").replace("\t", " ").strip()
    s = re.sub(r"\s{2,}", " ", s)
    return s[:limit]


def clean_url(u):
    u = clean(u, 400)
    if not u:
        return ""
    if not re.match(r"^https?://", u, re.I):
        u = "https://" + u
    return u


def clean_email(e):
    e = clean(e, 120).split(";")[0].split(",")[0].strip().lower()
    if e.startswith("mailto:"):
        e = e[7:]
    return e if re.fullmatch(r"[^@\s]+@[^@\s]+\.[a-z]{2,}", e) else ""


def clean_phone(p):
    p = clean(p, 60)
    if not p:
        return ""
    return p.split(";")[0].strip()


_POINT_RE = re.compile(r"(-?\d+(?:\.\d+)?)[ ,]+(-?\d+(?:\.\d+)?)")


def find_col(header, *names, contains=()):
    low = [h.strip().lower() for h in header]
    for n in names:
        if n in low:
            return low.index(n)
    for needle in contains:
        for i, h in enumerate(low):
            if needle in h:
                return i
    return None


def cell(row, i):
    return row[i].strip() if i is not None and i < len(row) and row[i] else ""


def row_latlon(row, i_lat, i_lon, i_point, bbox):
    """Coordinates from explicit lat/lon columns or from a 'POINT (lon lat)' / '(lat, lon)' column."""
    try:
        if i_lat is not None and i_lon is not None and row[i_lat] and row[i_lon]:
            lat, lon = float(row[i_lat]), float(row[i_lon])
            if bbox.has(lat, lon):
                return lat, lon
    except (ValueError, IndexError):
        pass
    if i_point is not None and i_point < len(row) and row[i_point]:
        m = _POINT_RE.search(row[i_point])
        if m:
            a, b = float(m.group(1)), float(m.group(2))
            if bbox.has(b, a):      # WKT order: lon lat
                return b, a
            if bbox.has(a, b):      # "(lat, lon)"
                return a, b
    return None


# ------------------------------------------------------------ collector -----

class Places:
    """Accumulates places and merges duplicates coming from different sources."""

    def __init__(self):
        self.items = []
        self.grid = defaultdict(list)   # cell -> [index]
        self.merged = 0

    def add(self, name, grp, cat, lat, lon, src, addr="", phone="", web="", hours="",
            extra_kw="", near_m=150.0, dedupe=True, tail="", level="", email=""):
        name = clean(name, 160)
        if not name:
            return None
        key = norm_name(name)
        cell = cell_of(lat, lon)
        if dedupe and key:
            for nb in neighbours(cell):
                for idx in self.grid.get(nb, ()):
                    it = self.items[idx]
                    d = dist_m(lat, lon, it["lat"], it["lon"])
                    if d > near_m:
                        continue
                    k2 = it["key"]
                    same = key == k2
                    if not same and d <= 70 and min(len(key), len(k2)) >= 6:
                        # "Walmart" / "Walmart Supercentre" are one place; "Safeway" / "Safeway Pharmacy" are two
                        generic = ("other", "service", "office", "shop")
                        if grp == it["grp"] or grp in generic or it["grp"] in generic:
                            same = key.startswith(k2) or k2.startswith(key)
                    if not same:
                        continue
                    # merge: keep the first (more trusted) record, fill the gaps
                    if addr and not it["addr"]:
                        it["addr"], it["tail"] = clean(addr, 160), clean(tail, 80)
                    elif tail and not it["tail"]:
                        it["tail"] = clean(tail, 80)
                    for f, v in (("phone", phone), ("web", web), ("hours", hours)):
                        if v and not it[f]:
                            it[f] = v
                    if email and not it["email"]:
                        it["email"] = clean_email(email)
                    if it["grp"] in ("other", "service", "office", "shop") and grp not in ("other", "service", "office"):
                        it["grp"] = grp
                        if cat:
                            it["cat"] = cat
                    if extra_kw:
                        it["kw"] = (it["kw"] + " " + extra_kw).strip()
                    if src not in it["src"]:
                        it["src"] += "+" + src
                    self.merged += 1
                    return idx
        self.items.append({
            "name": name, "key": key, "grp": grp, "cat": clean(cat, 80), "lat": lat, "lon": lon,
            "addr": clean(addr, 160), "phone": clean_phone(phone), "web": clean_url(web),
            "hours": clean(hours, 200), "kw": clean(extra_kw, 200), "src": src,
            "tail": clean(tail, 80), "level": level, "bld": 0, "email": clean_email(email),
        })
        idx = len(self.items) - 1
        self.grid[cell].append(idx)
        return idx


# ------------------------------------------------------------------ OSM -----

# indoor=* values drawn on a floor plan
INDOOR_KINDS = {"room", "area", "corridor", "wall"}

STREET_HIGHWAYS = {
    "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified",
    "residential", "living_street", "pedestrian",
}
PLACE_VALUES = {"city", "town", "village", "hamlet", "suburb", "quarter", "neighbourhood"}
# roads a route can run along; traffic lights are looked for on these
STOP_HIGHWAYS = {"service", "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link"}
ROUTE_HIGHWAYS = STREET_HIGHWAYS | {
    "service", "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link",
    "cycleway", "footway", "path",
}


def bearing_deg(lat1, lon1, lat2, lon2):
    """Compass bearing from point 1 to point 2."""
    dx = (lon2 - lon1) * math.cos(math.radians((lat1 + lat2) / 2))
    dy = lat2 - lat1
    if dx == 0 and dy == 0:
        return -1.0
    return (math.degrees(math.atan2(dx, dy)) + 360.0) % 360.0


def osm_address(tags):
    hn = tags.get("addr:housenumber")
    st = tags.get("addr:street")
    if not hn or not st:
        return ""
    unit = tags.get("addr:unit")
    base = f"{hn} {st}"
    return f"#{unit} {base}" if unit else base


def osm_tail(tags):
    prov = tags.get("addr:province") or tags.get("addr:state") or ""
    if prov.lower() == "alberta":
        prov = "AB"
    city = tags.get("addr:city", "")
    return A.tail_of(city, prov if len(prov) == 2 else ("AB" if city else ""),
                     A.format_postal(tags.get("addr:postcode", "")))


def read_osm(path, bbox, places, stats, wanted_streets=frozenset()):
    """Places, streets, addresses, entrance nodes, traffic lights and speed cameras from the OSM extract.

    For the streets in wanted_streets (canonical keys) every node is kept, to find where two of them cross."""
    import osmium

    street_nodes = defaultdict(dict)    # street key -> {node id: (lat, lon)}
    street_key = {}                     # way name -> canonical key
    speed_cameras = []                  # (lat, lon, direction, name)
    # Stop signs: node id -> [lat, lon, bearing, direction tag]. A sign is mapped as a node of the
    # road it stands on, a few metres before the junction.
    stop_nodes = {}
    stop_ways = {}                      # node id -> (refs, points, index) of the road the sign stands on
    stop_cells = set()                  # ~45 m cells around the signs
    near_usage = defaultdict(int)       # arms of road at a node near a sign: 3+ = a junction

    def cell(lat, lon):
        return int(lat * 2500), int(lon * 1600)

    osm_addrs = []          # (housenumber, street, city, postal, lat, lon)
    streets = defaultdict(list)
    doors = {}              # node id -> (lat, lon, kind, label)
    # Traffic lights: node id -> [lat, lon, bearing, kind, direction tag]. A light mapped at the
    # stop line of one approach carries a direction ("forward" / "backward" along its way);
    # the way pass below turns that into the compass direction of the traffic it stops.
    signals = {}
    # Indoor mapping (rooms, halls, corridors and walls of a floor): (levels, kind, name, unit, category,
    # lat, lon, points). A mall or a campus mapped floor by floor gets a plan in the app.
    indoor = []

    def tagdict(o):
        return {t.k: t.v for t in o.tags}

    def handle(tags, lat, lon):
        if not bbox.has(lat, lon):
            return
        hn = tags.get("addr:housenumber")
        if hn and tags.get("addr:street"):
            osm_addrs.append((hn, tags["addr:street"], tags.get("addr:city", ""),
                              A.format_postal(tags.get("addr:postcode", "")), lat, lon))
        pl = tags.get("place")
        name = tags.get("name")
        if pl in PLACE_VALUES and name:
            places.add(name, "area", pl, lat, lon, "osm", near_m=400)
            stats["osm_areas"] += 1
            return
        g = C.osm_group(tags)
        if not g:
            return
        grp, cat = g
        value = cat.split("=", 1)[1]
        if not name:
            name = tags.get("brand") or tags.get("operator")
            if not name:
                if value not in C.NAMELESS_OK:
                    return
                name = C.GROUPS[grp][0]
        kw = " ".join(x for x in (
            value.replace("_", " "), tags.get("brand", ""), tags.get("cuisine", "").replace(";", " ").replace("_", " "),
            tags.get("name:en", ""), tags.get("alt_name", ""), tags.get("short_name", ""),
        ) if x)
        hours = tags.get("opening_hours", "")
        level = tags.get("level")
        addr = osm_address(tags)
        floor = ""
        if level and re.fullmatch(r"-?\d+", level):
            floor = f"этаж {int(level) + 1}" if int(level) >= 0 else f"уровень {level}"
        places.add(
            name, grp, value.replace("_", " "), lat, lon, "osm", addr=addr, tail=osm_tail(tags), level=floor,
            phone=tags.get("phone") or tags.get("contact:phone", ""),
            web=tags.get("website") or tags.get("contact:website", ""),
            email=tags.get("email") or tags.get("contact:email", ""),
            hours=hours, extra_kw=kw, near_m=60,
        )
        stats["osm_pois"] += 1

    class H(osmium.SimpleHandler):
        def node(self, n):
            if not n.tags:
                return
            try:
                lat, lon = n.location.lat, n.location.lon
            except Exception:
                return
            tags = tagdict(n)
            hw = tags.get("highway")
            if hw == "speed_camera" and bbox.has(lat, lon):
                speed_cameras.append((lat, lon, K.direction_of(tags.get("direction")), clean(tags.get("name", ""), 80)))
            if hw == "stop" and bbox.has(lat, lon):
                way_dir = tags.get("direction") or ""
                stop_nodes[n.id] = [lat, lon, -1.0, way_dir if way_dir in ("forward", "backward") else ""]
            if bbox.has(lat, lon) and (hw == "traffic_signals" or (
                    hw == "crossing" and (tags.get("crossing") == "traffic_signals"
                                          or tags.get("crossing:signals") == "yes"))):
                way_dir = tags.get("traffic_signals:direction") or tags.get("direction") or ""
                signals[n.id] = [lat, lon, -1.0, "s" if hw == "traffic_signals" else "c",
                                 way_dir if way_dir in ("forward", "backward") else ""]
            kind = tags.get("entrance")
            if kind in E.KEEP and tags.get("access") not in ("private", "no") and bbox.has(lat, lon):
                doors[n.id] = (lat, lon, "main" if kind == "main" else "door",
                               clean(tags.get("name") or tags.get("ref") or "", 40))
            handle(tags, lat, lon)

        def way(self, w):
            if not w.tags:
                return
            tags = tagdict(w)
            pts = []
            refs = []
            for nd in w.nodes:
                try:
                    if nd.location.valid():
                        pts.append((nd.location.lat, nd.location.lon))
                        refs.append(nd.ref)
                except Exception:
                    continue
            if not pts:
                return
            ind = tags.get("indoor")
            if ind and len(pts) >= 2 and len(indoor) < 60000:
                # a floor of a building with no level of its own is its ground floor
                lvl = (tags.get("level") or tags.get("repeat_on") or "0").strip()
                closed = len(refs) >= 4 and refs[0] == refs[-1]
                kind = ind if ind in INDOOR_KINDS else ("room" if closed and ind == "yes" else "")
                ring = pts[:-1] if closed else pts
                clat = sum(q[0] for q in ring) / len(ring)
                clon = sum(q[1] for q in ring) / len(ring)
                if kind and (closed or kind == "wall") and bbox.has(clat, clon):
                    indoor.append((
                        clean(lvl, 20), kind, clean(tags.get("name", ""), 80),
                        clean(tags.get("ref") or tags.get("addr:unit") or "", 20),
                        clean(tags.get("shop") or tags.get("amenity") or tags.get("room") or "", 30),
                        clat, clon, pts,
                    ))
            hw = tags.get("highway")
            name = tags.get("name")
            if hw and name and wanted_streets:
                key = street_key.get(name)
                if key is None:
                    key = street_key[name] = A.canon_street(name, expand=False)[1]
                if key in wanted_streets:
                    nodes = street_nodes[key]
                    for ref, pt in zip(refs, pts):
                        nodes[ref] = pt
            if (hw in STREET_HIGHWAYS or hw in STOP_HIGHWAYS) and len(pts) > 1 and stop_nodes:
                if not stop_cells:
                    for v in stop_nodes.values():
                        cy, cx = cell(v[0], v[1])
                        stop_cells.update((cy + dy, cx + dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1))
                for i, ref in enumerate(refs):
                    if cell(*pts[i]) in stop_cells:
                        near_usage[ref] += 1 if i in (0, len(refs) - 1) else 2
                        if ref in stop_nodes and ref not in stop_ways:
                            stop_ways[ref] = (refs, pts, i)
            if hw in ROUTE_HIGHWAYS and len(pts) > 1:
                for i, ref in enumerate(refs):
                    sg = signals.get(ref)
                    if sg is None:
                        continue
                    sg.append(True)             # sits on a road
                    if sg[4] and sg[2] < 0:
                        a, b = pts[max(0, i - 1)], pts[min(len(pts) - 1, i + 1)]
                        along = bearing_deg(a[0], a[1], b[0], b[1])
                        if along >= 0:
                            sg[2] = along if sg[4] == "forward" else (along + 180.0) % 360.0
            if hw in STREET_HIGHWAYS and name:
                streets[name].extend(pts[:: max(1, len(pts) // 8)])
                return
            if hw:
                return
            lat = sum(p[0] for p in pts) / len(pts)
            lon = sum(p[1] for p in pts) / len(pts)
            handle(tags, lat, lon)

    h = H()
    try:
        h.apply_file(str(path), locations=True, filters=[osmium.filter.EmptyTagFilter()])
    except (TypeError, AttributeError):
        h.apply_file(str(path), locations=True)

    for name, pts in streets.items():
        inside = [p for p in pts if bbox.has(*p)]
        if not inside:
            continue
        clat = sum(p[0] for p in inside) / len(inside)
        clon = sum(p[1] for p in inside) / len(inside)
        lat, lon = min(inside, key=lambda p: (p[0] - clat) ** 2 + (p[1] - clon) ** 2)
        places.add(name, "street", "", lat, lon, "osm", dedupe=False,
                   extra_kw=A.index_text(name))
        stats["osm_streets"] += 1
    lights = [(v[0], v[1], round(v[2], 1), v[3]) for v in signals.values() if len(v) > 5]
    stats["signals"] = len(lights)
    stats["signals_one_direction"] = sum(1 for v in lights if v[2] >= 0)
    stats["signals_pedestrian_crossings"] = sum(1 for v in lights if v[3] == "c")
    # Which way does a stop sign face? Its direction tag says; without one, towards the nearest
    # junction along its road (the sign stands just before the crossing it guards).
    for ref, (refs, pts, i) in stop_ways.items():
        st = stop_nodes[ref]
        a, b = pts[max(0, i - 1)], pts[min(len(pts) - 1, i + 1)]
        along = bearing_deg(a[0], a[1], b[0], b[1])
        if along < 0:
            continue
        way_dir = st[3]
        if not way_dir:
            def reach(step):
                d, j = 0.0, i
                while 0 <= j + step < len(pts):
                    d += dist_m(pts[j][0], pts[j][1], pts[j + step][0], pts[j + step][1])
                    j += step
                    if near_usage.get(refs[j], 0) >= 3:
                        return d
                    if d > 60.0:
                        break
                return None
            ahead, behind = reach(1), reach(-1)
            if ahead is None and behind is None:
                way_dir = "backward" if i * 2 < len(pts) - 1 else "forward"
                stats["stops_direction_by_road_end"] += 1
            else:
                way_dir = "forward" if behind is None or (ahead is not None and ahead <= behind) else "backward"
            stats["stops_direction_guessed"] += 1
        st[2] = along if way_dir == "forward" else (along + 180.0) % 360.0
    stops = [(v[0], v[1], round(v[2], 1)) for v in stop_nodes.values() if v[2] >= 0]
    stats["stops"] = len(stops)
    stats["indoor_parts"] = len(indoor)
    stats["indoor_by_kind"] = dict(Counter(i[1] for i in indoor))
    return (osm_addrs, {name: len(pts) for name, pts in streets.items()}, doors, lights, stops, street_nodes,
            speed_cameras, indoor)


# ------------------------------------------------------------- Overture -----

def _as_obj(v):
    if isinstance(v, str):
        try:
            return json.loads(v)
        except ValueError:
            return None
    return v


def read_overture(path, bbox, places, stats, min_conf=0.55):
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.strip().lstrip("\x1e")
            if not line or line in ("[", "]") or line.startswith('{"type":"FeatureCollection"') or line.startswith('{"type": "FeatureCollection"'):
                continue
            line = line.rstrip(",")
            try:
                f = json.loads(line)
            except ValueError:
                stats["overture_bad_lines"] += 1
                continue
            p = f.get("properties") or {}
            geom = f.get("geometry") or {}
            if geom.get("type") != "Point":
                continue
            lon, lat = geom["coordinates"][:2]
            if not bbox.has(lat, lon):
                continue
            conf = p.get("confidence")
            if isinstance(conf, (int, float)) and conf < min_conf:
                stats["overture_low_conf"] += 1
                continue
            status = (p.get("operating_status") or "").lower()
            if "closed" in status and "temporar" not in status:
                stats["overture_closed"] += 1
                continue
            names = _as_obj(p.get("names")) or {}
            name = names.get("primary") if isinstance(names, dict) else None
            if not name:
                continue
            cat = p.get("basic_category")
            tax = _as_obj(p.get("taxonomy"))
            if not cat and isinstance(tax, dict):
                cat = tax.get("primary")
            cats = _as_obj(p.get("categories"))
            if not cat and isinstance(cats, dict):
                cat = cats.get("primary")
            cat_text = (cat or "").replace("_", " ")
            hier = ""
            if isinstance(tax, dict) and isinstance(tax.get("hierarchy"), list):
                hier = " ".join(str(x).replace("_", " ") for x in tax["hierarchy"])
            grp = C.overture_group(cat or "")
            if grp == "other" and hier:
                grp = C.overture_group(hier)
            # Overture files many small clinics under "hospital"
            if grp == "hospital" and "hospital" not in name.lower():
                grp = "health"
            addrs = _as_obj(p.get("addresses")) or []
            addr = tail = ""
            if isinstance(addrs, list) and addrs and isinstance(addrs[0], dict):
                addr = addrs[0].get("freeform") or ""
                region = (addrs[0].get("region") or "").upper().replace("CA-", "")
                tail = A.tail_of(addrs[0].get("locality") or "", region if len(region) == 2 else "",
                                 A.format_postal(addrs[0].get("postcode") or ""))
            phones = _as_obj(p.get("phones")) or []
            webs = _as_obj(p.get("websites")) or []
            emails = _as_obj(p.get("emails")) or []
            brand = _as_obj(p.get("brand")) or {}
            brand_name = ""
            if isinstance(brand, dict):
                bn = _as_obj(brand.get("names")) or {}
                if isinstance(bn, dict):
                    brand_name = bn.get("primary") or ""
            places.add(
                name, grp, cat_text, lat, lon, "overture", addr=addr, tail=tail,
                phone=phones[0] if isinstance(phones, list) and phones else "",
                web=webs[0] if isinstance(webs, list) and webs else "",
                email=emails[0] if isinstance(emails, list) and emails and isinstance(emails[0], str) else "",
                extra_kw=" ".join(x for x in (cat_text, brand_name) if x),
            )
            stats["overture_places"] += 1


# -------------------------------------------------------- City licences -----

INACTIVE_STATUS = ("close", "cancel", "revok", "suspend", "refus", "expired", "move", "withdraw")


def licence_label(types):
    first = clean(types.split(",")[0], 80)
    return first.capitalize() if first.isupper() else first


def read_licences(path, bbox, places, stats):
    with open(path, encoding="utf-8-sig", newline="") as fh:
        rd = csv.reader(fh)
        header = next(rd)
        i_name = find_col(header, "tradename", "trade name", contains=("trade",))
        i_addr = find_col(header, "address", contains=("address",))
        i_type = find_col(header, "licencetypes", "licence types", contains=("licencetype", "licence type", "license type"))
        i_home = find_col(header, "homeoccind", contains=("homeocc", "home occ"))
        i_stat = find_col(header, "jobstatusdesc", contains=("status",))
        i_lat = find_col(header, "latitude", "lat")
        i_lon = find_col(header, "longitude", "lon", "long")
        i_point = find_col(header, "point", "location", "the_geom", contains=("point", "geom", "location"))
        stats["licence_columns"] = header
        if i_name is None:
            log("licences: no trade-name column, skipping; header =", header)
            return
        home_values = defaultdict(int)
        stats["licence_home_values"] = home_values
        for row in rd:
            stats["licence_rows"] += 1
            home_values[cell(row, i_home)[:12]] += 1
            if cell(row, i_home).upper() in ("Y", "YES", "TRUE"):
                stats["licence_home_skipped"] += 1
                continue
            st = cell(row, i_stat).lower()
            if st and any(x in st for x in INACTIVE_STATUS):
                stats["licence_inactive"] += 1
                continue
            ll = row_latlon(row, i_lat, i_lon, i_point, bbox)
            if not ll:
                stats["licence_no_location"] += 1
                continue
            types = cell(row, i_type)
            name = cell(row, i_name).rstrip("*").strip()
            if not name:
                continue
            places.add(
                name.title() if name.isupper() else name,
                C.licence_group(types), licence_label(types), ll[0], ll[1], "city",
                addr=cell(row, i_addr), tail="Calgary, AB", extra_kw=clean(types, 160), near_m=180,
            )
            stats["licence_places"] += 1


# ------------------------------------------------------- City addresses -----

def read_addresses(path, bbox, book, stats):
    """City of Calgary parcel addresses; only those the register does not have are added."""
    seen = set()
    with open(path, encoding="utf-8-sig", newline="") as fh:
        rd = csv.reader(fh)
        header = next(rd)
        i_addr = find_col(header, "address", contains=("address",))
        i_lat = find_col(header, "latitude", "lat")
        i_lon = find_col(header, "longitude", "lon", "long")
        i_point = find_col(header, "location", "point", "the_geom", contains=("point", "geom", "location"))
        stats["address_columns"] = header
        if i_addr is None:
            log("addresses: no address column, skipping; header =", header)
            return
        for row in rd:
            stats["address_rows"] += 1
            raw = cell(row, i_addr)
            if not raw:
                continue
            ll = row_latlon(row, i_lat, i_lon, i_point, bbox)
            if not ll:
                stats["address_no_location"] += 1
                continue
            p = A.parse_address(raw)
            if not p:
                stats["address_unparsed"] += 1
                if stats["address_unparsed"] <= 12:
                    stats["address_unparsed_examples"] = (stats.get("address_unparsed_examples") or []) + [raw]
                continue
            key = (p["num"], p["key"], round(ll[0], 4), round(ll[1], 4))
            if key in seen:
                continue
            seen.add(key)
            stats["city_addresses"] += 1
            if book.add_unless_known(p["num"], p["street"], p["key"], "Calgary", "AB", "", ll[0], ll[1], "city"):
                stats["city_addresses_added"] += 1


def merge_osm_addresses(book, osm_addrs, stats):
    """Addresses mapped in OSM that neither the register nor the city file has."""
    for hn, street, city, postal, lat, lon in osm_addrs:
        # the house number tag sometimes carries the unit as well: "#10-12030", "#1, 4216"
        p = A.parse_address(f"{hn.strip()} {street}")
        if not p:
            stats["osm_addresses_unparsed"] += 1
            continue
        num, label, key = p["num"], p["street"], p["key"]
        if book.add_unless_known(num, label, key, city, "AB" if city else "", postal, lat, lon, "osm"):
            stats["osm_addresses_added"] += 1


def complete_place_addresses(places, book, stats):
    """Every place address in the full form: '620 McKenzie Towne Drive SE #110, Calgary, AB T2Z 1A1'."""
    for it in places.items:
        raw = it["addr"]
        if not raw:
            if it["level"]:
                it["addr"] = it["level"]
            continue
        stats["poi_with_address"] += 1
        mun, prov, postal = A.split_tail(it["tail"])
        p = A.parse_address(raw)
        if p:
            street, key = book.street_label(p["street"], p["key"]), p["key"]
            hit = book.find(p["num"], key, it["lat"], it["lon"], 800.0)
            if hit is None:
                # A wrong quadrant or a misspelt street in the source: the register's address with
                # this number right here settles it when the street or the postal code agrees.
                near = book.near_same_number(p["num"], it["lat"], it["lon"], 120.0)
                if near is not None and (A.street_base(near[2]) == A.street_base(key)
                                         or (postal and near[5] == postal)):
                    hit, street = near, near[1]
                    stats["poi_address_corrected"] += 1
            line = f'{p["num"]} {street}'
            if p["unit"]:
                line += f' #{p["unit"]}'
            if hit is not None:
                stats["poi_address_matched"] += 1
                # the register knows the town and the code; the source's own code only fills a gap
                mun, prov, postal = hit[3] or mun, hit[4] or prov, hit[5] or postal
        else:
            line = raw if not raw.isupper() else raw.title()
        if not mun:
            mun, prov2 = book.nearest_mun(it["lat"], it["lon"])
            prov = prov or prov2
        if mun and mun.lower() in line.lower():
            mun = ""                    # the free text already names the town
        tail = A.tail_of(mun, prov or ("AB" if mun else ""), postal)
        if A.format_postal(tail):
            stats["poi_with_postal"] += 1
        full = ", ".join(x for x in (line, tail) if x)
        if it["level"]:
            full += " · " + it["level"]
        it["addr"] = clean(full, 200)


def attach_entrances(places, buildings, stats):
    if not buildings.rings:
        return
    for it in places.items:
        if it["grp"] in C.SEARCH_ONLY:
            continue
        it["bld"] = buildings.building_at(it["lat"], it["lon"])
        if it["bld"]:
            stats["poi_with_entrance"] += 1


# -------------------------------------------------------------- output ------

# Kinds of building that say nothing worth showing ("yes"), or that the app tells by itself (a house
# by its size and shape): such a building is kept only when it has a name or a number of floors.
PLAIN_BUILDINGS = frozenset((
    "yes", "house", "detached", "residential", "semidetached_house", "bungalow", "garage", "garages",
    "shed", "roof", "carport", "hut", "cabin", "static_caravan", "outbuilding",
))


def inner_point(pts):
    """A point inside the ring [(lat, lon), ...]: its middle, or the middle of its widest stretch there."""
    n = len(pts)
    lat = sum(q[0] for q in pts) / n
    lon = sum(q[1] for q in pts) / n
    xs = []
    for i in range(n):
        a, b = pts[i], pts[(i + 1) % n]
        if (a[0] > lat) != (b[0] > lat):
            xs.append(a[1] + (lat - a[0]) / (b[0] - a[0]) * (b[1] - a[1]))
    xs.sort()
    best = None
    for i in range(0, len(xs) - 1, 2):
        if xs[i] <= lon <= xs[i + 1]:
            return lat, lon
        if best is None or xs[i + 1] - xs[i] > best[1] - best[0]:
            best = (xs[i], xs[i + 1])
    return (lat, (best[0] + best[1]) / 2) if best else (lat, lon)


def read_building_info(path, bbox, stats):
    """What a building is: [(lat, lon, kind, name, floors)] for the buildings that have a name, a
    telling kind (apartments, retail, school...) or a number of floors. The point lies inside the
    building; the app finds the building a tap fell on by it."""
    import osmium

    out = []

    class H(osmium.SimpleHandler):
        def area(self, a):
            kind = a.tags.get("building")
            if not kind:
                return
            name = clean(a.tags.get("name") or "", 80)
            floors = 0
            m = re.match(r"\s*(\d{1,3})", a.tags.get("building:levels") or "")
            if m:
                floors = int(m.group(1))
            if not name and kind in PLAIN_BUILDINGS and floors < 3:
                return
            try:
                for outer in a.outer_rings():
                    pts = [(n.location.lat, n.location.lon) for n in outer]
                    if len(pts) < 4:
                        continue
                    lat, lon = inner_point(pts[:-1] if pts[0] == pts[-1] else pts)
                    if bbox.has(lat, lon):
                        out.append((lat, lon, clean(kind, 30), name, floors))
            except Exception:
                return

    H().apply_file(str(path), locations=True)
    stats["buildings_described"] = len(out)
    stats["buildings_named"] = sum(1 for b in out if b[3])
    kinds = defaultdict(int)
    for b in out:
        kinds[b[2]] += 1
    stats["buildings_by_kind"] = dict(sorted(kinds.items(), key=lambda kv: -kv[1])[:25])
    return out


def read_trees(path, bbox, stats):
    """The city's inventory of public trees: (lat, lon, kind). Stumps and empty planting sites are left out."""
    out = []
    if not path or not os.path.exists(path):
        return out
    kinds = defaultdict(int)
    with open(path, encoding="utf-8", newline="") as fh:
        for r in csv.DictReader(fh):
            kind = (r.get("asset_type") or "").strip().upper()
            kinds[kind] += 1
            if "TREE" not in kind:
                continue
            m = re.search(r"\(\s*(-?[\d.]+)\s+(-?[\d.]+)\s*\)", r.get("point") or "")
            if not m:
                continue
            lon, lat = float(m.group(1)), float(m.group(2))
            if not bbox.has(lat, lon):
                continue
            size = {"SMALL": 0, "MEDIUM": 1, "LARGE": 2}.get((r.get("mature_size") or "").strip().upper(), 1)
            conifer = "CONIF" in (r.get("asset_subtype") or "").upper() or "EVERGREEN" in (r.get("asset_subtype") or "").upper()
            out.append((lat, lon, size + (3 if conifer else 0)))
    stats["trees"] = len(out)
    stats["tree_records_by_type"] = dict(kinds)
    return out


def write_db(out, places, addresses, buildings, lights, stops, cams, bbox, version, stats, trees=(), indoor=(),
             described=()):
    if os.path.exists(out):
        os.remove(out)
    db = sqlite3.connect(out)
    db.executescript("""
        PRAGMA journal_mode=OFF;
        PRAGMA synchronous=OFF;
        PRAGMA page_size=4096;
        CREATE TABLE android_metadata (locale TEXT);
        INSERT INTO android_metadata VALUES ('en_US');
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE grp (id TEXT PRIMARY KEY, label TEXT, color TEXT, rank INTEGER, map INTEGER);
        CREATE TABLE poi (
            id INTEGER PRIMARY KEY, name TEXT NOT NULL, grp TEXT NOT NULL, cat TEXT,
            addr TEXT, phone TEXT, web TEXT, hours TEXT,
            lat REAL NOT NULL, lon REAL NOT NULL, rank INTEGER NOT NULL, src TEXT,
            bld INTEGER NOT NULL DEFAULT 0, email TEXT NOT NULL DEFAULT '');
        CREATE VIRTUAL TABLE poi_fts USING fts4(name, kw, content="", tokenize=unicode61 "remove_diacritics=1");
        CREATE TABLE addr (id INTEGER PRIMARY KEY, label TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL,
                           tail TEXT NOT NULL DEFAULT '');
        CREATE TABLE entr (id INTEGER PRIMARY KEY, bld INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL,
                           kind TEXT NOT NULL, brg REAL NOT NULL, label TEXT NOT NULL DEFAULT '');
        CREATE TABLE sig (id INTEGER PRIMARY KEY, lat REAL NOT NULL, lon REAL NOT NULL,
                          brg REAL NOT NULL, kind TEXT NOT NULL);
        CREATE TABLE stop (id INTEGER PRIMARY KEY, lat REAL NOT NULL, lon REAL NOT NULL, brg REAL NOT NULL);
        CREATE TABLE tree (lat INTEGER NOT NULL, lon INTEGER NOT NULL, k INTEGER NOT NULL);
        CREATE TABLE cam (id INTEGER PRIMARY KEY, lat REAL NOT NULL, lon REAL NOT NULL, kind TEXT NOT NULL,
                          dir REAL NOT NULL, name TEXT NOT NULL, src TEXT NOT NULL);
        CREATE VIRTUAL TABLE addr_fts USING fts4(label, content="", tokenize=unicode61 "remove_diacritics=1");
        CREATE TABLE indoor (id INTEGER PRIMARY KEY, lvl TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL,
                             ref TEXT NOT NULL, cat TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL,
                             geom TEXT NOT NULL);
    """)
    for gid, (label, color, rank, _kw) in C.GROUPS.items():
        db.execute("INSERT INTO grp VALUES (?,?,?,?,?)",
                   (gid, label, color, rank, 0 if gid in C.SEARCH_ONLY else 1))

    by_group = defaultdict(int)
    rows, fts = [], []
    for i, it in enumerate(places.items, start=1):
        label, _color, base, gkw = C.GROUPS[it["grp"]]
        rank = base
        if it["grp"] not in C.SEARCH_ONLY:
            rich = sum(1 for f in ("phone", "web", "hours") if it[f])
            rank += 1 if rich >= 2 else 0
            if it["src"] == "city":          # licence register only: least certain location/name
                rank = max(1, rank - 2)
        rows.append((i, it["name"], it["grp"], it["cat"], it["addr"], it["phone"], it["web"],
                     it["hours"], round(it["lat"], 6), round(it["lon"], 6), rank, it["src"], it["bld"], it["email"]))
        if it["email"]:
            stats["places_with_email"] += 1
        fts.append((i, it["name"], " ".join(x for x in (
            label, gkw, it["kw"], A.index_text(it["addr"], it["addr"])) if x)))
        by_group[it["grp"]] += 1
    db.executemany("INSERT INTO poi VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", rows)
    db.executemany("INSERT INTO poi_fts(docid, name, kw) VALUES (?,?,?)", fts)
    db.execute("CREATE INDEX poi_lat ON poi(lat)")

    db.executemany("INSERT INTO addr VALUES (?,?,?,?,?)",
                   ((i, a[0], round(a[2], 6), round(a[3], 6), a[1]) for i, a in enumerate(addresses, start=1)))
    db.executemany("INSERT INTO addr_fts(docid, label) VALUES (?,?)",
                   ((i, A.index_text(a[0], a[1])) for i, a in enumerate(addresses, start=1)))
    db.executemany("INSERT INTO entr VALUES (?,?,?,?,?,?,?)",
                   ((i, e[0], round(e[1], 6), round(e[2], 6), e[3], e[4], e[5])
                    for i, e in enumerate(buildings.entrances, start=1)))
    db.execute("CREATE INDEX entr_bld ON entr(bld)")
    db.executemany("INSERT INTO sig VALUES (?,?,?,?,?)",
                   ((i, round(g[0], 6), round(g[1], 6), g[2], g[3]) for i, g in enumerate(lights, start=1)))
    db.execute("CREATE INDEX sig_lat ON sig(lat)")
    db.executemany("INSERT INTO stop VALUES (?,?,?,?)",
                   ((i, round(g[0], 6), round(g[1], 6), g[2]) for i, g in enumerate(stops, start=1)))
    db.execute("CREATE INDEX stop_lat ON stop(lat)")
    db.executemany("INSERT INTO tree VALUES (?,?,?)",
                   ((round(t[0] * 1e6), round(t[1] * 1e6), t[2]) for t in sorted(trees)))
    db.execute("CREATE INDEX tree_lat ON tree(lat)")
    db.executemany("INSERT INTO cam VALUES (?,?,?,?,?,?,?)",
                   ((i, round(c[0], 6), round(c[1], 6), c[2], c[3], c[4], c[5]) for i, c in enumerate(cams, start=1)))
    db.execute("CREATE INDEX addr_lat ON addr(lat)")      # "what is at this point" for a long press on the map
    # the floors of a building: its points as "lon lat,lon lat,..."
    db.executemany("INSERT INTO indoor VALUES (?,?,?,?,?,?,?,?,?)", (
        (i, f[0], f[1], f[2], f[3], f[4], round(f[5], 6), round(f[6], 6),
         ",".join(f"{q[1]:.6f} {q[0]:.6f}" for q in f[7]))
        for i, f in enumerate(indoor, start=1)))
    db.execute("CREATE INDEX indoor_lat ON indoor(lat)")
    # what a building is: a point inside it, its kind, name and floors (0 = not known)
    db.execute("CREATE TABLE bldg (id INTEGER PRIMARY KEY, lat REAL NOT NULL, lon REAL NOT NULL, "
               "kind TEXT NOT NULL, name TEXT NOT NULL, floors INTEGER NOT NULL)")
    db.executemany("INSERT INTO bldg VALUES (?,?,?,?,?,?)", (
        (i, round(b[0], 6), round(b[1], 6), b[2], b[3], b[4]) for i, b in enumerate(described, start=1)))
    db.execute("CREATE INDEX bldg_lat ON bldg(lat)")

    meta = {
        "version": version,
        "schema": "2",
        "built_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "bbox": f"{bbox.w},{bbox.s},{bbox.e},{bbox.n}",
        "poi_count": str(len(rows)),
        "addr_count": str(len(addresses)),
    }
    db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    db.commit()
    db.execute("INSERT INTO poi_fts(poi_fts) VALUES ('optimize')")
    db.execute("INSERT INTO addr_fts(addr_fts) VALUES ('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    stats["poi_total"] = len(rows)
    stats["poi_merged_duplicates"] = places.merged
    stats["addr_total"] = len(addresses)
    stats["addr_with_postal"] = sum(1 for a in addresses if A.format_postal(a[1]))
    stats["poi_by_group"] = dict(sorted(by_group.items(), key=lambda kv: -kv[1]))
    stats["db_bytes"] = os.path.getsize(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--register", help="CSV written by fetch_nar.py")
    ap.add_argument("--addresses")
    ap.add_argument("--licences")
    ap.add_argument("--overture")
    ap.add_argument("--cameras", help="curated list of intersection cameras (pipeline/data/isc_calgary.csv)")
    ap.add_argument("--trees", help="the city's public trees: csv with asset_type, asset_subtype, mature_size, point")
    ap.add_argument("--bbox", required=True, help="west,south,east,north")
    ap.add_argument("--out", required=True)
    ap.add_argument("--stats")
    ap.add_argument("--version", default=time.strftime("%Y-%m-%d"))
    ap.add_argument("--min-places", type=int, default=2000,
                    help="fail when fewer places than this were produced (sanity floor)")
    a = ap.parse_args()

    bbox = BBox(a.bbox)
    stats = defaultdict(int)
    places = Places()

    log("reading OSM", a.pbf)
    sites = K.read_sites(a.cameras) if a.cameras and os.path.exists(a.cameras) else []
    osm_addrs, street_names, doors, lights, stops, street_nodes, speed_cameras, indoor = read_osm(
        a.pbf, bbox, places, stats, K.wanted_keys(sites))
    log(f"Indoor mapping: {stats['indoor_parts']} parts of floors {stats['indoor_by_kind']}")
    cams = K.add_mapped(K.locate(sites, street_nodes, stats), speed_cameras, stats)
    stats["cameras"] = len(cams)
    log(f"Enforcement cameras: {stats['cameras_located']} of {stats['cameras_police_list']} listed sites located, "
        f"{stats['cameras_from_osm']} more from OSM; not located: {stats.get('cameras_not_located') or 'none'}")
    stats["osm_addresses"] = len(osm_addrs)
    log(f"OSM: {stats['osm_pois']} places, {stats['osm_streets']} streets, "
        f"{stats['osm_areas']} areas, {len(osm_addrs)} addresses, {len(doors)} entrance nodes, "
        f"{len(lights)} traffic lights ({stats['signals_one_direction']} for one direction of travel), "
        f"{len(stops)} stop signs ({stats['stops_direction_guessed']} without a direction tag)")
    book = A.AddressBook()
    # Addresses are spelled like the street labels on the map; when the map itself has two
    # spellings ("Macleod" / "MacLeod"), the one used on most of the street wins.
    for name, _n in sorted(street_names.items(), key=lambda kv: -kv[1]):
        book.learn_street(*A.canon_street(name, expand=False))

    def optional(label, path, fn):
        if not path or not os.path.exists(path) or os.path.getsize(path) == 0:
            log(f"{label}: no input file, skipped")
            stats["missing_sources"] = (stats.get("missing_sources") or []) + [label]
            return None
        try:
            return fn(path)
        except Exception as e:  # one broken source must not sink the whole build
            log(f"{label}: FAILED: {e!r}")
            stats["failed_sources"] = (stats.get("failed_sources") or []) + [f"{label}: {e!r}"]
            return None

    optional("overture", a.overture, lambda p: read_overture(p, bbox, places, stats))
    log(f"Overture: {stats['overture_places']} places read")
    optional("licences", a.licences, lambda p: read_licences(p, bbox, places, stats))
    log(f"City licences: {stats['licence_places']} places read")

    optional("register", a.register, lambda p: A.read_register(p, bbox, book, stats))
    optional("addresses", a.addresses, lambda p: read_addresses(p, bbox, book, stats))
    merge_osm_addresses(book, osm_addrs, stats)
    log(f"Addresses: {stats['nar_addresses']} from the register ({stats['nar_with_postal']} with a postal code), "
        f"{stats['city_addresses_added']} more from the city, {stats['osm_addresses_added']} more from OSM")
    complete_place_addresses(places, book, stats)
    log(f"Places: {stats['poi_with_address']} with an address, {stats['poi_with_postal']} with a postal code")

    try:
        buildings = E.read_buildings(a.pbf, doors, stats) if doors else E.Buildings()
    except Exception as e:              # entrances are an extra; never lose the pack over them
        log(f"entrances: FAILED: {e!r}")
        stats["failed_sources"] = (stats.get("failed_sources") or []) + [f"entrances: {e!r}"]
        buildings = E.Buildings()
    attach_entrances(places, buildings, stats)
    log(f"Entrances: {stats['entrances']} doors on {stats['entrance_buildings']} buildings, "
        f"{stats['poi_with_entrance']} places inside them")

    try:
        described = read_building_info(a.pbf, bbox, stats)
    except Exception as e:              # an extra as well
        log(f"building names: FAILED: {e!r}")
        stats["failed_sources"] = (stats.get("failed_sources") or []) + [f"building names: {e!r}"]
        described = []
    log(f"Buildings with a name, a telling kind or floors: {len(described)} "
        f"({stats.get('buildings_named', 0)} named); kinds: {stats.get('buildings_by_kind')}")

    trees = read_trees(a.trees, bbox, stats)
    log(f"Public trees: {len(trees)}; records by type: {stats.get('tree_records_by_type')}")
    write_db(a.out, places, book.rows(), buildings, lights, stops, cams, bbox, a.version, stats, trees, indoor,
             described)
    log(f"wrote {a.out}: {stats['poi_total']} places, {stats['addr_total']} addresses, "
        f"{stats['db_bytes'] / 1e6:.1f} MB")
    if a.stats:
        with open(a.stats, "w", encoding="utf-8") as fh:
            json.dump(stats, fh, ensure_ascii=False, indent=1)
    if stats["poi_total"] < a.min_places:
        log(f"ERROR: only {stats['poi_total']} places (< {a.min_places}) — refusing to publish")
        sys.exit(2)


if __name__ == "__main__":
    main()
