#!/usr/bin/env bash
# Temporary: look at the live traffic sources before the app is taught to read them.
set -uo pipefail
show() { echo; echo "=== $*"; }
get() { curl -sS -L --max-time 60 -A "point-b-probe" -w '\n[http %{http_code}, %{size_download} bytes, %{content_type}]\n' "$@"; }
BOX="geometry=-114.98,50.41,-113.27,51.60&geometryType=esriGeometryEnvelope&inSR=4326&spatialRel=esriSpatialRelIntersects"

for id in 4jah-h97u k7p9-kppz qr97-4jvx; do
  show "City of Calgary $id: columns"
  get "https://data.calgary.ca/api/views/$id.json" -o /tmp/meta.json | tail -1
  python3 - <<'PY'
import json
d = json.load(open("/tmp/meta.json"))
print(d.get("name"), "| rows updated:", d.get("rowsUpdatedAt"), "|", (d.get("description") or "")[:700].replace("\n", " "))
for c in d.get("columns", []):
    print("  ", c.get("fieldName"), "|", c.get("dataTypeName"), "|", c.get("name"))
PY
  show "City of Calgary $id: rows"
  get "https://data.calgary.ca/resource/$id.json?\$limit=400" -o /tmp/rows.json | tail -1
  python3 - <<'PY'
import json, datetime
d = json.load(open("/tmp/rows.json"))
print("now (UTC):", datetime.datetime.now(datetime.timezone.utc).isoformat()[:19], "| rows:", len(d))
for r in d[:14]:
    print(json.dumps(r, ensure_ascii=False)[:520])
PY
done

show "City of Calgary incident archive: the newest 8"
get "https://data.calgary.ca/resource/35ra-9556.json?\$order=start_dt_utc%20DESC&\$limit=8" -o /tmp/rows.json | tail -1
python3 -c "
import json
for r in json.load(open('/tmp/rows.json')): print(json.dumps({k: v for k, v in r.items() if not k.startswith(':')}, ensure_ascii=False)[:420])"

A="https://services.arcgis.com/wjcPoefzjpzCgffS/ArcGIS/rest/services/Alberta511/FeatureServer"
for layer in 1 2; do
  show "Alberta 511 mirror, layer $layer: everything inside the map"
  get "$A/$layer/query?where=1%3D1&$BOX&outFields=*&returnGeometry=true&outSR=4326&f=json" -o /tmp/f.json | tail -1
  python3 - <<'PY'
import json, collections, datetime
d = json.load(open("/tmp/f.json"))
fs = d.get("features", [])
print("features:", len(fs), "| exceeded limit:", d.get("exceededTransferLimit"))
print(collections.Counter((f["attributes"].get("EventType"), f["attributes"].get("EventSubType")) for f in fs).most_common(30))
print(collections.Counter(f["attributes"].get("Organization") for f in fs).most_common(8))
for f in fs[:9]:
    a = dict(f["attributes"])
    g = f.get("geometry") or {}
    if "paths" in g:
        g = {"paths": [[p[0], p[-1], len(p)] for p in g["paths"]]}
    for k in ("LastUpdated", "StartDate", "PlannedEndDate"):
        v = a.get(k)
        if isinstance(v, (int, float)):
            a[k] = f"{v} = {datetime.datetime.fromtimestamp(v / 1000, datetime.timezone.utc).isoformat()[:16]}"
    print(json.dumps({k: (str(v)[:260] if v is not None else None) for k, v in a.items()}, ensure_ascii=False), "| geometry:", json.dumps(g)[:160])
PY
done
show "the same as GeoJSON (what the app would read)"
get "$A/1/query?where=1%3D1&$BOX&outFields=ID,EventType,EventSubType,RoadwayName,DirectionOfTravel,Description,LanesAffected,StartDate,PlannedEndDate,LastUpdated&returnGeometry=true&outSR=4326&resultRecordCount=2&f=geojson" | head -c 1800
