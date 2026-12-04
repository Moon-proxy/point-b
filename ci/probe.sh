#!/usr/bin/env bash
# Temporary: look at the live traffic sources before the app is taught to read them.
set -uo pipefail
BBOX_W=-114.98; BBOX_S=50.41; BBOX_E=-113.27; BBOX_N=51.60
show() { echo; echo "=== $*"; }
get() { curl -sS -L --max-time 60 -A "point-b-probe" -w '\n[http %{http_code}, %{size_download} bytes, %{content_type}]\n' "$@"; }

show "511 Alberta events, no key"
get "https://511.alberta.ca/api/v2/get/event" | head -c 1500
show "511 Alberta events, format=json, no key"
get "https://511.alberta.ca/api/v2/get/event?format=json" -o /tmp/ev.json | tail -2
head -c 300 /tmp/ev.json; echo
python3 - <<'PY'
import json, collections
try:
    d = json.load(open("/tmp/ev.json"))
except Exception as e:
    print("not json:", repr(e)); raise SystemExit
print("events:", len(d))
if isinstance(d, list) and d:
    print("keys:", sorted(d[0].keys()))
    inside = [e for e in d if e.get("Latitude") and 50.41 <= float(e["Latitude"]) <= 51.60 and -114.98 <= float(e["Longitude"]) <= -113.27]
    print("inside the map:", len(inside))
    print(collections.Counter((e.get("EventType"), e.get("EventSubType")) for e in inside).most_common(25))
    print(collections.Counter(e.get("Organization") for e in inside).most_common(8))
    for e in inside[:6]:
        print(json.dumps({k: (str(v)[:160] if v is not None else None) for k, v in e.items()}, ensure_ascii=False))
PY
for ep in cameras winterroads alerts; do
  show "511 Alberta $ep, no key"
  get "https://511.alberta.ca/api/v2/get/$ep" | head -c 700
done

show "ArcGIS mirror of Alberta 511 (Esri Canada)"
A="https://services.arcgis.com/wjcPoefzjpzCgffS/ArcGIS/rest/services/Alberta511/FeatureServer"
get "$A?f=json" | head -c 1500
for layer in 0 1 2; do
  show "layer $layer: fields and three rows inside the map"
  get "$A/$layer?f=json" -o /tmp/layer.json | tail -1
  python3 -c "
import json
d = json.load(open('/tmp/layer.json'))
print(d.get('name'), d.get('geometryType'), [f['name'] for f in d.get('fields', [])])
print('editing info:', d.get('editingInfo'))" 2>&1 | head -5
  get "$A/$layer/query?where=1%3D1&geometry=$BBOX_W,$BBOX_S,$BBOX_E,$BBOX_N&geometryType=esriGeometryEnvelope&inSR=4326&spatialRel=esriSpatialRelIntersects&outFields=*&returnGeometry=true&outSR=4326&resultRecordCount=3&f=json" | head -c 2600
  get "$A/$layer/query?where=1%3D1&geometry=$BBOX_W,$BBOX_S,$BBOX_E,$BBOX_N&geometryType=esriGeometryEnvelope&inSR=4326&spatialRel=esriSpatialRelIntersects&returnCountOnly=true&f=json" | head -c 200
done

show "City of Calgary: traffic datasets in the catalogue"
get "https://api.us.socrata.com/api/catalog/v1?domains=data.calgary.ca&q=traffic&limit=40" -o /tmp/cat.json | tail -1
python3 - <<'PY'
import json
d = json.load(open("/tmp/cat.json"))
for r in d.get("results", []):
    res = r["resource"]
    print(res["id"], "|", res["name"], "|", res.get("type"), "|", res.get("updatedAt", "")[:16], "|", (res.get("description") or "")[:110].replace("\n", " "))
PY

show "City of Calgary Traffic Incidents: columns"
get "https://data.calgary.ca/api/views/35ra-9556.json" -o /tmp/meta.json | tail -1
python3 - <<'PY'
import json
d = json.load(open("/tmp/meta.json"))
print(d.get("name"), "| rows updated:", d.get("rowsUpdatedAt"), "|", (d.get("description") or "")[:500])
for c in d.get("columns", []):
    print("  ", c.get("fieldName"), "|", c.get("dataTypeName"), "|", c.get("name"))
PY
show "the newest 25 incidents"
get "https://data.calgary.ca/resource/35ra-9556.json?\$order=start_dt%20DESC&\$limit=25" -o /tmp/inc.json | tail -1
python3 - <<'PY'
import json, datetime
d = json.load(open("/tmp/inc.json"))
print("now (UTC):", datetime.datetime.utcnow().isoformat())
for r in d:
    print(json.dumps(r, ensure_ascii=False)[:420])
PY
show "how long incidents stay 'modified' after they start (last 400)"
get "https://data.calgary.ca/resource/35ra-9556.json?\$order=start_dt%20DESC&\$limit=400&\$select=start_dt,modified_dt" -o /tmp/dur.json | tail -1
python3 - <<'PY'
import json, datetime, collections
d = json.load(open("/tmp/dur.json"))
def t(s): return datetime.datetime.fromisoformat(s[:19])
mins = sorted((t(r["modified_dt"]) - t(r["start_dt"])).total_seconds() / 60 for r in d if r.get("modified_dt") and r.get("start_dt"))
if mins:
    q = lambda p: round(mins[int(len(mins) * p)])
    print("minutes between start and last modification: median", q(0.5), "p75", q(0.75), "p90", q(0.9), "max", round(mins[-1]), "zero:", sum(1 for m in mins if m < 1), "of", len(mins))
PY
show "response headers of the incidents feed"
curl -sS -I --max-time 30 "https://data.calgary.ca/resource/35ra-9556.json?\$limit=1" | head -20
