#!/usr/bin/env bash
# Temporary: look at remote resources the pipeline is about to depend on.
set -uo pipefail
mkdir -p work/report

echo "=== Maven: routing library versions"
for a in valhalla-mobile valhalla-models valhalla-models-config; do
  echo "--- $a"; curl -fsS --max-time 60 "https://repo1.maven.org/maven2/io/github/rallista/$a/maven-metadata.xml" | grep -E "<version>|<latest>|<release>" | tr -d ' \n'; echo
done
echo "--- osrm-openapi"; curl -fsS --max-time 60 "https://repo1.maven.org/maven2/com/stadiamaps/osrm-openapi/maven-metadata.xml" | grep -E "<version>|<latest>" | tr -d ' \n'; echo
curl -fsS --max-time 60 "https://repo1.maven.org/maven2/io/github/rallista/valhalla-mobile/0.6.1/valhalla-mobile-0.6.1.pom" | grep -E "artifactId|version|scope" | tr -d ' ' | paste -sd' ' | cut -c1-900

echo "=== Valhalla docker image"
for tag in 3.9.2 latest; do
  if docker pull -q "ghcr.io/valhalla/valhalla:$tag" >/dev/null 2>&1; then
    echo "tag $tag: OK"
    docker run --rm "ghcr.io/valhalla/valhalla:$tag" sh -c 'valhalla_build_tiles --version 2>&1 | head -2; which valhalla_build_config valhalla_build_tiles valhalla_build_extract valhalla_build_admins valhalla_build_timezones 2>&1'
  else
    echo "tag $tag: not available"
  fi
done

echo "=== National Address Register (StatCan)"
pip install -q remotezip
python3 - <<'PY'
import collections, csv, datetime, io, sys, urllib.request
from remotezip import RemoteZip

UA = {"User-Agent": "Mozilla/5.0 (compatible; point-b-data-pipeline)"}
base = "https://www150.statcan.gc.ca/n1/pub/46-26-0002/2022001/"
now = datetime.date.today()
url = None
for c in [f"{y}{m:02d}" for y in (now.year, now.year - 1) for m in range(12, 0, -1)]:
    req = urllib.request.Request(base + c + ".zip", method="HEAD", headers=UA)
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            print(c, r.status, "bytes", r.headers.get("Content-Length"), "ranges", r.headers.get("Accept-Ranges"))
            url = base + c + ".zip"
            break
    except Exception as e:
        print(c, "->", repr(e)[:80])
if not url:
    sys.exit("no NAR release found")

with RemoteZip(url, headers=UA) as z:
    infos = z.infolist()
    for i in infos:
        print(f"{i.file_size:>12} {i.compress_size:>12} {i.filename}")
    ab = [i for i in infos if "48" in i.filename and i.filename.lower().endswith(".csv")]
    print("alberta members:", [i.filename for i in ab])
    for i in ab:
        with z.open(i.filename) as raw:
            rd = csv.reader(io.TextIOWrapper(raw, encoding="utf-8-sig", newline=""))
            header = next(rd)
            print("\nFILE", i.filename, "columns:", header)
            idx = {h: n for n, h in enumerate(header)}
            types, dirs, muns, shown = collections.Counter(), collections.Counter(), collections.Counter(), 0
            for n, row in enumerate(rd):
                if n >= 400000:
                    break
                d = dict(zip(header, row))
                if "MAIL_STREET_TYPE" in idx:
                    types[d.get("MAIL_STREET_TYPE", "")] += 1
                    dirs[d.get("MAIL_STREET_DIR", "")] += 1
                    muns[d.get("MAIL_MUN_NAME", "")] += 1
                if shown < 4 and (d.get("MAIL_MUN_NAME", "").upper() == "CALGARY" or "MAIL_MUN_NAME" not in idx):
                    print("ROW", d)
                    shown += 1
            if types:
                print("street types:", types.most_common(140))
                print("street dirs:", dirs.most_common(12))
                print("municipalities:", muns.most_common(25))
PY
echo "=== done"
