"""Traffic enforcement cameras: the police list of intersection cameras, placed on the map by
the two street names of each site, plus the speed cameras mapped in OpenStreetMap."""

import csv
import math

import addressing as A

BEARING = {"NB": 0.0, "EB": 90.0, "SB": 180.0, "WB": 270.0}
# The police list is Calgary's: its street names are looked for inside the city only (High River
# has a "4 Street SW & 6 Avenue SW" of its own), and inside the city it is the authority.
CITY = (50.84, -114.32, 51.22, -113.86)   # south, west, north, east


def in_city(lat, lon):
    return CITY[0] <= lat <= CITY[2] and CITY[1] <= lon <= CITY[3]
_CARDINAL = {"N": 0.0, "NE": 45.0, "E": 90.0, "SE": 135.0, "S": 180.0, "SW": 225.0, "W": 270.0, "NW": 315.0}


def read_sites(path):
    """Rows of the curated list: site, both streets with every plausible quadrant spelling, direction, kind."""
    sites = []
    with open(path, encoding="utf-8", newline="") as fh:
        for r in csv.DictReader(fh):
            name = " ".join(r["intersection"].split())
            parts = [p.strip() for p in name.split("&")]
            if len(parts) != 2:
                continue
            last = parts[1].split()[-1].upper()
            quad = last if last in ("NW", "NE", "SW", "SE", "N", "S", "E", "W") else ""
            if quad:
                parts[1] = " ".join(parts[1].split()[:-1])
            streets = []
            for p in parts:
                # a street on the border of two quadrants is named with one letter ("Centre Street N")
                suffixes = [quad] + [quad[0], quad[1]] * (len(quad) == 2) + ["", "NW", "NE", "SW", "SE", "N", "S", "E", "W"]
                seen, options = set(), []
                for s in suffixes:
                    label, key = A.canon_street(f"{p} {s}".strip())
                    if key and key not in seen:
                        seen.add(key)
                        options.append((label, key))
                streets.append(options)
            try:
                fixed = (float(r["lat"]), float(r["lon"])) if r.get("lat") and r.get("lon") else None
            except ValueError:
                fixed = None
            try:
                bearing = float(r.get("bearing") or "")
            except ValueError:
                bearing = BEARING.get(r["direction"].strip().upper(), -1.0)
            sites.append({
                "site": r["site"], "name": name, "streets": streets, "dir": bearing,
                "kind": "red+speed" if r.get("speed", "0").strip() == "1" else "red", "fixed": fixed,
            })
    return sites


def wanted_keys(sites):
    return {key for s in sites for options in s["streets"] for _label, key in options}


def locate(sites, street_nodes, stats):
    """street_nodes: {street key: {node id: (lat, lon)}}. A site is where its two streets share nodes."""
    out, missing = [], []
    for s in sites:
        spot = s["fixed"]
        label = " / ".join(options[0][0] for options in s["streets"] if options) or s["name"]
        if spot is None:
            for la, ka in s["streets"][0]:
                na = street_nodes.get(ka)
                if not na:
                    continue
                for lb, kb in s["streets"][1]:
                    nb = street_nodes.get(kb)
                    if not nb:
                        continue
                    shared = [na[i] for i in na.keys() & nb.keys() if in_city(*na[i])]
                    if not shared:
                        continue
                    # two carriageways cross in up to four nodes: the middle of the nearest group
                    first = shared[0]
                    group = [p for p in shared if abs(p[0] - first[0]) < 0.0012 and abs(p[1] - first[1]) < 0.0018]
                    spot = (sum(p[0] for p in group) / len(group), sum(p[1] for p in group) / len(group))
                    label = f"{la} / {lb}"
                    break
                if spot:
                    break
        if spot is None:
            missing.append(s["name"])
            continue
        out.append((spot[0], spot[1], s["kind"], s["dir"], label, "cps"))
    stats["cameras_police_list"] = len(sites)
    stats["cameras_located"] = len(out)
    if missing:
        stats["cameras_not_located"] = missing
    return out


def direction_of(tag):
    """OSM direction tag: degrees or a compass word; -1 when unknown."""
    tag = (tag or "").strip().upper()
    if tag in _CARDINAL:
        return _CARDINAL[tag]
    try:
        return float(tag) % 360.0
    except ValueError:
        return -1.0


def add_mapped(cams, mapped, stats):
    """Speed cameras mapped in OSM outside the city of the list (inside it the list is newer and exact)."""
    added = 0
    for lat, lon, direction, name in mapped:
        if in_city(lat, lon):
            continue
        k = math.cos(math.radians(lat))
        if any(math.hypot((lat - c[0]) * 111320, (lon - c[1]) * 111320 * k) < 120 for c in cams):
            continue
        cams.append((lat, lon, "speed", direction, name, "osm"))
        added += 1
    stats["cameras_from_osm"] = added
    return cams
