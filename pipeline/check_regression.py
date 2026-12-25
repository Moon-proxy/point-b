#!/usr/bin/env python3
"""Refuse to publish a data pack that is clearly worse than the one already published.

usage: check_regression.py <published stats.json> <new stats.json>

Every source except the OSM extract is optional so that a first build can succeed
with whatever is reachable. Once a pack is published, though, a source that
silently disappears (a download hiccup) must not replace good data with less.
Exit code 1 means: keep the published pack.
"""

import json
import sys

# stats key -> human name; a source counts as "was present" when the old value is > 0
SOURCES = {
    "overture_places": "Overture places",
    "licence_places": "City business licences",
    "city_addresses": "City parcel addresses",
    "nar_addresses": "National Address Register (postal codes)",
    "entrances": "Building entrances",
    "signals": "Traffic lights",
    "cameras": "Enforcement cameras",
    "stops": "Stop signs",
    "trees": "Public trees",
    "osm_pois": "OpenStreetMap places",
    "transit_stops": "Public transport stops",
}
TOTALS = {"poi_total": "places", "addr_total": "addresses"}
MAX_DROP = 0.15


def main():
    old = json.load(open(sys.argv[1], encoding="utf-8"))
    new = json.load(open(sys.argv[2], encoding="utf-8"))
    problems = []
    for key, name in SOURCES.items():
        was, now = old.get(key) or 0, new.get(key) or 0
        if was > 0 and now == 0:
            problems.append(f"{name}: {was} in the published pack, none in this build")
    for key, name in TOTALS.items():
        was, now = old.get(key) or 0, new.get(key) or 0
        if was > 0 and now < was * (1 - MAX_DROP):
            problems.append(f"{name}: {was} -> {now} (more than {int(MAX_DROP * 100)}% fewer)")
    for key, name in TOTALS.items():
        print(f"{name}: published {old.get(key)}, this build {new.get(key)}")
    if problems:
        print("this build is worse than the published pack:")
        for p in problems:
            print("  - " + p)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
