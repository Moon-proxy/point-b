#!/usr/bin/env python3
"""Generate the map style (MapLibre style JSON) for Point B.

The style targets the OpenMapTiles schema produced by Planetiler. It is written
as code rather than by hand because roads need the same set of layers three
times (tunnel / ground / bridge) for every road class.

    python3 tools/make_style.py            # writes app/src/main/assets/style.json and style-dark.json

Placeholders replaced by the app at runtime:
    __TILES__   -> pmtiles://file:///.../calgary.pmtiles
    __GLYPHS__  -> asset://fonts/{fontstack}/{range}.pbf
"""

import json
import os
import sys

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "assets", "style.json")

REG = ["NotoSans-Regular"]
MED = ["NotoSans-Medium"]

# ------------------------------------------------------------ palette -------
LAND = "#f4f0e8"
RESIDENTIAL = "#f1ede4"
COMMERCIAL = "#f3eae6"
INDUSTRIAL = "#ebe8e2"
EDU = "#f1ebd9"
HOSPITAL = "#f7e4e1"
GRASS = "#d5e9c6"
WOOD = "#c9e0b9"
PARK = "#cfe7bf"
PITCH = "#c6e2b4"
CEMETERY = "#dbe5d2"
SAND = "#f1e7c6"
WATER = "#a9d2f0"
BUILDING = "#e4dfd5"
BUILDING_LINE = "#cfc9bc"
BUILDING_3D = "#ece7dd"
AERO = "#e2dfd8"
RAIL = "#b4afa7"
LRT = "#d24a40"
PATH = "#d6cab6"

TXT_ROAD = "#5d574d"
TXT_PLACE = "#3c3a36"
TXT_AREA = "#7a7468"
TXT_WATER = "#3f7cab"
TXT_PARK = "#4d7f3c"
TXT_HOUSE = "#8d8578"
HALO = "#ffffff"


def zexp(base, *stops):
    return ["interpolate", ["exponential", base], ["zoom"], *stops]


def zlin(*stops):
    return ["interpolate", ["linear"], ["zoom"], *stops]


def cls(*names):
    if len(names) == 1:
        return ["==", ["get", "class"], names[0]]
    return ["match", ["get", "class"], list(names), True, False]


def sub(*names):
    if len(names) == 1:
        return ["==", ["get", "subclass"], names[0]]
    return ["match", ["get", "subclass"], list(names), True, False]


IS_LINE = ["match", ["geometry-type"], ["LineString", "MultiLineString"], True, False]
IS_POLY = ["match", ["geometry-type"], ["Polygon", "MultiPolygon"], True, False]
NOT_RAMP = ["!=", ["get", "ramp"], 1]
IS_RAMP = ["==", ["get", "ramp"], 1]
NAME = ["coalesce", ["get", "name:latin"], ["get", "name"]]

layers = []


def add(**layer):
    # python-friendly keys: source_layer -> source-layer
    out = {}
    for k, v in layer.items():
        out[k.replace("_", "-") if k in ("source_layer",) else k] = v
    if "source" not in out and out.get("type") != "background":
        out["source"] = "omt"
    layers.append(out)


# --------------------------------------------------------- base polygons ----
add(id="background", type="background", paint={"background-color": LAND})

add(id="landuse-residential", type="fill", source_layer="landuse", maxzoom=16,
    filter=cls("residential", "suburb", "neighbourhood", "quarter"),
    paint={"fill-color": RESIDENTIAL})
add(id="landuse-commercial", type="fill", source_layer="landuse",
    filter=cls("commercial", "retail"),
    paint={"fill-color": COMMERCIAL})
add(id="landuse-industrial", type="fill", source_layer="landuse",
    filter=cls("industrial", "garages", "railway", "quarry", "dam"),
    paint={"fill-color": INDUSTRIAL})
add(id="landuse-edu", type="fill", source_layer="landuse",
    filter=cls("school", "university", "college", "kindergarten", "library"),
    paint={"fill-color": EDU})
add(id="landuse-hospital", type="fill", source_layer="landuse",
    filter=cls("hospital"), paint={"fill-color": HOSPITAL})
add(id="landuse-cemetery", type="fill", source_layer="landuse",
    filter=cls("cemetery"), paint={"fill-color": CEMETERY})

add(id="landcover-grass", type="fill", source_layer="landcover",
    filter=cls("grass", "farmland"),
    paint={"fill-color": ["match", ["get", "subclass"],
                          ["park", "garden", "recreation_ground", "village_green", "golf_course"], PARK,
                          ["farmland", "farm", "orchard", "vineyard", "plant_nursery"], "#eef0dc",
                          GRASS],
           "fill-opacity": zlin(8, 0.6, 12, 1)})
add(id="landcover-wood", type="fill", source_layer="landcover",
    filter=cls("wood"), paint={"fill-color": WOOD, "fill-opacity": zlin(8, 0.6, 12, 1)})
add(id="landcover-wetland", type="fill", source_layer="landcover",
    filter=cls("wetland"), paint={"fill-color": "#cfe3d8"})
