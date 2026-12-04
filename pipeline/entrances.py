"""Building entrances from OpenStreetMap.

Mappers mark doors as nodes tagged entrance=* on the outline of a building.
For every such building this module keeps the outline, works out which way each
door leads into the building, and tells which places sit inside that building.
"""

import math
from collections import defaultdict

M = 111_320.0
CELL = 0.002

# kinds of entrance worth showing to a visitor
KEEP = {"yes", "main", "shop", "secondary", "staircase", "home", "entrance", "public", "side", "rear", "back"}


def _xy(lat, lon, k):
    return lon * k * M, lat * M


def _signed_area(ring, k):
    s = 0.0
    for i in range(len(ring) - 1):
        x1, y1 = _xy(ring[i][0], ring[i][1], k)
        x2, y2 = _xy(ring[i + 1][0], ring[i + 1][1], k)
        s += x1 * y2 - x2 * y1
    return s / 2.0


def inward_bearing(ring, i, hole=False):
    """Compass bearing (degrees) of the direction that leads from the door at ring[i] into the building."""
    n = len(ring) - 1                      # the ring is closed: ring[0] == ring[-1]
    if n < 3:
        return 0.0
    p, a, b = ring[i % n], ring[(i - 1) % n], ring[(i + 1) % n]
    k = math.cos(math.radians(p[0]))
    ax, ay = _xy(a[0], a[1], k)
    bx, by = _xy(b[0], b[1], k)
    tx, ty = bx - ax, by - ay
    nx, ny = -ty, tx                       # left of the direction of travel
    if _signed_area(ring, k) < 0:          # clockwise ring: the inside is on the right
        nx, ny = -nx, -ny
    if hole:                               # a courtyard: the building is outside the ring
        nx, ny = -nx, -ny
    if nx == 0 and ny == 0:
        return 0.0
    return (math.degrees(math.atan2(nx, ny)) + 360.0) % 360.0


def _inside(lat, lon, ring):
    hit = False
    for i in range(len(ring) - 1):
        la1, lo1 = ring[i]
        la2, lo2 = ring[i + 1]
        if (la1 > lat) != (la2 > lat):
            if lon < lo1 + (lat - la1) * (lo2 - lo1) / (la2 - la1):
                hit = not hit
    return hit


def _dist_to_ring(lat, lon, ring):
    k = math.cos(math.radians(lat))
    px, py = _xy(lat, lon, k)
    best = 1e18
    for i in range(len(ring) - 1):
        x1, y1 = _xy(ring[i][0], ring[i][1], k)
        x2, y2 = _xy(ring[i + 1][0], ring[i + 1][1], k)
        dx, dy = x2 - x1, y2 - y1
        L = dx * dx + dy * dy
        t = 0.0 if L == 0 else max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / L))
        d = math.hypot(px - (x1 + t * dx), py - (y1 + t * dy))
        best = min(best, d)
    return best


class Buildings:
    """Buildings that have at least one mapped entrance."""

    def __init__(self):
        self.rings = []                    # index -> outer ring [(lat, lon), ...]
        self.grid = defaultdict(list)
        self.entrances = []                # (building index + 1, lat, lon, kind, bearing, label)

    def add(self, ring):
        self.rings.append(ring)
        idx = len(self.rings) - 1
        lats = [p[0] for p in ring]
        lons = [p[1] for p in ring]
        for cy in range(int(math.floor(min(lats) / CELL)), int(math.floor(max(lats) / CELL)) + 1):
            for cx in range(int(math.floor(min(lons) / CELL)), int(math.floor(max(lons) / CELL)) + 1):
                self.grid[(cy, cx)].append(idx)
        return idx + 1

    def building_at(self, lat, lon, near_m=6.0):
        """Id of the building (with entrances) that contains the point or whose wall is within near_m."""
        cy, cx = int(math.floor(lat / CELL)), int(math.floor(lon / CELL))
        seen = set()
        near, near_d = 0, near_m
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for idx in self.grid.get((cy + dy, cx + dx), ()):
                    if idx in seen:
                        continue
                    seen.add(idx)
                    ring = self.rings[idx]
                    if _inside(lat, lon, ring):
                        return idx + 1
                    d = _dist_to_ring(lat, lon, ring)
                    if d < near_d:
                        near, near_d = idx + 1, d
        return near


def read_buildings(path, doors, stats):
    """doors: {node id: (lat, lon, kind, label)} collected in the first pass over the file."""
    import osmium

    out = Buildings()
    used = set()

    class H(osmium.SimpleHandler):
        def area(self, a):
            if not doors or "building" not in a.tags:
                return
            try:
                outers = list(a.outer_rings())
            except Exception:
                return
            for outer in outers:
                rings = [(outer, False)]
                try:
                    rings += [(inner, True) for inner in a.inner_rings(outer)]
                except Exception:
                    pass
                bld = 0
                outer_pts = None
                for ring, hole in rings:
                    refs = [n.ref for n in ring]
                    hits = [i for i, r in enumerate(refs) if r in doors]
                    if not hits:
                        continue
                    try:
                        pts = [(n.location.lat, n.location.lon) for n in ring]
                    except Exception:
                        continue
                    if len(pts) < 4:
                        continue
                    if pts[0] != pts[-1]:
                        pts.append(pts[0])
                    if not bld:
                        if hole:
                            try:
                                outer_pts = [(n.location.lat, n.location.lon) for n in outer]
                            except Exception:
                                continue
                            if outer_pts[0] != outer_pts[-1]:
                                outer_pts.append(outer_pts[0])
                        else:
                            outer_pts = pts
                        bld = out.add(outer_pts)
                    for i in hits:
                        ref = refs[i]
                        if ref in used:
                            continue
                        used.add(ref)
                        lat, lon, kind, label = doors[ref]
                        out.entrances.append((bld, lat, lon, kind, round(inward_bearing(pts, i, hole), 1), label))

    H().apply_file(str(path), locations=True)
    stats["entrance_nodes"] = len(doors)
    stats["entrances"] = len(out.entrances)
    stats["entrance_buildings"] = len(out.rings)
    stats["entrances_not_on_a_building"] = len(doors) - len(used)
    return out
