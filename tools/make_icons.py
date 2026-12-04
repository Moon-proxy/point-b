#!/usr/bin/env python3
"""Write app/src/main/assets/icons.json: one pictogram (SVG path, 15x15 box) per place group.

The pictograms are Maki icons (https://github.com/mapbox/maki, CC0 1.0); the ones in use
are kept in tools/maki/. The app draws them in white on a circle of the group's colour.
"""

import json
import os
import sys
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "icons.json")

# place group (pipeline/categories.py) -> Maki icon
ICONS = {
    "transit": "rail-light", "hospital": "hospital", "mall": "clothing-store", "park": "park",
    "grocery": "grocery", "pharmacy": "pharmacy", "fuel": "fuel", "hotel": "lodging",
    "food": "restaurant", "fastfood": "fast-food", "cafe": "cafe", "health": "doctor",
    "bank": "bank", "edu": "school", "gov": "town-hall", "fun": "attraction", "bar": "bar",
    "shop": "shop", "auto": "car-repair", "sport": "fitness-centre", "charging": "charging-station",
    "beauty": "hairdresser", "atm": "bank", "religion": "place-of-worship", "toilets": "toilet",
    "service": "suitcase", "office": "commercial", "other": "circle",
    # not groups: a plain address or a point picked on the map, and search-only results
    "pin": "marker", "area": "marker", "street": "marker",
    # a traffic camera
    "camera": "attraction",
}


def path_of(name):
    root = ET.parse(os.path.join(HERE, "maki", name + ".svg")).getroot()
    parts = [el.attrib["d"] for el in root.iter() if el.tag.endswith("path") and "d" in el.attrib]
    if not parts:
        sys.exit(f"{name}.svg has no path")
    return " ".join(" ".join(p.split()) for p in parts)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else OUT
    data = {"_source": "Maki icons by Mapbox, CC0 1.0", "_box": 15}
    for group, icon in sorted(ICONS.items()):
        data[group] = path_of(icon)
    with open(out, "w", encoding="utf-8") as fh:
        json.dump(data, fh, ensure_ascii=False, indent=0, sort_keys=True)
    print(f"{out}: {len(ICONS)} icons, {os.path.getsize(out)} bytes")


if __name__ == "__main__":
    main()