add(id="landcover-sand", type="fill", source_layer="landcover",
    filter=cls("sand"), paint={"fill-color": SAND})
add(id="park", type="fill", source_layer="park",
    filter=IS_POLY, paint={"fill-color": PARK, "fill-opacity": 0.55})
add(id="landuse-pitch", type="fill", source_layer="landuse", minzoom=13,
    filter=cls("pitch", "stadium", "playground", "track"),
    paint={"fill-color": PITCH, "fill-outline-color": "#b3d3a0"})

add(id="waterway", type="line", source_layer="waterway",
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": WATER,
           "line-width": zexp(1.4,
                              8, ["match", ["get", "class"], "river", 1.2, "canal", 0.6, 0.3],
                              14, ["match", ["get", "class"], "river", 4, "canal", 2.5, 1.5],
                              18, ["match", ["get", "class"], "river", 14, "canal", 8, 5])})
add(id="water", type="fill", source_layer="water",
    paint={"fill-color": WATER})

add(id="aeroway-area", type="fill", source_layer="aeroway", minzoom=10,
    filter=["all", IS_POLY, cls("aerodrome", "apron", "helipad", "heliport")],
    paint={"fill-color": AERO, "fill-opacity": zlin(10, 0.4, 13, 0.9)})
add(id="aeroway-taxiway", type="line", source_layer="aeroway", minzoom=11,
    filter=["all", IS_LINE, cls("taxiway")],
    layout={"line-cap": "round"},
    paint={"line-color": "#cfcbc3", "line-width": zexp(1.5, 11, 0.6, 15, 6, 18, 24)})
add(id="aeroway-runway", type="line", source_layer="aeroway", minzoom=10,
    filter=["all", IS_LINE, cls("runway")],
    paint={"line-color": "#c6c2ba", "line-width": zexp(1.5, 10, 1.5, 14, 14, 18, 110)})

# pedestrian squares, piers, bridge decks that are mapped as areas
add(id="road-area", type="fill", source_layer="transportation", minzoom=13,
    filter=["all", IS_POLY, ["!=", ["get", "brunnel"], "tunnel"]],
    paint={"fill-color": "#f9f6ef", "fill-outline-color": "#dcd6ca"})

# ---------------------------------------------------------------- roads -----
# name, filter, minzoom, fill colour, casing colour, width stops (zoom, px, ...)
ROADS = [
    ("service", ["all", cls("service"), ["!=", ["get", "service"], "parking_aisle"]], 14,
     "#ffffff", "#e0dace", (14, 0.6, 16, 2.4, 18, 7, 20, 18)),
    ("aisle", ["all", cls("service"), ["==", ["get", "service"], "parking_aisle"]], 16,
     "#fbf9f4", "#e4dfd4", (16, 1.2, 18, 4.5, 20, 12)),
    ("minor", cls("minor", "busway"), 12,
     "#ffffff", "#dad4c8", (12, 0.5, 14, 2.0, 16, 6, 18, 15, 20, 36)),
    ("tertiary", cls("tertiary"), 11,
     "#ffffff", "#d5cfc2", (11, 0.6, 14, 3.2, 16, 8, 18, 19, 20, 42)),
    ("secondary", cls("secondary"), 10,
     "#fffbe6", "#d9cba2", (10, 0.7, 14, 3.8, 16, 9, 18, 21, 20, 46)),
    ("ramp", ["all", cls("motorway", "trunk", "primary"), IS_RAMP], 11,
     "#ffe7a3", "#dfb968", (11, 0.6, 14, 2.8, 16, 7, 18, 16, 20, 36)),
    ("primary", ["all", cls("primary"), NOT_RAMP], 8,
     "#ffeaa8", "#dfc07a", (8, 0.6, 12, 2.2, 14, 4.6, 16, 10.5, 18, 24, 20, 52)),
    ("trunk", ["all", cls("trunk"), NOT_RAMP], 6,
     "#ffd98a", "#e0aa52", (6, 0.6, 10, 1.6, 12, 2.8, 14, 5.6, 16, 12, 18, 27, 20, 58)),
    ("motorway", ["all", cls("motorway"), NOT_RAMP], 5,
     "#ffcd75", "#dd9c41", (5, 0.6, 10, 1.9, 12, 3.2, 14, 6.2, 16, 13, 18, 29, 20, 62)),
]


def casing_extra(z):
    # casing is the fill width plus a hairline that grows a little with zoom
    return 1.2 if z < 13 else (2.0 if z < 17 else 3.0)


