#!/usr/bin/env bash
# Builds an offline data pack (vector tiles, search database, routing graph) and publishes it
# as assets of a GitHub release: "data" for Calgary and around, "data-alberta" for the whole
# province. Runs in the "data" workflow, once for each area.
set -euo pipefail

# Two packs are built from the same sources, each published to its own release:
#   calgary  Calgary and 60-65 km around its centre (Cochrane, Airdrie, Crossfield, Carstairs,
#            Strathmore, Okotoks, High River, Bragg Creek): what the app downloads at first;
#   alberta  the whole province, for those who ask for it in the app: it has all of the first
#            one in it and takes its place there.
# BBOX is west,south,east,north.
AREA="${AREA:-calgary}"
case "$AREA" in
  alberta) BBOX="${BBOX:--120.0,49.0,-110.0,60.0}"; DATA_TAG="${DATA_TAG:-data-alberta}"; DATA_TITLE="Map data: Alberta" ;;
  calgary) BBOX="${BBOX:--114.98,50.41,-113.27,51.60}"; DATA_TAG="${DATA_TAG:-data}"; DATA_TITLE="Map data" ;;
  *) echo "ERROR: unknown area '$AREA'"; exit 1 ;;
esac
echo "area $AREA: $BBOX, published as the release '$DATA_TAG'"
# The routing engine inside the app (valhalla-mobile 0.6.6) is Valhalla 3.9.2: the graph must be built by the same version.
VALHALLA_IMAGE="${VALHALLA_IMAGE:-ghcr.io/valhalla/valhalla:3.9.2}"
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
  --register pipeline/testdata/register.csv \
  --addresses pipeline/testdata/addresses.csv --licences pipeline/testdata/licences.csv \
  --overture pipeline/testdata/overture.geojsonseq --cameras pipeline/testdata/cameras.csv \
  --trees pipeline/testdata/trees.csv --bbox="$BBOX" \
  --out "$WORK/selftest.db" --min-places 5
python3 -c "import sqlite3, sys; n = sqlite3.connect(sys.argv[1]).execute(\"SELECT count(*) FROM indoor WHERE kind = 'room' AND ref = '120' AND lvl = '0'\").fetchone()[0]; sys.exit(0 if n == 1 else 'the test room did not reach the database')" "$WORK/selftest.db"
python3 -c "import glob, os, sys, zipfile; z = zipfile.ZipFile(sys.argv[1], 'w'); [z.write(f, os.path.basename(f)) for f in sorted(glob.glob('pipeline/testdata/gtfs/*.txt'))]; z.close()" "$WORK/selftest-gtfs.zip"
python3 pipeline/build_transit.py --gtfs "$WORK/selftest-gtfs.zip" --db "$WORK/selftest.db" --bbox="$BBOX" --min-stops 5
python3 -c "import sqlite3, sys; sys.path.insert(0, 'pipeline'); from build_transit import unpack; r = sqlite3.connect(sys.argv[1]).execute(\"SELECT times FROM ttime WHERE stop = (SELECT id FROM tstop WHERE code = '5001') AND svc = (SELECT id FROM tsvc WHERE days = 31)\").fetchone(); sys.exit(0 if r and unpack(r[0]) == [420, 450, 1450] else 'the test timetable was not built as expected')" "$WORK/selftest.db"
python3 -c "import sqlite3, sys; n = sqlite3.connect(sys.argv[1]).execute(\"SELECT count(*) FROM bldg WHERE name = 'Safeway'\").fetchone()[0]; sys.exit(0 if n == 1 else 'the named test building did not reach the database')" "$WORK/selftest.db"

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

