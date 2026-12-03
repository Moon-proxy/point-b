#!/usr/bin/env bash
# Builds the offline data pack (vector tiles + search database) and publishes it
# as assets of the GitHub release tagged "data". Runs in the "data" workflow.
set -euo pipefail

BBOX="${BBOX:--114.55,50.68,-113.70,51.33}"          # west,south,east,north: Calgary and the towns around it
SAMPLE_BBOX="${SAMPLE_BBOX:--114.105,51.030,-114.035,51.062}"   # downtown, for a small preview extract
WORK="$PWD/work"
OUT="$WORK/out"
REPORT="$WORK/report"
mkdir -p "$OUT" "$REPORT" "$WORK/data/sources"
VERSION="$(date -u +%Y-%m-%d).${GITHUB_RUN_NUMBER:-0}"

step() { echo; echo "=== $* [$(date -u +%H:%M:%S)]"; }

step "tools"
sudo apt-get update -qq
sudo apt-get install -y -qq osmium-tool >/dev/null
pip install -q -r pipeline/requirements.txt
osmium --version | head -1

step "self-test of the search builder"
python3 pipeline/build_search.py --pbf pipeline/testdata/mini.osm \
  --addresses pipeline/testdata/addresses.csv --licences pipeline/testdata/licences.csv \
  --overture pipeline/testdata/overture.geojsonseq --bbox="$BBOX" \
  --out "$WORK/selftest.db" --min-places 5

step "OpenStreetMap extract (Alberta)"
# Geofabrik first; the OSM France mirror as a fallback (cloud runners are sometimes refused).
OSM_URLS=(
  "https://download.geofabrik.de/north-america/canada/alberta-latest.osm.pbf"
  "https://download.openstreetmap.fr/extracts/north-america/canada/alberta-latest.osm.pbf"
)
got=0
for url in "${OSM_URLS[@]}"; do
  echo "trying $url"
  if curl -fL --retry 4 --retry-delay 15 --retry-all-errors --connect-timeout 30 -sS \
       -o "$WORK/alberta.osm.pbf" "$url"; then
    if [ "$(stat -c %s "$WORK/alberta.osm.pbf")" -gt 50000000 ]; then got=1; break; fi
    echo "  file is too small, trying the next mirror"
  fi
done
if [ "$got" != "1" ]; then echo "ERROR: could not download an OpenStreetMap extract"; exit 1; fi
ls -la "$WORK/alberta.osm.pbf"
osmium extract --bbox "$BBOX" --strategy smart --overwrite \
  -o "$WORK/calgary.osm.pbf" "$WORK/alberta.osm.pbf"
ls -la "$WORK/calgary.osm.pbf"
rm -f "$WORK/alberta.osm.pbf"

step "City of Calgary open data"
# Dataset ids are looked up by name so a re-published dataset does not break the build;
# the known ids are the fallback.
socrata_id() {  # $1 = search text, $2 = exact name (lower case), $3 = fallback id
  local json
  json="$(curl -fsS --max-time 60 -G "https://data.calgary.ca/api/catalog/v1" \
      --data-urlencode "q=$1" --data-urlencode "only=datasets" --data-urlencode "limit=20" 2>/dev/null || true)"
  printf '%s' "$json" | python3 -c '
import json, sys
want, fallback = sys.argv[1], sys.argv[2]
try:
    res = json.load(sys.stdin).get("results", [])
except Exception:
    res = []
for r in res:
    rs = r.get("resource") or {}
    if (rs.get("name") or "").strip().lower() == want and rs.get("id"):
        print(rs["id"]); break
else:
    print(fallback)
' "$2" "$3"
}
fetch_csv() {  # $1 = dataset id, $2 = output file
  curl -fL --retry 3 --retry-delay 10 -sS --max-time 1200 -o "$2" \
    "https://data.calgary.ca/api/views/$1/rows.csv?accessType=DOWNLOAD" \
    && { echo "  $1 -> $(wc -l < "$2") lines, $(du -h "$2" | cut -f1)"; head -1 "$2" | cut -c1-300; } \
    || { echo "WARNING: dataset $1 could not be downloaded"; rm -f "$2"; }
}
ADDR_ID="$(socrata_id "Parcel Address" "parcel address" "9zvu-p8uz")"
LIC_ID="$(socrata_id "Calgary Business Licences" "calgary business licences" "vdjc-pybd")"
echo "parcel address dataset: $ADDR_ID; business licences dataset: $LIC_ID"
fetch_csv "$ADDR_ID" "$WORK/addresses.csv"
fetch_csv "$LIC_ID" "$WORK/licences.csv"