def road_layers(group):
    """group: 'tunnel' | 'ground' | 'bridge'"""
    if group == "tunnel":
        g = ["==", ["get", "brunnel"], "tunnel"]
    elif group == "bridge":
        g = ["==", ["get", "brunnel"], "bridge"]
    else:
        g = ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!=", ["get", "brunnel"], "bridge"]]

    for name, flt, minz, fill, casing, stops in ROADS:
        cstops = []
        for i in range(0, len(stops), 2):
            cstops += [stops[i], stops[i + 1] + casing_extra(stops[i])]
        paint = {"line-color": casing, "line-width": zexp(1.4, *cstops)}
        if group == "tunnel":
            paint["line-dasharray"] = [0.6, 0.4]
            paint["line-opacity"] = 0.7
        add(id=f"{group}-{name}-casing", type="line", source_layer="transportation",
            minzoom=max(minz, 11 if name in ("minor", "tertiary", "service", "aisle") else minz),
            filter=["all", IS_LINE, g, flt],
            layout={"line-cap": "butt" if group != "ground" else "round", "line-join": "round"},
            paint=paint)
    for name, flt, minz, fill, casing, stops in ROADS:
        paint = {"line-color": fill, "line-width": zexp(1.4, *stops)}
        if group == "tunnel":
            paint["line-opacity"] = 0.55
        add(id=f"{group}-{name}", type="line", source_layer="transportation", minzoom=minz,
            filter=["all", IS_LINE, g, flt],
            layout={"line-cap": "round", "line-join": "round"},
            paint=paint)


def path_and_rail(group):
    if group == "tunnel":
        g = ["==", ["get", "brunnel"], "tunnel"]
        op = 0.45
    elif group == "bridge":
        g = ["==", ["get", "brunnel"], "bridge"]
        op = 1.0
    else:
        g = ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!=", ["get", "brunnel"], "bridge"]]
        op = 1.0
    if group == "bridge":
        add(id="bridge-path-casing", type="line", source_layer="transportation", minzoom=15,
            filter=["all", IS_LINE, g, cls("path", "pedestrian")],
            paint={"line-color": "#d9d2c4", "line-width": zexp(1.4, 15, 3, 18, 7, 20, 14)})
        add(id="bridge-path-deck", type="line", source_layer="transportation", minzoom=15,
            filter=["all", IS_LINE, g, cls("path", "pedestrian")],
            paint={"line-color": "#fbf8f2", "line-width": zexp(1.4, 15, 2, 18, 5, 20, 11)})
    add(id=f"{group}-path", type="line", source_layer="transportation", minzoom=15,
        filter=["all", IS_LINE, g, cls("path", "pedestrian", "track")],
        layout={"line-cap": "butt", "line-join": "round"},
        paint={"line-color": ["match", ["get", "subclass"], "cycleway", "#7fa6c9", PATH],
               "line-width": zexp(1.4, 15, 0.6, 17, 1.2, 20, 3.5),
               "line-dasharray": [3, 2], "line-opacity": op})
    add(id=f"{group}-rail", type="line", source_layer="transportation", minzoom=11,
        filter=["all", IS_LINE, g, cls("rail")],
        paint={"line-color": RAIL, "line-width": zexp(1.4, 11, 0.6, 15, 1.6, 19, 4), "line-opacity": op})
    add(id=f"{group}-rail-ties", type="line", source_layer="transportation", minzoom=14,
        filter=["all", IS_LINE, g, cls("rail")],
        paint={"line-color": RAIL, "line-width": zexp(1.4, 14, 2.5, 19, 9),
               "line-dasharray": [0.25, 2.2], "line-opacity": op})
    add(id=f"{group}-lrt", type="line", source_layer="transportation", minzoom=10,
        filter=["all", IS_LINE, g, cls("transit")],
        layout={"line-cap": "round", "line-join": "round"},
        paint={"line-color": LRT, "line-width": zexp(1.4, 10, 1.0, 14, 2.2, 19, 5),
               "line-opacity": 0.5 if group == "tunnel" else 0.9})


path_and_rail("tunnel")
road_layers("tunnel")
path_and_rail("ground")
road_layers("ground")

# -------------------------------------------------------------- buildings ---
add(id="building", type="fill", source_layer="building", minzoom=13, maxzoom=15.3,
    paint={"fill-color": BUILDING, "fill-outline-color": BUILDING_LINE,
           "fill-opacity": zlin(13, 0.0, 13.6, 1, 15.0, 1, 15.3, 0.0)})
# Close-up buildings come in two flavours and the app shows one of them:
# extruded when the camera is tilted, flat when looking straight down (extrusions
# seen from directly above splay outwards and hide the streets between towers).
add(id="building-flat", type="fill", source_layer="building", minzoom=15,
    layout={"visibility": "none"},
    paint={"fill-color": BUILDING, "fill-outline-color": BUILDING_LINE,
           "fill-opacity": zlin(15.0, 0.0, 15.3, 1)})
HEIGHT = ["coalesce", ["get", "render_height"], 5]
add(id="building-3d", type="fill-extrusion", source_layer="building", minzoom=15,
    filter=["!=", ["get", "hide_3d"], True],
    paint={"fill-extrusion-color": ["interpolate", ["linear"], HEIGHT,
                                    0, BUILDING_3D, 40, "#ece7de", 150, "#e6e0d6"],
           "fill-extrusion-height": zlin(15, 0, 15.6, HEIGHT),
           "fill-extrusion-base": zlin(15, 0, 15.6, ["coalesce", ["get", "render_min_height"], 0]),
           "fill-extrusion-opacity": 0.88})