step "routing graph (Valhalla)"
mkdir -p "$WORK/valhalla"
cp "$WORK/calgary.osm.pbf" "$WORK/valhalla/"
chmod -R a+rwX "$WORK/valhalla"
docker pull -q "$VALHALLA_IMAGE"
docker run --rm -u 0 -v "$WORK/valhalla:/data" "$VALHALLA_IMAGE" bash -c '
  set -e
  cd /data
  valhalla_build_config --mjolnir-tile-dir /data/tiles --mjolnir-tile-extract /data/tiles.tar \
    --mjolnir-admin /data/admin.sqlite --mjolnir-timezone /data/tz.sqlite > valhalla.json
  valhalla_build_tiles -c valhalla.json calgary.osm.pbf 2>&1 | grep -v -E "\[(DEBUG|TRACE)\]" | tail -n 40
  valhalla_build_extract -c valhalla.json -v 2>&1 | tail -n 5
  # prove that the graph answers: downtown -> south Calgary, by car, narrative in Russian
  valhalla_service valhalla.json route "{\"locations\":[{\"lat\":51.0461,\"lon\":-114.0652},{\"lat\":50.9020,\"lon\":-114.0660}],\"costing\":\"auto\",\"units\":\"kilometers\",\"language\":\"ru-RU\"}" > route-test.json 2>route-test.err || true
  chmod -R a+rwX /data
'
sudo chown -R "$(id -u):$(id -g)" "$WORK/valhalla"
ls -la "$WORK/valhalla"
python3 - "$WORK/valhalla/route-test.json" <<'PY'
import json, sys
trip = None
try:
    for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
        line = line.strip()
        if line.startswith("{") and '"trip"' in line:     # log lines may share the output
            trip = json.loads(line)["trip"]
except Exception as e:
    print("could not read the test answer:", repr(e))
if trip is None:
    print("WARNING: the routing graph did not answer the test request; see route-test.err below")
    try:
        print(open(sys.argv[1].replace(".json", ".err"), encoding="utf-8", errors="replace").read()[-1500:])
        print(open(sys.argv[1], encoding="utf-8", errors="replace").read()[:600])
    except Exception:
        pass
else:
    print("test route: %.1f km, %.0f min, %d manoeuvres" % (
        trip["summary"]["length"], trip["summary"]["time"] / 60, len(trip["legs"][0]["maneuvers"])))
    for m in trip["legs"][0]["maneuvers"][:6]:
        print("   ", m["instruction"])
PY
ROUTING_BYTES=$(stat -c %s "$WORK/valhalla/tiles.tar")
if [ "$ROUTING_BYTES" -lt 3000000 ]; then echo "ERROR: routing graph is suspiciously small"; exit 1; fi
gzip -6 -c "$WORK/valhalla/tiles.tar" > "$OUT/routing.tar.gz"
cp "$WORK/valhalla/valhalla.json" "$OUT/valhalla.json"
cp "$WORK/valhalla/route-test.json" "$REPORT/route-test.json" || true
rm -rf "$WORK/valhalla/tiles" "$WORK/valhalla/calgary.osm.pbf"
ls -la "$OUT"

step "address register (Statistics Canada): street addresses with postal codes"
# Optional source: without it addresses come from the city and OSM, without postal codes.
python3 pipeline/fetch_nar.py --bbox="$BBOX" --out "$WORK/register.csv" --workdir "$WORK" || echo "WARNING: no address register"
rm -f "$WORK/nar.zip"

step "City of Calgary open data"
# Optional sources: the pack is still built when the portal is unreachable.
python3 pipeline/fetch_socrata.py --domain data.calgary.ca --name "Parcel Address" \
  --fallback-id 9zvu-p8uz --out "$WORK/addresses.csv" || true
python3 pipeline/fetch_socrata.py --domain data.calgary.ca --name "Calgary Business Licenses" \
  --fallback-id vdjc-pybd --out "$WORK/licences.csv" || true

# The city's inventory of its own trees (parks, boulevards): only what the map needs of each.
curl -fL --retry 3 --retry-delay 15 --max-time 600 -sS -o "$WORK/trees.csv" \
  "https://data.calgary.ca/resource/tfs4-3wwa.csv?\$select=asset_type,asset_subtype,mature_size,point&\$limit=2000000" \
  || rm -f "$WORK/trees.csv"
