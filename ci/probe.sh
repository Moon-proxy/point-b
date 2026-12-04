#!/usr/bin/env bash
# Temporary: read the Calgary Police list of intersection safety cameras.
set -uo pipefail
show() { echo; echo "=== $*"; }
sudo apt-get install -y -qq poppler-utils >/dev/null 2>&1
UA="Mozilla/5.0 (X11; Linux x86_64) point-b-probe"
show "pages that link to the current list"
for u in "https://www.calgary.ca/cps/Pages/Traffic/Speed-on-green-and-red-light-cameras.aspx" \
         "https://www.calgary.ca/cps/traffic/speed-on-green-and-red-light-cameras.html" \
         "https://www.calgary.ca/cps/traffic/photo-radar.html" \
         "https://www.calgary.ca/cps/traffic.html"; do
  code=$(curl -sS -L -A "$UA" --max-time 40 -o /tmp/page.html -w '%{http_code} %{url_effective}' "$u"); echo "$code"
  grep -o -i 'href="[^"]*\.pdf[^"]*"' /tmp/page.html | sort -u | grep -i -E "isc|camera|radar|ate|location" | head -12
done
show "the 2025 list"
for u in "https://www.calgary.ca/content/dam/www/cps/documents/2025_ISC_LocationsList_MediaRelease_20209091.pdf" \
         "https://www.calgary.ca/content/dam/www/cps/documents/2026_ISC_LocationsList_MediaRelease.pdf"; do
  code=$(curl -sS -L -A "$UA" --max-time 60 -o /tmp/list.pdf -w '%{http_code} %{size_download} %{content_type}' "$u"); echo "$u -> $code"
  if head -c 5 /tmp/list.pdf | grep -q "%PDF"; then
    pdfinfo /tmp/list.pdf 2>/dev/null | grep -E "Title|CreationDate|ModDate|Pages"
    pdftotext -layout /tmp/list.pdf - | sed 's/[[:space:]]\+$//' | grep -v '^$'
  fi
done