# At night the tall buildings get windows, some of them lit: the walls are drawn with a
# pattern the app paints ("win-0" .. "win-2", picked by the height so that neighbours differ).
# The layer exists in the dark style only (see dark_style below).
LIT_FROM = 13
add(id="building-3d-lit", type="fill-extrusion", source_layer="building", minzoom=15,
    filter=["all", ["!=", ["get", "hide_3d"], True], [">=", HEIGHT, LIT_FROM]],
    paint={"fill-extrusion-pattern": ["match", ["%", ["round", HEIGHT], 3], 0, "win-0", 1, "win-1", "win-2"],
           "fill-extrusion-height": zlin(15, 0, 15.6, HEIGHT),
           "fill-extrusion-base": zlin(15, 0, 15.6, ["coalesce", ["get", "render_min_height"], 0]),
           "fill-extrusion-opacity": 1})
# A roof: a thin slab of its own colour on top of every building, so that a block reads as
# houses with roofs and not as boxes. Costs one more extrusion per building, nothing else.
add(id="building-roof", type="fill-extrusion", source_layer="building", minzoom=15.6,
    filter=["!=", ["get", "hide_3d"], True],
    paint={"fill-extrusion-color": ["step", HEIGHT, "#c9b9a6", 9, "#d9d3c8", 30, "#cfd3d6"],
           "fill-extrusion-height": ["+", HEIGHT, ["step", HEIGHT, 0.9, 9, 0.7, 30, 1.2]],
           "fill-extrusion-base": HEIGHT,
           "fill-extrusion-vertical-gradient": False,
           "fill-extrusion-opacity": 1})
# Trees of the woods, raised by the app around the middle of the screen when the map is tilted.
add(id="trees-3d", type="fill-extrusion", source="trees", minzoom=15.4,
    paint={"fill-extrusion-color": ["match", ["get", "c"], 0, "#7a5a3c", 1, "#5f9a4e", 2, "#6fae5a", 3, "#4f8a47",
                                    "#87bd6e"],
           "fill-extrusion-height": ["get", "h"], "fill-extrusion-base": ["get", "b"],
           "fill-extrusion-vertical-gradient": True, "fill-extrusion-opacity": 1})

# bridges are drawn above buildings so elevated roads stay readable
road_layers("bridge")
path_and_rail("bridge")

# --------------------------------------- road reports and routes of the app ---
# Above roads and buildings, below every label, so street names along the way stay readable.
# Winter road conditions and stretches of roadwork from 511 Alberta (only with the user's key).
add(id="cond-line", type="line", source="roads511", filter=["==", ["get", "kind"], "cond"],
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": ["match", ["get", "level"], 0, "#2f9e44", 1, "#f08c00", 2, "#e03131", "#862e9c"],
           "line-width": zexp(1.4, 7, 2.5, 12, 4.5, 16, 8),
           "line-opacity": ["match", ["get", "level"], 0, 0.45, 0.8]})
add(id="event-line", type="line", source="roads511", filter=["==", ["get", "kind"], "event"],
    layout={"line-join": "round"},
    paint={"line-color": ["match", ["get", "what"], "closure", "#c92a2a", "#e8590c"],
           "line-width": zexp(1.4, 9, 3, 14, 5, 18, 9), "line-dasharray": [1.5, 1.2]})

