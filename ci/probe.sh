#!/usr/bin/env bash
# Temporary: where do the listed intersection cameras land, and how well are speed limits mapped?
set -uo pipefail
BBOX="-114.98,50.41,-113.27,51.60"
sudo apt-get update -qq && sudo apt-get install -y -qq osmium-tool >/dev/null
pip install -q -r pipeline/requirements.txt
W="$RUNNER_TEMP/w"; mkdir -p "$W"
curl -fL --retry 4 --retry-delay 15 --retry-all-errors -sS -o "$W/alberta.osm.pbf" \
  "https://download.geofabrik.de/north-america/canada/alberta-latest.osm.pbf" || \
curl -fL --retry 4 -sS -o "$W/alberta.osm.pbf" \
  "https://download.openstreetmap.fr/extracts/north-america/canada/alberta-latest.osm.pbf"
osmium extract --bbox "$BBOX" --strategy smart --overwrite -o "$W/calgary.osm.pbf" "$W/alberta.osm.pbf"
python3 - "$W/calgary.osm.pbf" <<'PY'
import sys, math
from collections import defaultdict
sys.path.insert(0, "pipeline")
import osmium
import addressing as A
import cameras as K

sites = K.read_sites("pipeline/data/isc_calgary.csv")
wanted = K.wanted_keys(sites)
nodes = defaultdict(dict)
keys = {}
cams = []
enf = []
length = defaultdict(lambda: [0.0, 0.0])
DRIVE = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
         "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link", "living_street"}

class H(osmium.SimpleHandler):
    def node(self, n):
        if n.tags.get("highway") == "speed_camera":
            cams.append((round(n.location.lat, 5), round(n.location.lon, 5), dict(n.tags)))
    def way(self, w):
        hw = w.tags.get("highway")
        if not hw:
            return
        try:
            pts = [(n.lat, n.lon) for n in w.nodes]
        except Exception:
            return
        name = w.tags.get("name")
        if name:
            key = keys.get(name)
            if key is None:
                key = keys[name] = A.canon_street(name, expand=False)[1]
            if key in wanted:
                for nd, pt in zip(w.nodes, pts):
                    nodes[key][nd.ref] = pt
        if hw in DRIVE:
            m = 0.0
            for a, b in zip(pts, pts[1:]):
                m += math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * 0.63)
            cls = hw.replace("_link", "")
            length[cls][0] += m
            if w.tags.get("maxspeed"):
                length[cls][1] += m
    def relation(self, r):
        if r.tags.get("type") == "enforcement":
            enf.append(dict(r.tags))

H().apply_file(sys.argv[1], locations=True)
stats = {}
out = K.locate(sites, nodes, stats)
print("located", stats["cameras_located"], "of", stats["cameras_police_list"])
print("not located:", stats.get("cameras_not_located"))
for c in out:
    print("  %.5f,%.5f %-9s %5.0f  %s" % (c[0], c[1], c[2], c[3], c[4]))
print("OSM speed_camera nodes:", len(cams))
for c in cams:
    print("  ", c)
print("OSM enforcement relations:", len(enf), enf[:12])
print("speed limits mapped, km of road (with maxspeed / all):")
for cls, (all_m, with_m) in sorted(length.items(), key=lambda x: -x[1][0]):
    print("  %-13s %7.0f / %7.0f km  %3.0f%%" % (cls, with_m / 1000, all_m / 1000, 100 * with_m / max(all_m, 1)))
PY