step "Overture Maps places"
timeout 1500 overturemaps download --bbox="$BBOX" -f geojsonseq --type=place -o "$WORK/overture.geojsonseq" \
  && echo "  $(wc -l < "$WORK/overture.geojsonseq") places" \
  || { echo "WARNING: Overture download failed"; rm -f "$WORK/overture.geojsonseq"; }

step "vector tiles (Planetiler, OpenMapTiles schema)"
curl -fL --retry 4 -sS -o "$WORK/planetiler.jar" \
  https://github.com/onthegomap/planetiler/releases/latest/download/planetiler.jar
( cd "$WORK" && java -Xmx6g -jar planetiler.jar --download --force \
    --osm-path="$WORK/calgary.osm.pbf" --bounds="$BBOX" \
    --languages=en --output="$OUT/calgary.pmtiles" 2>&1 | { grep -v -E '^\S+ (DEB|TRA) ' || true; } | tail -n 150 )
ls -la "$OUT/calgary.pmtiles"
TILES_BYTES=$(stat -c %s "$OUT/calgary.pmtiles")
if [ "$TILES_BYTES" -lt 5000000 ]; then echo "ERROR: tile archive is suspiciously small"; exit 1; fi

step "search database"
python3 pipeline/build_search.py --pbf "$WORK/calgary.osm.pbf" \
  --addresses "$WORK/addresses.csv" --licences "$WORK/licences.csv" \
  --overture "$WORK/overture.geojsonseq" --bbox="$BBOX" \
  --out "$WORK/search.db" --stats "$OUT/stats.json" --version "$VERSION"
cat "$OUT/stats.json" | head -c 6000
gzip -9 -c "$WORK/search.db" > "$OUT/search.db.gz"
ls -la "$OUT"

step "manifest"
python3 pipeline/make_manifest.py --version "$VERSION" --bbox="$BBOX" \
  --out "$OUT/manifest.json" "$OUT/calgary.pmtiles" "$OUT/search.db.gz"

step "preview extract and report"
cp "$OUT/stats.json" "$OUT/manifest.json" "$REPORT/"
(
  set +e
  mkdir -p "$WORK/pm" && cd "$WORK/pm"
  gh release download -R protomaps/go-pmtiles -p '*Linux_x86_64.tar.gz' --clobber && tar xzf ./*Linux_x86_64.tar.gz
  if [ -x ./pmtiles ]; then
    ./pmtiles show "$OUT/calgary.pmtiles" | head -60
    ./pmtiles extract "$OUT/calgary.pmtiles" "$REPORT/sample.pmtiles" --bbox="$SAMPLE_BBOX" && ls -la "$REPORT/sample.pmtiles"
  else
    echo "WARNING: pmtiles CLI not available, no preview extract"
  fi
  python3 - "$WORK/search.db" "$REPORT/sample-search.txt" <<'PY'
import sqlite3, sys
db = sqlite3.connect(sys.argv[1])
out = open(sys.argv[2], "w", encoding="utf-8")
def show(title, sql, args=()):
    out.write(f"\n## {title}\n")
    for row in db.execute(sql, args):
        out.write(" | ".join("" if v is None else str(v) for v in row) + "\n")
show("meta", "select * from meta")
show("places by group", "select grp, count(*) from poi group by grp order by 2 desc")
show("places by source", "select src, count(*) from poi group by src order by 2 desc")
for q in ("tim* hortons*", "аптека*", "superstore*", "chinook*", "macleod* tr*", "city* hall*", "ikea*", "costco*"):
    show("poi: " + q, "select p.name, p.grp, p.cat, p.addr, p.phone, p.hours, p.lat, p.lon, p.rank, p.src from poi_fts join poi p on p.id = poi_fts.docid where poi_fts match ? order by p.rank desc limit 8", (q,))
for q in ("800 macleod*", "1410 olympic*", "100 4*", "9 av* sw*"):
    show("addr: " + q, "select a.label, a.lat, a.lon from addr_fts join addr a on a.id = addr_fts.docid where addr_fts match ? limit 8", (q,))
show("downtown, rank >= 5", "select name, grp, rank, src from poi where lat between 51.044 and 51.048 and lon between -114.075 and -114.060 and rank >= 5 order by rank desc limit 40")
out.close()
PY
  true
)

step "publish release 'data' ($VERSION)"
if ! gh release view data >/dev/null 2>&1; then
  gh release create data --title "Map data" --latest=false \
    --notes "Offline data pack for the app: vector tiles and the search database. Rebuilt automatically; the app downloads these files itself."
fi
gh release upload data "$OUT/calgary.pmtiles" "$OUT/search.db.gz" "$OUT/stats.json" --clobber
gh release upload data "$OUT/manifest.json" --clobber   # last: the app trusts the manifest
echo "published data pack $VERSION"