IS_ROUTE_LINE = ["all", ["==", ["geometry-type"], "LineString"], ["!=", ["get", "kind"], "alt"]]
IS_OTHER_ROUTE = ["==", ["get", "kind"], "alt"]
# the routes not chosen: paler, under the chosen one
add(id="route-alt-casing", type="line", source="route", filter=IS_OTHER_ROUTE,
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": "#7186b8", "line-width": zexp(1.4, 9, 5, 14, 9, 18, 16)})
add(id="route-alt-line", type="line", source="route", filter=IS_OTHER_ROUTE,
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": "#b9c6e6", "line-width": zexp(1.4, 9, 3, 14, 6, 18, 12)})
add(id="route-casing", type="line", source="route", filter=IS_ROUTE_LINE,
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": "#1b43b8", "line-width": zexp(1.4, 9, 5, 14, 9, 18, 16)})
add(id="route-line", type="line", source="route", filter=IS_ROUTE_LINE,
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": "#4b7bff", "line-width": zexp(1.4, 9, 3, 14, 6, 18, 12)})
# During a trip the line is in two pieces: "route" holds what is far ahead, and "routehead" the
# stretch from the car to it, redrawn as the car moves, so the line behind the car disappears.
add(id="routehead-casing", type="line", source="routehead",
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": "#1b43b8", "line-width": zexp(1.4, 9, 5, 14, 9, 18, 16)})
add(id="routehead-line", type="line", source="routehead",
    layout={"line-cap": "round", "line-join": "round"},
    paint={"line-color": "#4b7bff", "line-width": zexp(1.4, 9, 3, 14, 6, 18, 12)})

# ------------------------------------------------------------------ labels --
add(id="waterway-name", type="symbol", source_layer="waterway", minzoom=13,
    filter=["has", "name"],
    layout={"symbol-placement": "line", "text-field": NAME, "text-font": REG,
            "text-size": zlin(13, 11, 18, 14), "symbol-spacing": 400, "text-letter-spacing": 0.1},
    paint={"text-color": TXT_WATER, "text-halo-color": HALO, "text-halo-width": 1.2})
add(id="water-name", type="symbol", source_layer="water_name", minzoom=11,
    layout={"text-field": NAME, "text-font": REG, "text-size": zlin(11, 11, 16, 14),
            "text-max-width": 7, "text-letter-spacing": 0.05},
    paint={"text-color": TXT_WATER, "text-halo-color": HALO, "text-halo-width": 1.2})

# House numbers come from the app's own address database (source "hnum"): it knows the
# civic addresses of the towns and villages too, where OpenStreetMap has none.
add(id="housenumber", type="symbol", source="hnum", minzoom=16.2,
    layout={"text-field": ["get", "n"], "text-font": REG,
            "text-size": zlin(16.2, 9.5, 19, 12.5), "text-padding": 3},
    paint={"text-color": TXT_HOUSE, "text-halo-color": "#f7f4ee", "text-halo-width": 1.2})

ROAD_LABELS = [
    ("minor", cls("minor", "service", "busway"), 15, (15, 10, 18, 13)),
    ("mid", cls("tertiary", "secondary"), 13, (13, 10, 18, 14)),
    ("major", cls("primary", "trunk", "motorway"), 11, (11, 10, 14, 12, 18, 15)),
]
for name, flt, minz, size in ROAD_LABELS:
    add(id=f"road-name-{name}", type="symbol", source_layer="transportation_name", minzoom=minz,
        filter=["all", flt, ["has", "name"]],
        layout={"symbol-placement": "line", "text-field": NAME, "text-font": REG if name == "minor" else MED,
                "text-size": zlin(*size), "symbol-spacing": 350, "text-max-angle": 30,
                "text-letter-spacing": 0.02},
        paint={"text-color": TXT_ROAD, "text-halo-color": HALO, "text-halo-width": 1.6})

add(id="road-ref", type="symbol", source_layer="transportation_name", minzoom=9, maxzoom=14,
    filter=["all", cls("motorway", "trunk", "primary"), ["has", "ref"], ["<=", ["coalesce", ["get", "ref_length"], 99], 4]],
    layout={"symbol-placement": "line", "text-field": ["get", "ref"], "text-font": MED,
            "text-size": 10.5, "symbol-spacing": 500, "text-rotation-alignment": "viewport"},
    paint={"text-color": "#7a5a1e", "text-halo-color": "#fff6dc", "text-halo-width": 2})

add(id="park-name", type="symbol", source_layer="poi", minzoom=13, maxzoom=14.5,
    filter=["all", cls("park"), ["has", "name"], ["<=", ["coalesce", ["get", "rank"], 99], 12]],
    layout={"text-field": NAME, "text-font": REG, "text-size": 11.5, "text-max-width": 7, "text-padding": 6},
    paint={"text-color": TXT_PARK, "text-halo-color": HALO, "text-halo-width": 1.3})

add(id="airport-name", type="symbol", source_layer="aerodrome_label", minzoom=9, maxzoom=15,
    layout={"text-field": ["case", ["has", "iata"],
                           ["concat", NAME, " (", ["get", "iata"], ")"], NAME],
            "text-font": MED, "text-size": zlin(9, 10.5, 14, 13), "text-max-width": 8},
    paint={"text-color": "#5a5f8a", "text-halo-color": HALO, "text-halo-width": 1.4})

add(id="place-neighbourhood", type="symbol", source_layer="place", minzoom=12.5, maxzoom=16.5,
    filter=cls("neighbourhood", "quarter"),
    layout={"text-field": NAME, "text-font": REG, "text-size": zlin(12.5, 10, 16, 13),
            "text-transform": "uppercase", "text-letter-spacing": 0.12, "text-max-width": 7, "text-padding": 8},
    paint={"text-color": TXT_AREA, "text-halo-color": HALO, "text-halo-width": 1.4})
add(id="place-suburb", type="symbol", source_layer="place", minzoom=10.5, maxzoom=15.5,
    filter=cls("suburb"),
    layout={"text-field": NAME, "text-font": MED, "text-size": zlin(10.5, 10, 15, 14),
            "text-transform": "uppercase", "text-letter-spacing": 0.1, "text-max-width": 7, "text-padding": 6},
    paint={"text-color": TXT_AREA, "text-halo-color": HALO, "text-halo-width": 1.5})
add(id="place-village", type="symbol", source_layer="place", minzoom=9, maxzoom=15,
    filter=cls("village", "hamlet"),
    layout={"text-field": NAME, "text-font": REG, "text-size": zlin(9, 10, 14, 13), "text-max-width": 7},
    paint={"text-color": TXT_PLACE, "text-halo-color": HALO, "text-halo-width": 1.5})
add(id="place-town", type="symbol", source_layer="place", minzoom=6, maxzoom=14,
    filter=cls("town"),
    layout={"text-field": NAME, "text-font": MED, "text-size": zlin(6, 10, 12, 15), "text-max-width": 7},
    paint={"text-color": TXT_PLACE, "text-halo-color": HALO, "text-halo-width": 1.6})
add(id="place-city", type="symbol", source_layer="place", minzoom=3, maxzoom=12.5,
    filter=cls("city"),
    layout={"text-field": NAME, "text-font": MED, "text-size": zlin(4, 12, 11, 20), "text-max-width": 7},
    paint={"text-color": TXT_PLACE, "text-halo-color": HALO, "text-halo-width": 1.8})

# ------------------------------------------------- app-driven overlays ------
EMPTY = {"type": "FeatureCollection", "features": []}

add(id="me-accuracy", type="fill", source="me", filter=["==", ["get", "kind"], "accuracy"],
    paint={"fill-color": "#1a73e8", "fill-opacity": 0.12})
add(id="me-dot-halo", type="circle", source="me", filter=["==", ["get", "kind"], "dot"],
    paint={"circle-radius": 10, "circle-color": "#ffffff", "circle-opacity": 0.95,
           "circle-pitch-alignment": "map"})
add(id="me-dot", type="circle", source="me", filter=["==", ["get", "kind"], "dot"],
    paint={"circle-radius": 6.5, "circle-color": "#1a73e8", "circle-pitch-alignment": "map"})
# during a trip the position is an arrow that points along the way
add(id="me-nav", type="symbol", source="me", filter=["==", ["get", "kind"], "nav"],
    layout={"icon-image": "nav-puck", "icon-rotate": ["get", "brg"], "icon-rotation-alignment": "map",
            "icon-pitch-alignment": "map", "icon-allow-overlap": True, "icon-ignore-placement": True})

# Organisations: a small dot for every one of them, and on top an icon with the name
# wherever there is room (icons are images "g-<group>" that the app draws at start).
add(id="poi-dot", type="circle", source="pois",
    paint={"circle-radius": zlin(13, 2.2, 16, 3.0, 19, 4.0),
           "circle-color": ["coalesce", ["get", "color"], "#868e96"],
           "circle-stroke-color": "#ffffff", "circle-stroke-width": 1.1})
add(id="poi-icon", type="symbol", source="pois",
    layout={"icon-image": ["concat", "g-", ["get", "grp"]],
            "icon-size": zlin(13, 0.62, 16, 0.8, 18.5, 1.0), "icon-padding": 1,
            "text-field": ["get", "name"], "text-font": MED, "text-size": zlin(13, 10.5, 17, 12),
            "text-anchor": "top", "text-offset": [0, 1.05], "text-max-width": 8, "text-padding": 4,
            "text-optional": True,
            "symbol-sort-key": ["-", 20, ["coalesce", ["get", "rank"], 1]]},
    paint={"text-color": ["coalesce", ["get", "color"], "#495057"],
           "text-halo-color": HALO, "text-halo-width": 1.5})

# Everything a search by name has found ("show all on the map").
add(id="found-dot", type="circle", source="found",
    paint={"circle-radius": zlin(9, 4.5, 13, 6.5, 17, 8.5), "circle-color": "#e03131",
           "circle-stroke-color": "#ffffff", "circle-stroke-width": zlin(9, 1.4, 14, 2.2)})
add(id="found-label", type="symbol", source="found", minzoom=12.5,
    layout={"text-field": ["get", "name"], "text-font": MED, "text-size": zlin(12.5, 10.5, 17, 12.5),
            "text-anchor": "top", "text-offset": [0, 0.8], "text-max-width": 8, "text-padding": 3},
    paint={"text-color": "#c92a2a", "text-halo-color": HALO, "text-halo-width": 1.6})

# Starred places.
add(id="fav-icon", type="symbol", source="fav", minzoom=8,
    layout={"icon-image": "t-fav", "icon-size": zlin(8, 0.6, 13, 0.9, 17, 1.1),
            "icon-allow-overlap": True, "icon-ignore-placement": True})

# Enforcement cameras (red light, speed).
add(id="enf-icon", type="symbol", source="enf", minzoom=11,
    layout={"icon-image": ["match", ["get", "kind"], "red", "t-enf-red", "t-enf"],
            "icon-size": zlin(11, 0.6, 15, 0.95, 18, 1.1),
            "icon-allow-overlap": True, "icon-ignore-placement": True})

# Live road information fetched by the app: traffic cameras and current incidents.
add(id="cam-icon", type="symbol", source="traffic", minzoom=11.5, filter=["==", ["get", "kind"], "cam"],
    layout={"icon-image": "t-cam", "icon-size": zlin(11.5, 0.7, 15, 1.0),
            "icon-allow-overlap": True, "icon-ignore-placement": True})
add(id="inc-icon", type="symbol", source="traffic", filter=["==", ["get", "kind"], "inc"],
    layout={"icon-image": ["get", "icon"], "icon-size": zlin(9, 0.75, 14, 1.0),
            "icon-allow-overlap": True, "icon-ignore-placement": True})

# Traffic lights along the route; they thin out among themselves when the map is zoomed out.
IS_ROUTE_END = ["match", ["get", "kind"], ["a", "b"], True, False]
add(id="route-signal", type="symbol", source="route", filter=["==", ["get", "kind"], "sig"],
    layout={"icon-image": "t-sig", "icon-size": zlin(10, 0.55, 14, 0.8, 17, 1.0), "icon-padding": 0,
            "icon-ignore-placement": True})

add(id="route-stop", type="symbol", source="route", filter=["==", ["get", "kind"], "stop"], minzoom=12,
    layout={"icon-image": "t-stop", "icon-size": zlin(12, 0.5, 15, 0.8, 17, 1.0), "icon-padding": 0,
            "icon-allow-overlap": True, "icon-ignore-placement": True})

# Ends of the route: A and B.
add(id="route-end", type="circle", source="route", filter=IS_ROUTE_END,
    paint={"circle-radius": 11, "circle-color": ["match", ["get", "kind"], "a", "#2f9e44", "#e03131"],
           "circle-stroke-color": "#ffffff", "circle-stroke-width": 2.5})
# time and traffic lights of every offered route, next to its line (images drawn by the app)
add(id="route-label", type="symbol", source="route", filter=["==", ["get", "kind"], "label"],
    layout={"icon-image": ["get", "img"], "icon-allow-overlap": True, "icon-ignore-placement": True,
            "symbol-sort-key": ["get", "order"]})
add(id="route-end-label", type="symbol", source="route", filter=IS_ROUTE_END,
    layout={"text-field": ["match", ["get", "kind"], "a", "A", "B"], "text-font": MED, "text-size": 13,
            "text-allow-overlap": True, "text-ignore-placement": True},
    paint={"text-color": "#ffffff"})

# The selected place.
add(id="sel-halo", type="circle", source="sel",
    paint={"circle-radius": 21, "circle-color": "#e03131", "circle-opacity": 0.22})
add(id="sel-icon", type="symbol", source="sel",
    layout={"icon-image": ["concat", "g-", ["get", "grp"]], "icon-size": 1.3,
            "icon-allow-overlap": True, "icon-ignore-placement": True,
            "text-field": ["get", "name"], "text-font": MED, "text-size": 13.5, "text-anchor": "top",
            "text-offset": [0, 1.35], "text-max-width": 9, "text-allow-overlap": True,
            "text-ignore-placement": True},
    paint={"text-color": "#c92a2a", "text-halo-color": HALO, "text-halo-width": 2})

# Entrances of the selected place's building. The app animates "entr-pulse" (radius, opacity)
# and "entr-arrow" (icon-translate) for the entrance to use; the other doors are plain dots.
ENTR = "#0ca678"
IS_MAIN_DOOR = ["==", ["get", "primary"], 1]
add(id="entr-pulse", type="circle", source="entr", filter=IS_MAIN_DOOR,
    paint={"circle-radius": 10, "circle-color": ENTR, "circle-opacity": 0.0,
           "circle-stroke-color": ENTR, "circle-stroke-width": 2, "circle-stroke-opacity": 0.0,
           "circle-pitch-alignment": "map"})
add(id="entr-dot", type="circle", source="entr",
    paint={"circle-radius": ["case", IS_MAIN_DOOR, 6, 4], "circle-color": ENTR,
           "circle-stroke-color": "#ffffff", "circle-stroke-width": ["case", IS_MAIN_DOOR, 2.2, 1.5],
           "circle-pitch-alignment": "map"})
add(id="entr-arrow", type="symbol", source="entr", filter=IS_MAIN_DOOR,
    layout={"icon-image": "entr-arrow", "icon-anchor": "top", "icon-rotate": ["get", "brg"],
            "icon-rotation-alignment": "map", "icon-pitch-alignment": "map",
            "icon-allow-overlap": True, "icon-ignore-placement": True},
    paint={"icon-translate-anchor": "map"})
add(id="entr-label", type="symbol", source="entr", filter=IS_MAIN_DOOR,
    layout={"text-field": ["get", "label"], "text-font": MED, "text-size": 12.5,
            "text-variable-anchor": ["left", "right", "bottom", "top"], "text-radial-offset": 1.1,
            "text-allow-overlap": True, "text-ignore-placement": True},
    paint={"text-color": "#087f5b", "text-halo-color": HALO, "text-halo-width": 2})

style = {
    "version": 8,
    "name": "Point B",
    "glyphs": "__GLYPHS__",
    # soft, even light: building walls only slightly darker than the roofs
    "light": {"anchor": "viewport", "color": "#ffffff", "intensity": 0.18},
    "sources": {
        "omt": {"type": "vector", "url": "__TILES__"},
        "pois": {"type": "geojson", "data": EMPTY},
        "sel": {"type": "geojson", "data": EMPTY},
        "me": {"type": "geojson", "data": EMPTY},
        "route": {"type": "geojson", "data": EMPTY},
        "entr": {"type": "geojson", "data": EMPTY},
        "traffic": {"type": "geojson", "data": EMPTY},
        "roads511": {"type": "geojson", "data": EMPTY},
        "hnum": {"type": "geojson", "data": EMPTY},
        "found": {"type": "geojson", "data": EMPTY},
        "enf": {"type": "geojson", "data": EMPTY},
        "fav": {"type": "geojson", "data": EMPTY},
        "routehead": {"type": "geojson", "data": EMPTY},
        "trees": {"type": "geojson", "data": EMPTY},
    },
    "layers": layers,
}


# --------------------------------------------------------- dark variant -----
# The night style is the same set of layers with the base-map colours swapped.
DARK = {
    "#f4f0e8": "#1a1d21", "#f1ede4": "#1d2025", "#f3eae6": "#211f24", "#ebe8e2": "#1f2023",
    "#f1ebd9": "#22211d", "#f7e4e1": "#261e20", "#dbe5d2": "#1c231e", "#eef0dc": "#1d231c",
    "#d5e9c6": "#1c2a1f", "#cfe7bf": "#1a2c1f", "#c9e0b9": "#18291d", "#cfe3d8": "#19282a",
    "#f1e7c6": "#2a271c", "#c6e2b4": "#1d3122", "#b3d3a0": "#2a4530", "#a9d2f0": "#0f2a44",
    "#e4dfd5": "#2a2d33", "#cfc9bc": "#3a3e45", "#ece7dd": "#30343b", "#ece7de": "#30343b",
    "#e6e0d6": "#2a2e34", "#e2dfd8": "#23262b", "#cfcbc3": "#33373d", "#c6c2ba": "#3a3e45",
    "#f9f6ef": "#24272c", "#dcd6ca": "#34383e", "#d6cab6": "#4a463e", "#7fa6c9": "#3d6387",
    "#d9d2c4": "#2b2e33", "#fbf8f2": "#2c2f35", "#b4afa7": "#555a61", "#d24a40": "#c0453c",
    # roads: lighter than the land, the main ones in a muted amber
    "#ffffff": "#3b4048", "#fbf9f4": "#30343a", "#fffbe6": "#575241", "#ffeaa8": "#6b5a2c",
    "#ffe7a3": "#66562b", "#ffd98a": "#7a5f26", "#ffcd75": "#8a6420",
    "#e0dace": "#25282d", "#e4dfd4": "#24272c", "#dad4c8": "#26292e", "#d5cfc2": "#282b31",
    "#d9cba2": "#3a372c", "#dfb968": "#473b1c", "#dfc07a": "#4a3f1f", "#e0aa52": "#54401a",
    "#dd9c41": "#5e4416",
    # labels
    "#5d574d": "#b9b3a8", "#3c3a36": "#e3e0da", "#7a7468": "#a39d92", "#3f7cab": "#6ea8d6",
    "#4d7f3c": "#78b064", "#8d8578": "#9a9488", "#7a5a1e": "#f1d38a", "#5a5f8a": "#9aa0d0",
    # roofs and trees
    "#c9b9a6": "#3b3833", "#d9d3c8": "#353940", "#cfd3d6": "#2c3138",
    "#7a5a3c": "#3a2f25", "#5f9a4e": "#234a2b", "#6fae5a": "#2a5631", "#4f8a47": "#1d4026", "#87bd6e": "#2f5f37",
}
DARK_HALO = {"#ffffff": "#15181c", "#f7f4ee": "#1a1d21", "#fff6dc": "#3a3220"}


def dark_style():
    import copy

    def swap(value, table):
        if isinstance(value, str):
            return table.get(value.lower(), value)
        if isinstance(value, list):
            return [swap(v, table) for v in value]
        return value

    out = copy.deepcopy(style)
    out["name"] = "Point B (dark)"
    for layer in out["layers"]:
        if layer["id"] == "building-3d":
            # the tall ones are drawn by the lit layer
            layer["filter"] = ["all", ["!=", ["get", "hide_3d"], True], ["<", HEIGHT, LIT_FROM]]
    for layer in out["layers"]:
        base = layer.get("source", "omt") in ("omt", "hnum", "trees") or layer["type"] == "background"
        paint = layer.get("paint", {})
        for key in list(paint):
            if key == "text-halo-color":
                paint[key] = swap(paint[key], DARK_HALO)
            elif base:
                paint[key] = swap(paint[key], DARK)
    return out


def write(path, what):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(what, fh, ensure_ascii=False, separators=(",", ":"))


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else OUT
    ids = [l["id"] for l in layers]
    dup = {i for i in ids if ids.count(i) > 1}
    if dup:
        sys.exit(f"duplicate layer ids: {dup}")
    night_style = dark_style()
    # windows are lit at night only
    style["layers"] = [l for l in style["layers"] if l["id"] != "building-3d-lit"]
    write(out, style)
    night = out[:-5] + "-dark.json" if out.endswith(".json") else out + "-dark"
    write(night, night_style)
    print(f"{out}: {len(layers)} layers, {os.path.getsize(out)} bytes; {night}")


if __name__ == "__main__":
    main()
