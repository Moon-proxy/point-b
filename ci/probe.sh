#!/usr/bin/env bash
# Temporary: the city's tree inventory and aerial imagery, before the app is taught to use them.
set -uo pipefail
show() { echo; echo "=== $*"; }
UA="point-b-probe"
show "catalogue: trees"
curl -sS --max-time 40 "https://api.us.socrata.com/api/catalog/v1?domains=data.calgary.ca&q=public%20trees&limit=6" \
  | python3 -c "
import json, sys
for r in json.load(sys.stdin).get('results', []):
    x = r['resource']; print(x['id'], '|', x['name'], '|', x.get('updatedAt', '')[:10], '|', ', '.join(x.get('columns_field_name', [])[:40]))"
for id in tfs4-3wwa; do
  show "dataset $id"
  curl -sS --max-time 40 "https://data.calgary.ca/resource/$id.json?\$select=count(*)" | head -c 300; echo
  curl -sS --max-time 40 "https://data.calgary.ca/resource/$id.json?\$limit=2" | head -c 1800; echo
done
show "orthophoto tiles of the city (web mercator cache)"
B="https://tiles.arcgis.com/tiles/AVP60cs0Q9PEA8rH/arcgis/rest/services/CurrentOrthophoto_WMASP/MapServer"
curl -sS --max-time 40 "$B?f=pjson" | python3 -c "
import json, sys
d = json.load(sys.stdin)
print('copyright:', d.get('copyrightText'), '| sr:', d.get('spatialReference'), '| format:', d.get('tileInfo', {}).get('format'))
lods = d.get('tileInfo', {}).get('lods', [])
print('levels:', [l['level'] for l in lods][:3], '..', [l['level'] for l in lods][-3:], '| extent:', d.get('fullExtent'))
print('description:', (d.get('serviceDescription') or d.get('description') or '')[:300])"
for t in 16/21926/12003 18/87706/48012 19/175413/96025 20/350826/192051 12/1370/750; do
  curl -sS -A "$UA" --max-time 40 -o /tmp/t.bin -w "$t -> %{http_code} %{content_type} %{size_download}\n" "$B/tile/$t"
done
show "the city's image server, as tiles by bounding box"
curl -sS -A "$UA" --max-time 60 -o /tmp/e.bin -w "export -> %{http_code} %{content_type} %{size_download}\n" \
  "https://gis.calgary.ca/arcgis/rest/services/pub_Orthophotos/CurrentOrthophoto/ImageServer/exportImage?bbox=-12698900,6627400,-12698600,6627700&bboxSR=3857&imageSR=3857&size=256,256&format=jpg&f=image"
show "a wider-area fallback: Sentinel-2 cloudless"
for u in "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2020_3857/default/g/12/1370/750.jpg" \
         "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/12/1370/750.jpg" \
         "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/14/5481/3000.jpg"; do
  curl -sS -A "$UA" --max-time 40 -o /tmp/s.bin -w "%{http_code} %{content_type} %{size_download} $u\n" "$u"
done
