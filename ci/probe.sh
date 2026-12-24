#!/usr/bin/env bash
# Temporary: how much indoor mapping (floors, rooms, unit numbers) OpenStreetMap has in Calgary.
set -u
WORK=$(mktemp -d)
sudo apt-get install -y -qq osmium-tool >/dev/null 2>&1
for url in "https://download.geofabrik.de/north-america/canada/alberta-latest.osm.pbf" \
           "https://download.openstreetmap.fr/extracts/north-america/canada/alberta-latest.osm.pbf"; do
  curl -sfL --retry 3 -o "$WORK/ab.pbf" "$url" && break
done
ls -la "$WORK/ab.pbf"
osmium extract -b -114.32,50.84,-113.86,51.22 "$WORK/ab.pbf" -o "$WORK/yyc.pbf" --overwrite
osmium tags-filter "$WORK/yyc.pbf" nwr/indoor nwr/level nwr/addr:unit nwr/addr:floor nwr/level:ref nwr/room nwr/repeat_on -o "$WORK/in.pbf" --overwrite
osmium export "$WORK/in.pbf" -f geojsonseq -o "$WORK/in.geojsonseq" --overwrite -a type,id
python3 - "$WORK/in.geojsonseq" <<'PY'
import json, sys, collections
counts = collections.Counter(); values = collections.defaultdict(collections.Counter)
cells = collections.defaultdict(lambda: collections.Counter()); names = collections.defaultdict(set)
for line in open(sys.argv[1]):
    line = line.strip().lstrip('\x1e')
    if not line: continue
    f = json.loads(line); p = f['properties'] or {}
    for k in ('indoor', 'level', 'addr:unit', 'addr:floor', 'level:ref', 'room', 'repeat_on'):
        if k in p:
            counts[k] += 1
            values[k][p[k]] += 1
    g = f['geometry']; c = g['coordinates']
    while isinstance(c[0], list): c = c[0]
    lon, lat = c[0], c[1]
    key = (round(lat * 200) / 200, round(lon * 130) / 130)   # about 550 m cells
    if 'indoor' in p: cells[key]['indoor'] += 1
    if 'level' in p and ('shop' in p or 'amenity' in p): cells[key]['shops with level'] += 1
    if 'addr:unit' in p: cells[key]['units'] += 1
    if p.get('name') and ('shop' in p or 'amenity' in p): names[key].add(p['name'])
print('features with each key:', dict(counts))
for k in ('indoor', 'level', 'addr:floor'):
    print(k, 'values:', values[k].most_common(14))
print('most common unit numbers (sample):', [u for u, _ in values['addr:unit'].most_common(12)])
print()
print('places with the most indoor mapping (cell, counts, some names):')
for key, c in sorted(cells.items(), key=lambda kv: -(kv[1]['indoor'] * 3 + kv[1]['shops with level'] + kv[1]['units']))[:18]:
    print(key, dict(c), sorted(names[key])[:6])
PY