ls -la "$WORK/trees.csv" 2>/dev/null || echo "the tree inventory was not fetched"

# Calgary Transit's timetable feed (GTFS): stops, routes, the times of every trip.
curl -fL --retry 3 --retry-delay 15 --max-time 600 -sS -o "$WORK/gtfs.zip" \
  "https://data.calgary.ca/download/npk7-z3bj/application%2Fzip" \
  || rm -f "$WORK/gtfs.zip"
ls -la "$WORK/gtfs.zip" 2>/dev/null || echo "the transit feed was not fetched"

step "Overture Maps places"
# The catalogue lookup fails now and then; retry, the last attempts without the catalogue.
overture_ok=0
for attempt in 1 2 3 4; do
  extra=""; [ "$attempt" -ge 3 ] && extra="--no-stac"
  rm -f "$WORK/overture.geojsonseq"
  if timeout 1500 overturemaps download $extra --bbox="$BBOX" -f geojsonseq --type=place \
       -o "$WORK/overture.geojsonseq" 2>"$WORK/overture.err" \
     && [ "$(wc -l < "$WORK/overture.geojsonseq")" -gt 1000 ]; then
    echo "  $(wc -l < "$WORK/overture.geojsonseq") places (attempt $attempt)"
    overture_ok=1
    break
  fi
  echo "  attempt $attempt failed: $(tail -n 1 "$WORK/overture.err" | cut -c1-200)"
  sleep $((attempt * 20))
done
if [ "$overture_ok" != "1" ]; then echo "WARNING: Overture download failed"; rm -f "$WORK/overture.geojsonseq"; fi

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
  --register "$WORK/register.csv" \
  --addresses "$WORK/addresses.csv" --licences "$WORK/licences.csv" \
  --overture "$WORK/overture.geojsonseq" --cameras pipeline/data/isc_calgary.csv \
  --trees "$WORK/trees.csv" --bbox="$BBOX" \
  --out "$WORK/search.db" --stats "$OUT/stats.json" --version "$VERSION"
cat "$OUT/stats.json" | head -c 6000

step "public transport (stops, routes, timetables)"
# Optional as the other city sources are; once a pack has it, a build without it is not published.
if [ -s "$WORK/gtfs.zip" ] && python3 pipeline/build_transit.py --gtfs "$WORK/gtfs.zip" --db "$WORK/search.db" \
     --bbox="$BBOX" --stats "$WORK/transit.json" --min-stops 500; then
  python3 - "$OUT/stats.json" "$WORK/transit.json" <<'PY'
import json, sys
stats = json.load(open(sys.argv[1], encoding="utf-8"))
t = json.load(open(sys.argv[2], encoding="utf-8"))
stats.update(transit_stops=t["stops"], transit_routes=t["routes"], transit_departures=t["departures"],
             transit_first=t["first"], transit_last=t["last"])
json.dump(stats, open(sys.argv[1], "w", encoding="utf-8"), indent=1)
PY
  ls -la "$WORK/search.db"
else
  echo "WARNING: no public transport in this pack"
fi
gzip -9 -c "$WORK/search.db" > "$OUT/search.db.gz"
ls -la "$OUT"

step "manifest"
python3 pipeline/make_manifest.py --version "$VERSION" --bbox="$BBOX" \
  --out "$OUT/manifest.json" "$OUT/calgary.pmtiles" "$OUT/search.db.gz" "$OUT/routing.tar.gz" "$OUT/valhalla.json"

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
for q in ("800 macleod*", "1410 olympic*", "100 4*", "9 av* sw*", "t2g 2m3*", "t2g2m3*", "okotoks* main*", "airdrie* 1*", "passage*", "estates*"):
    show("addr: " + q, "select a.label, a.tail, a.lat, a.lon from addr_fts join addr a on a.id = addr_fts.docid where addr_fts match ? limit 8", (q,))
