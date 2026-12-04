#!/usr/bin/env python3
"""Build the offline search database (SQLite + FTS4) for the Point B app.

Inputs (every one except the OSM extract is optional — a missing source is
reported in the stats and the build carries on):

  --pbf        OSM extract clipped to the city (.osm.pbf or .osm)
  --addresses  City of Calgary "Parcel Address" CSV export
  --licences   City of Calgary "Business Licences" CSV export
  --overture   Overture Maps places as GeoJSONSeq (overturemaps download)

Output: a SQLite file with

  poi(id, name, grp, cat, addr, phone, web, hours, lat, lon, rank, src)
  poi_fts(name, kw)      contentless FTS4, docid = poi.id
  addr(id, label, lat, lon)
  addr_fts(label)        contentless FTS4, docid = addr.id
  grp(id, label, color, rank, map)
  meta(key, value)

FTS4 (not FTS5) on purpose: it is compiled into SQLite on every Android version.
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
from collections import defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import categories as C  # noqa: E402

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


def clean_phone(p):
    p = clean(p, 60)
    if not p:
        return ""
    return p.split(";")[0].strip()


# Calgary street-type codes and the words people actually type.
STREET_TYPES = {
    "AV": "avenue", "ST": "street", "TR": "trail", "DR": "drive", "RD": "road",
    "BV": "boulevard", "CR": "crescent", "CL": "close", "CO": "court", "PL": "place",
    "WY": "way", "GR": "green", "GA": "gate", "BA": "bay", "CI": "circle",
    "CM": "common", "HT": "heights", "HL": "hill", "LD": "landing", "LN": "lane",
    "LI": "link", "MR": "manor", "ME": "mews", "MT": "mount", "PA": "park",
    "PR": "parade", "PS": "passage", "PH": "path", "PT": "point", "RI": "rise",
    "RO": "row", "SQ": "square", "TC": "terrace", "VW": "view", "VI": "villas",
    "WK": "walk", "GV": "grove", "GD": "gardens", "CV": "cove", "PZ": "plaza",
    "HI": "highway", "AL": "alley", "CA": "cape", "CE": "centre", "PY": "parkway",
    "GN": "garden", "IS": "island", "HE": "heath", "LK": "lookout", "CT": "court",
    "MZ": "maze", "RN": "run", "BG": "burg", "KY": "key", "CH": "chase",
}
WORD_TO_CODE = {v: k.lower() for k, v in STREET_TYPES.items()}
WORD_TO_CODE.update({"avenue": "av", "ave": "av", "blvd": "bv", "cres": "cr", "crt": "co"})
QUADS = {"NW", "NE", "SW", "SE", "N", "S", "E", "W"}


def pretty_address(raw):
    """'123 MACLEOD TR SE' -> '123 Macleod Tr SE' (quadrant stays upper case)."""
    out = []
    for tok in raw.split():
        if tok.upper().rstrip(",.;") in QUADS:
            out.append(tok.upper())
        elif tok[:1].isdigit() or tok.startswith("#"):
            out.append(tok.upper() if len(tok) <= 6 else tok)
        else:
            out.append(tok.capitalize())
    return " ".join(out)


def address_index_text(label):
    """Text put into the FTS index: the label plus spelled-out / abbreviated street types."""
    toks = label.split()
    extra = []
    for tok in toks:
        up = tok.upper()
        low = tok.lower()
        if up in STREET_TYPES:
            extra.append(STREET_TYPES[up])
        if low in WORD_TO_CODE:
            extra.append(WORD_TO_CODE[low])
    return (label + " " + " ".join(extra)).strip()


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
            extra_kw="", near_m=150.0, dedupe=True):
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
                        same = key.startswith(k2) or k2.startswith(key)
                    if not same:
                        continue
                    # merge: keep the first (more trusted) record, fill the gaps
                    for f, v in (("addr", addr), ("phone", phone), ("web", web), ("hours", hours)):
                        if v and not it[f]:
                            it[f] = v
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
        })
        idx = len(self.items) - 1
        self.grid[cell].append(idx)
        return idx


# ------------------------------------------------------------------ OSM -----

STREET_HIGHWAYS = {
    "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified",
    "residential", "living_street", "pedestrian",
}
PLACE_VALUES = {"city", "town", "village", "hamlet", "suburb", "quarter", "neighbourhood"}


def osm_address(tags):
    hn = tags.get("addr:housenumber")
    st = tags.get("addr:street")
    if not hn or not st:
        return ""
    unit = tags.get("addr:unit")
    base = f"{hn} {st}"
    return f"#{unit} {base}" if unit else base


def read_osm(path, bbox, places, stats):
    import osmium

    osm_addrs = []          # (label, lat, lon, housenumber)
    streets = defaultdict(list)

    def tagdict(o):
        return {t.k: t.v for t in o.tags}

    def handle(tags, lat, lon):
        if not bbox.has(lat, lon):
            return
        hn = tags.get("addr:housenumber")
        if hn and tags.get("addr:street"):
            osm_addrs.append((osm_address(tags), lat, lon, hn))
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
        if level and addr and re.fullmatch(r"-?\d+", level):
            addr += f" · этаж {int(level) + 1}" if int(level) >= 0 else f" · уровень {level}"
        places.add(
            name, grp, value.replace("_", " "), lat, lon, "osm", addr=addr,
            phone=tags.get("phone") or tags.get("contact:phone", ""),
            web=tags.get("website") or tags.get("contact:website", ""),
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
            handle(tagdict(n), lat, lon)

        def way(self, w):
            if not w.tags:
                return
            tags = tagdict(w)
            pts = []
            for nd in w.nodes:
                try:
                    if nd.location.valid():
                        pts.append((nd.location.lat, nd.location.lon))
                except Exception:
                    continue
            if not pts:
                return
            hw = tags.get("highway")
            name = tags.get("name")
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
                   extra_kw=address_index_text(name))
        stats["osm_streets"] += 1
    return osm_addrs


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
            addr = ""
            if isinstance(addrs, list) and addrs and isinstance(addrs[0], dict):
                addr = addrs[0].get("freeform") or ""
            phones = _as_obj(p.get("phones")) or []
            webs = _as_obj(p.get("websites")) or []
            brand = _as_obj(p.get("brand")) or {}
            brand_name = ""
            if isinstance(brand, dict):
                bn = _as_obj(brand.get("names")) or {}
                if isinstance(bn, dict):
                    brand_name = bn.get("primary") or ""
            places.add(
                name, grp, cat_text, lat, lon, "overture", addr=addr,
                phone=phones[0] if isinstance(phones, list) and phones else "",
                web=webs[0] if isinstance(webs, list) and webs else "",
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
            addr = pretty_address(cell(row, i_addr)) if cell(row, i_addr) else ""
            places.add(
                name.title() if name.isupper() else name,
                C.licence_group(types), licence_label(types), ll[0], ll[1], "city",
                addr=addr, extra_kw=clean(types, 160), near_m=180,
            )
            stats["licence_places"] += 1


# ------------------------------------------------------- City addresses -----

def read_addresses(path, bbox, stats):
    out = []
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
            return out
        for row in rd:
            stats["address_rows"] += 1
            raw = cell(row, i_addr)
            if not raw:
                continue
            ll = row_latlon(row, i_lat, i_lon, i_point, bbox)
            if not ll:
                stats["address_no_location"] += 1
                continue
            key = (raw.upper(), round(ll[0], 5), round(ll[1], 5))
            if key in seen:
                continue
            seen.add(key)
            out.append((pretty_address(raw), ll[0], ll[1]))
    return out


def merge_osm_addresses(city, osm_addrs, stats):
    """Add OSM addresses that the city file does not already cover (same number within ~45 m)."""
    grid = defaultdict(list)
    for label, lat, lon in city:
        num = label.split()[0].lstrip("#").upper() if label else ""
        grid[cell_of(lat, lon)].append((num, lat, lon))
    seen = set()
    added = 0
    for label, lat, lon, hn in osm_addrs:
        num = hn.strip().upper()
        dup = False
        for nb in neighbours(cell_of(lat, lon)):
            for n2, la2, lo2 in grid.get(nb, ()):
                if n2 == num and dist_m(lat, lon, la2, lo2) <= 45:
                    dup = True
                    break
            if dup:
                break
        if dup:
            continue
        key = (label.upper(), round(lat, 4), round(lon, 4))
        if key in seen:
            continue
        seen.add(key)
        city.append((label, lat, lon))
        added += 1
    stats["osm_addresses_added"] = added


# -------------------------------------------------------------- output ------

def write_db(out, places, addresses, bbox, version, stats):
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
            lat REAL NOT NULL, lon REAL NOT NULL, rank INTEGER NOT NULL, src TEXT);
        CREATE VIRTUAL TABLE poi_fts USING fts4(name, kw, content="", tokenize=unicode61 "remove_diacritics=1");
        CREATE TABLE addr (id INTEGER PRIMARY KEY, label TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL);
        CREATE VIRTUAL TABLE addr_fts USING fts4(label, content="", tokenize=unicode61 "remove_diacritics=1");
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
                     it["hours"], round(it["lat"], 6), round(it["lon"], 6), rank, it["src"]))
        fts.append((i, it["name"], " ".join(x for x in (label, gkw, it["kw"], it["addr"]) if x)))
        by_group[it["grp"]] += 1
    db.executemany("INSERT INTO poi VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", rows)
    db.executemany("INSERT INTO poi_fts(docid, name, kw) VALUES (?,?,?)", fts)
    db.execute("CREATE INDEX poi_lat ON poi(lat)")

    addresses.sort(key=lambda a: a[0])
    db.executemany("INSERT INTO addr VALUES (?,?,?,?)",
                   ((i, a[0], round(a[1], 6), round(a[2], 6)) for i, a in enumerate(addresses, start=1)))
    db.executemany("INSERT INTO addr_fts(docid, label) VALUES (?,?)",
                   ((i, address_index_text(a[0])) for i, a in enumerate(addresses, start=1)))

    meta = {
        "version": version,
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
    stats["poi_by_group"] = dict(sorted(by_group.items(), key=lambda kv: -kv[1]))
    stats["db_bytes"] = os.path.getsize(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--addresses")
    ap.add_argument("--licences")
    ap.add_argument("--overture")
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
    osm_addrs = read_osm(a.pbf, bbox, places, stats)
    stats["osm_addresses"] = len(osm_addrs)
    log(f"OSM: {stats['osm_pois']} places, {stats['osm_streets']} streets, "
        f"{stats['osm_areas']} areas, {len(osm_addrs)} addresses")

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

    addresses = optional("addresses", a.addresses, lambda p: read_addresses(p, bbox, stats)) or []
    stats["city_addresses"] = len(addresses)
    merge_osm_addresses(addresses, osm_addrs, stats)
    log(f"Addresses: {stats['city_addresses']} city + {stats['osm_addresses_added']} OSM-only")

    write_db(a.out, places, addresses, bbox, a.version, stats)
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
