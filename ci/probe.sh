#!/usr/bin/env bash
# Temporary: look at the live traffic sources before the app is taught to read them.
set -uo pipefail
show() { echo; echo "=== $*"; }
get() { curl -sS -L --max-time 60 -A "PointB/0.1" -w '\n[http %{http_code}, %{size_download} bytes, %{content_type}]\n' "$@"; }

show "a camera picture"
curl -sS -I --max-time 30 -A "PointB/0.1" "https://trafficcam.calgary.ca/loc0.jpg" | head -14
get "https://trafficcam.calgary.ca/loc0.jpg?t=$(date +%s)" -o /tmp/cam.jpg | tail -1
file /tmp/cam.jpg
python3 -c "
import struct
d = open('/tmp/cam.jpg','rb').read()
i = 2
while i < len(d):
    if d[i] != 0xFF: break
    m = d[i+1]; n = struct.unpack('>H', d[i+2:i+4])[0]
    if m in (0xC0, 0xC2):
        h, w = struct.unpack('>HH', d[i+5:i+9]); print('jpeg size', w, 'x', h); break
    i += 2 + n
"
show "cameras as the app would ask for them"
get "https://data.calgary.ca/resource/k7p9-kppz.json?\$select=camera_url,camera_location,point&\$limit=1000" -o /tmp/c.json | tail -1
python3 -c "
import json
d = json.load(open('/tmp/c.json')); print(len(d)); print(json.dumps(d[:2])[:600])
print('without url:', sum(1 for r in d if not (r.get('camera_url') or {}).get('url')), 'without point:', sum(1 for r in d if not r.get('point')))"
show "city traffic signals by type"
get "https://data.calgary.ca/resource/qr97-4jvx.json?\$select=int_type,count(*)&\$group=int_type"
show "current incidents as the app would ask for them"
get "https://data.calgary.ca/resource/4jah-h97u.json?\$limit=500"