show("addresses by town", "select case when instr(tail, ',') > 0 then substr(tail, 1, instr(tail, ',') - 1) else tail end, count(*), sum(tail like '%, AB ___ ___') from addr group by 1 order by 2 desc limit 40")
show("place addresses (sample)", "select name, addr, src from poi where addr <> '' and id % 997 = 0 limit 60")
show("place addresses without a postal code (sample)", "select name, addr, src from poi where addr <> '' and addr not like '%, AB ___ ___%' and id % 211 = 0 limit 40")
show("enforcement cameras by kind", "select kind, src, count(*) from cam group by 1, 2")
show("stop signs", "select count(*), sum(brg >= 0) from stop")
show("public trees by kind", "select k, count(*) from tree group by 1")
show("places with e-mail", "select count(*) from poi where email != ''")
show("addresses by town (all)", "select case when instr(tail, ',') > 0 then substr(tail, 1, instr(tail, ',') - 1) else tail end, count(*) from addr group by 1 order by 2 desc limit 80")
show("traffic lights", "select kind, sum(brg >= 0), count(*) from sig group by kind")
show("traffic lights downtown (sample)", "select lat, lon, brg, kind from sig where lat between 51.044 and 51.048 and lon between -114.075 and -114.060 limit 30")
show("entrances by kind", "select kind, count(*) from entr group by kind")
show("places with a known entrance, by group", "select grp, count(*) from poi where bld > 0 group by grp order by 2 desc")
show("buildings with most places", "select p.bld, count(*), min(p.name), (select count(*) from entr e where e.bld = p.bld) from poi p where p.bld > 0 group by p.bld order by 2 desc limit 25")
show("downtown places with an entrance", "select p.name, p.grp, p.addr, p.bld from poi p where p.bld > 0 and p.lat between 51.040 and 51.052 and p.lon between -114.09 and -114.05 limit 40")
show("downtown, rank >= 5", "select name, grp, rank, src from poi where lat between 51.044 and 51.048 and lon between -114.075 and -114.060 and rank >= 5 order by rank desc limit 40")
out.close()
PY
  true
)

step "compare with the published pack"
# FORCE_PUBLISH=true (manual run) publishes even when the build is smaller.
mkdir -p "$WORK/prev"
if gh release download "$DATA_TAG" -p stats.json -D "$WORK/prev" --clobber 2>/dev/null; then
  if ! python3 pipeline/check_regression.py "$WORK/prev/stats.json" "$OUT/stats.json"; then
    if [ "${FORCE_PUBLISH:-false}" = "true" ]; then
      echo "publishing anyway: FORCE_PUBLISH is set"
    else
      echo "ERROR: not publishing; the published pack stays as it is"
      exit 1
    fi
  fi
else
  echo "no published pack to compare with"
  # the first pack of an area has nothing to be compared with: at least the address register must be in it
  if ! python3 -c "import json, sys; sys.exit(0 if json.load(open(sys.argv[1])).get('nar_addresses', 0) > 0 else 1)" "$OUT/stats.json"; then
    echo "ERROR: not publishing a first pack without the address register"
    exit 1
  fi
fi

step "publish release '$DATA_TAG' ($VERSION)"
if ! gh release view "$DATA_TAG" >/dev/null 2>&1; then
  gh release create "$DATA_TAG" --title "$DATA_TITLE" --latest=false \
    --notes "Offline data pack for the app ($AREA): vector tiles, the search database and the road graph. Rebuilt automatically; the app downloads these files itself."
fi
gh release upload "$DATA_TAG" "$OUT/calgary.pmtiles" "$OUT/search.db.gz" "$OUT/routing.tar.gz" "$OUT/valhalla.json" "$OUT/stats.json" --clobber
gh release upload "$DATA_TAG" "$OUT/manifest.json" --clobber   # last: the app trusts the manifest
echo "published data pack $VERSION ($AREA)"
