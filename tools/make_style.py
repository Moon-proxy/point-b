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

# The edge of the province and of the country: seen when the whole of Alberta is on the screen.
add(id="boundary", type="line", source_layer="boundary", maxzoom=11,
    filter=["all", ["in", ["get", "admin_level"], ["literal", [2, 4]]], ["!=", ["get", "maritime"], 1]],
    layout={"line-join": "round"},
    paint={"line-color": "#a79fb5", "line-width": zlin(3, 0.8, 8, 1.6, 11, 2.2), "line-dasharray": [4, 2.5]})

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
# A building the user has tapped: its outline on the flat map, a glowing block in 3D.
# The plan of a floor, drawn by the app for the building whose plan is open: rooms, halls and
# corridors ("room", "area", "corridor"), walls ("wall") and the names and unit numbers ("label").
ROOMS = ["match", ["get", "kind"], ["room", "area", "corridor"], True, False]
add(id="indoor-fill", type="fill", source="indoor", filter=ROOMS,
    paint={"fill-color": ["match", ["get", "kind"],
                          "corridor", "#f6f3ec",
                          "area", "#efe9de",
                          ["match", ["get", "c"], "food", "#f8d7cc", "service", "#d6e4f2", "shop", "#fbe3c3", "#f3e6d2"]],
           "fill-opacity": 0.96})
add(id="indoor-line", type="line", source="indoor", filter=ROOMS, layout={"line-join": "round"},
    paint={"line-color": "#a8957b", "line-width": zlin(16, 0.6, 20, 1.8)})
add(id="indoor-wall", type="line", source="indoor", filter=["==", ["get", "kind"], "wall"], layout={"line-join": "round"},
    paint={"line-color": "#7d6f5d", "line-width": zlin(16, 1, 20, 3)})
add(id="indoor-label", type="symbol", source="indoor", filter=["==", ["get", "kind"], "label"], minzoom=16,
    layout={"text-field": ["get", "t"], "text-font": REG, "text-size": zlin(16, 10, 20, 14), "text-max-width": 7,
            "text-padding": 1, "text-line-height": 1.1},
    paint={"text-color": "#3b2f20", "text-halo-color": "#fbf7f0", "text-halo-width": 1.2})
# A tapped building: its outline in dashes ("foot"); in 3D also a crown of dashes along the top
# of its walls ("crown") and the dashed outline drawn over the buildings.
FOOT = ["==", ["get", "kind"], "foot"]
add(id="bsel-fill", type="fill", source="bsel", filter=FOOT, layout={"visibility": "none"},
    paint={"fill-color": "#f57c00", "fill-opacity": 0.14})
add(id="bsel-line", type="line", source="bsel", filter=FOOT, layout={"visibility": "none", "line-join": "round"},
    paint={"line-color": "#f57c00", "line-width": zlin(14, 2, 18, 3.5), "line-dasharray": [2, 1.6]})
# The city's own trees on the flat map: a green dot each, the size of a crown.
add(id="trees-2d", type="circle", source="treepts", minzoom=15.5, layout={"visibility": "none"},
    paint={"circle-color": ["match", ["get", "c"], 1, "#5f9a4e", "#6fae5a"],
           "circle-radius": ["interpolate", ["exponential", 2], ["zoom"], 15.5, 1.2, 17, ["get", "r"], 20, ["*", 8, ["get", "r"]]],
           "circle-opacity": 0.75, "circle-pitch-alignment": "map"})
# Bridges lie over the flat buildings, so an elevated road stays readable on the flat map. The
# buildings raised in 3D come after them (and after the traffic the app draws under "building-3d"):
# a tower then hides the roads, bridges and traffic lines behind it, as it does in life.
road_layers("bridge")
path_and_rail("bridge")

# ------------------------------------------------------------- traffic ---
# Traffic from TomTom as data (vector flow tiles), drawn here as lines of our own: on the road,
# as wide as the road is important, the two directions of a two-way road side by side. The app
# switches the layer on when the user has given a key (TrafficFlow.kt adds it to the requests);
# until then nothing is asked of TomTom. "traffic_level" is the speed as a share of the speed
# of the free road. A line of TomTom's runs the way the cars drive, so a positive offset puts
# it on the right, where they drive here.
FLOW_LEVEL = ["to-number", ["coalesce", ["get", "traffic_level"], 1]]
FLOW_SLOW, FLOW_JAM, FLOW_STILL = 0.75, 0.45, 0.2
FLOW_COLORS = ("#2fb344", "#f59f00", "#e03131", "#8b1a1a")       # free, slow, jam, standing
FLOW_BIG = ["Motorway", "International road", "Major road"]
FLOW_MID = ["Secondary road", "Connecting road", "Major local road"]
FLOW_ROAD = ["match", ["get", "road_type"], FLOW_BIG, 1.0, FLOW_MID, 0.8, 0.6]
FLOW_ONE_SIDE = ["==", ["get", "traffic_road_coverage"], "one_side"]
FLOW_WIDE = ["*", FLOW_ROAD, ["case", FLOW_ONE_SIDE, 0.6, 1.0]]
FLOW_ASIDE = ["*", FLOW_ROAD, ["case", FLOW_ONE_SIDE, ["case", ["has", "left_hand_traffic"], -0.38, 0.38], 0]]


def flow_by_zoom(factor):
    return ["interpolate", ["exponential", 1.5], ["zoom"],
            9, ["*", 1.8, factor], 13, ["*", 3.6, factor], 16, ["*", 8.5, factor], 18, ["*", 16, factor]]


add(id="flow-line", type="line", source="flowv", source_layer="Traffic flow", minzoom=9,
    layout={"visibility": "none", "line-join": "round"},
    paint={"line-color": ["case", ["has", "road_closure"], "#5c5f66",
                          ["<", FLOW_LEVEL, FLOW_STILL], FLOW_COLORS[3],
                          ["<", FLOW_LEVEL, FLOW_JAM], FLOW_COLORS[2],
                          ["<", FLOW_LEVEL, FLOW_SLOW], FLOW_COLORS[1],
                          FLOW_COLORS[0]],
           "line-width": flow_by_zoom(FLOW_WIDE), "line-offset": flow_by_zoom(FLOW_ASIDE),
           "line-opacity": 0.9})

HEIGHT = ["coalesce", ["get", "render_height"], 5]
# A building keeps its true height at every zoom: it does not grow as the map comes closer.
# Coming closer, the raised buildings show through the flat ones (RISE) and take their place.
RISE = zlin(15.0, 0.0, 15.3, 1.0)
add(id="building-3d", type="fill-extrusion", source_layer="building", minzoom=15,
    filter=["!=", ["get", "hide_3d"], True],
    paint={"fill-extrusion-color": ["interpolate", ["linear"], HEIGHT,
                                    0, "#c3baae", 12, "#cdc6ba", 40, "#d6d0c6", 150, "#d2cec7"],
           "fill-extrusion-height": HEIGHT,
           "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
           "fill-extrusion-opacity": RISE})
# At night the tall buildings get windows, some of them lit: the walls are drawn with a
# pattern the app paints ("win-0" .. "win-2", picked by the height so that neighbours differ).
# The layer exists in the dark style only (see dark_style below).
LIT_FROM = 13
add(id="building-3d-lit", type="fill-extrusion", source_layer="building", minzoom=15,
    filter=["all", ["!=", ["get", "hide_3d"], True], [">=", HEIGHT, LIT_FROM]],
    paint={"fill-extrusion-pattern": ["match", ["%", ["round", HEIGHT], 3], 0, "win-0", 1, "win-1", "win-2"],
           "fill-extrusion-height": HEIGHT,
           "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
           "fill-extrusion-opacity": RISE})
# A roof: a thin slab of its own colour on top of every building, so that a block reads as
# houses with roofs and not as boxes. Costs one more extrusion per building, nothing else.
add(id="building-roof", type="fill-extrusion", source_layer="building", minzoom=15,
    filter=["!=", ["get", "hide_3d"], True],
    paint={"fill-extrusion-color": ["step", HEIGHT, "#d2ccc3", 9, "#e2ddd4", 30, "#dfe2e4"],
           "fill-extrusion-height": ["+", HEIGHT, ["step", HEIGHT, 0.9, 9, 0.7, 30, 1.2]],
           "fill-extrusion-base": HEIGHT,
           "fill-extrusion-vertical-gradient": False,
           "fill-extrusion-opacity": RISE})
# Pitched roofs of houses: the app builds each as a few steps over the walls (a ridge along the
# longer side, or hipped), in one of the usual shingle colours.
# Houses near the middle of the screen are built by the app (Roofs.kt): walls of their own
# colour and a roof of narrow strips. "p" is the paint: 0..7 a wall, 10 + colour * 3 + shade a
# slope of a roof (shade 0 in the sun, 1 across it, 2 away from it).
HOUSE_WALLS = ["#efe9dc", "#e4dac7", "#dbd9d4", "#bdbbb7", "#a2a09c", "#e3b9ad", "#bc9684", "#ccd5d9"]
HOUSE_ROOFS = ["#7e8084", "#b9bbbe", "#9a8574", "#62749a", "#9a585f", "#668570"]


def tint(colour, k):
    """Towards white for k > 0, towards black for k < 0."""
    rgb = [int(colour[i:i + 2], 16) for i in (1, 3, 5)]
    rgb = [round(c + (255 - c) * k) if k > 0 else round(c * (1 + k)) for c in rgb]
    return "#%02x%02x%02x" % tuple(rgb)


def house_colours(dark):
    out = ["match", ["get", "p"]]
    for i, colour in enumerate(HOUSE_WALLS):
        out += [i, tint(colour, -0.6) if dark else colour]
    for i, colour in enumerate(HOUSE_ROOFS):
        for shade, k in enumerate((0.12, 0.0, -0.14)):
            toned = tint(colour, k)
            out += [10 + i * 3 + shade, tint(toned, -0.5) if dark else toned]
    out.append("#444444" if dark else "#888888")
    return out


add(id="houses-3d", type="fill-extrusion", source="houses", minzoom=15.5, filter=["<", ["get", "p"], 10],
    paint={"fill-extrusion-color": house_colours(False),
           "fill-extrusion-height": ["get", "h"], "fill-extrusion-base": ["get", "b"],
           "fill-extrusion-opacity": zlin(15.5, 0, 15.9, 1)})
add(id="roofs-3d", type="fill-extrusion", source="houses", minzoom=15.5, filter=[">=", ["get", "p"], 10],
    paint={"fill-extrusion-color": house_colours(False),
           "fill-extrusion-height": ["get", "h"], "fill-extrusion-base": ["get", "b"],
           "fill-extrusion-vertical-gradient": False, "fill-extrusion-opacity": zlin(15.5, 0, 15.9, 1)})
add(id="bsel-3d", type="fill-extrusion", source="bsel", filter=["==", ["get", "kind"], "crown"],
    paint={"fill-extrusion-color": "#f57c00", "fill-extrusion-height": ["get", "h"],
           "fill-extrusion-base": ["get", "b"], "fill-extrusion-opacity": 1,
           "fill-extrusion-vertical-gradient": False})
# Trees of the woods, raised by the app around the middle of the screen when the map is tilted.
# A tree is a stack of slabs (Trees.kt). Each slab says which green its tree is ("c": three
# leafy ones, 4 a conifer; 0 the trunk) and how high in the crown it sits ("s", 0 the bottom to
# 1 the top): the crown gets lighter upwards, as a round thing lit from above does. No gradient
# down each wall: with one, every slab would have a dark foot and the crown would be striped.
TREE_SHADE = ["coalesce", ["get", "s"], 0.5]


def tree_green(dark, light):
    return ["interpolate", ["linear"], TREE_SHADE, 0, dark, 1, light]


add(id="trees-3d", type="fill-extrusion", source="trees", minzoom=15.4,
    paint={"fill-extrusion-color": ["match", ["get", "c"], 0, "#7a5a3c",
                                    1, tree_green("#4e8a45", "#8fca74"),
                                    2, tree_green("#5f9440", "#a6cf6c"),
                                    3, tree_green("#3f7d49", "#78b96f"),
                                    tree_green("#2e6a41", "#5f9f66")],
           "fill-extrusion-height": ["get", "h"], "fill-extrusion-base": ["get", "b"],
           "fill-extrusion-vertical-gradient": False, "fill-extrusion-opacity": 1})


# --------------------------------------- road reports and routes of the app ---
# Above roads and buildings, below every label, so street names along the way stay readable.
# Winter road conditions and stretches of roadwork from 511 Alberta (only with the user's key).
add(id="bsel-base", type="line", source="bsel", filter=FOOT, layout={"line-join": "round"},
    paint={"line-color": "#f57c00", "line-width": zlin(14, 1.6, 18, 3), "line-dasharray": [2, 1.6], "line-opacity": 0.9})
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

# Where traffic is slow on a route, that stretch of its line is painted over in the colour of
# the jam (the app finds the stretches, RouteJams.kt); the rest of the line stays blue.
# Each short piece comes with its own colour ("c"): the app shades them so the blue of the route
# runs into the yellow and red of a jam and back out of it, with no sharp border.
JAM_COLOR = ["to-color", ["get", "c"], FLOW_COLORS[2]]
add(id="route-jam-alt", type="line", source="routejam", filter=IS_OTHER_ROUTE,
    layout={"line-cap": "butt", "line-join": "round"},
    paint={"line-color": JAM_COLOR, "line-width": zexp(1.4, 9, 3, 14, 6, 18, 12), "line-opacity": 0.75})
add(id="route-jam", type="line", source="routejam", filter=["!=", ["get", "kind"], "alt"],
    layout={"line-cap": "butt", "line-join": "round"},
    paint={"line-color": JAM_COLOR, "line-width": zexp(1.4, 9, 3, 14, 6, 18, 12)})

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

# The user's own places: the starred ones, and those visited often (they come with "h").
add(id="fav-icon", type="symbol", source="fav", minzoom=8,
    layout={"icon-image": ["case", ["has", "h"], "t-often", "t-fav"], "icon-size": zlin(8, 0.6, 13, 0.9, 17, 1.1),
            "icon-allow-overlap": True, "icon-ignore-placement": True})

# Public transport: the stops (a station of the trains is "k" 0) with the numbers of their routes
# from close by, and the buses and trains on the road, each a disc with the number of its route
# and a tip that shows where it heads ("brg", when the vehicle says so).
add(id="tstop-icon", type="symbol", source="tstops", minzoom=14.6,
    layout={"icon-image": ["case", ["==", ["get", "k"], 0], "t-station", "t-busstop"],
            "icon-size": zlin(14.6, 0.55, 16.5, 0.85, 18, 1.0),
            "icon-allow-overlap": True, "icon-ignore-placement": True,
            "text-field": ["step", ["zoom"], "", 16.6, ["get", "r"]], "text-font": MED, "text-size": 10.5,
            "text-anchor": "top", "text-offset": [0, 1.15], "text-optional": True, "text-padding": 2},
    paint={"text-color": "#1864ab", "text-halo-color": HALO, "text-halo-width": 1.5})
add(id="tbus-icon", type="symbol", source="tbuses", minzoom=11.5,
    layout={"icon-image": ["case", ["==", ["get", "k"], 0], ["case", ["has", "brg"], "t-train-go", "t-train"],
                           ["case", ["has", "brg"], "t-bus-go", "t-bus"]],
            "icon-rotate": ["coalesce", ["get", "brg"], 0], "icon-rotation-alignment": "map",
            "icon-pitch-alignment": "viewport", "icon-size": zlin(11.5, 0.55, 14, 0.8, 17, 1.0),
            "icon-allow-overlap": True, "icon-ignore-placement": True,
            "text-field": ["get", "n"], "text-font": MED, "text-size": zlin(11.5, 7.5, 14, 10, 17, 12.5),
            "text-allow-overlap": True, "text-ignore-placement": True},
    paint={"text-color": "#ffffff"})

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
            "icon-anchor": "bottom", "symbol-sort-key": ["get", "order"]})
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
    "light": {"anchor": "viewport", "color": "#ffffff", "intensity": 0.15, "position": [1.15, 210, 40]},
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
        "tstops": {"type": "geojson", "data": EMPTY},
        "tbuses": {"type": "geojson", "data": EMPTY},
        "routehead": {"type": "geojson", "data": EMPTY},
        "routejam": {"type": "geojson", "data": EMPTY},
        # TomTom's traffic as data, within Alberta; asked for only while its layer is shown
        "flowv": {"type": "vector", "minzoom": 6, "maxzoom": 16, "bounds": [-120.1, 48.9, -109.9, 60.1],
                  "tiles": ["https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?margin=0.05"],
                  "attribution": "© TomTom"},
        "trees": {"type": "geojson", "data": EMPTY},
        "treepts": {"type": "geojson", "data": EMPTY},
        "bsel": {"type": "geojson", "data": EMPTY},
        "indoor": {"type": "geojson", "data": EMPTY},
    },
    "layers": layers,
}


# --------------------------------------------------------- dark variant -----
# The night style is the same set of layers with the base-map colours swapped.
DARK = {
    "#f6f3ec": "#2a2d33", "#efe9de": "#30333a", "#f8d7cc": "#4a3330", "#d6e4f2": "#2c3a4a", "#fbe3c3": "#4a3d2a",
    "#f3e6d2": "#3d3830", "#a8957b": "#8a7c68", "#7d6f5d": "#b0a28c", "#3b2f20": "#efe6d6", "#fbf7f0": "#1a1d21",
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
    "#857c72": "#34312d", "#d2ccc3": "#3d3f44", "#e2ddd4": "#3a3d43", "#c3baae": "#2c3036", "#d3ccc1": "#2e3238", "#e6e1d8": "#30343b", "#d9d3c8": "#353940", "#cfd3d6": "#2c3138",
    "#cdc6ba": "#2e3238", "#d6d0c6": "#30343b", "#d2cec7": "#2a2e34", "#dfe2e4": "#2c3138",
    "#7d756c": "#302d2a", "#8a7566": "#3a302a", "#74777b": "#2c2f33", "#8f6a5c": "#3d2c27",
    "#7a5a3c": "#3a2f25", "#5f9a4e": "#234a2b", "#6fae5a": "#2a5631", "#4f8a47": "#1d4026", "#87bd6e": "#2f5f37",
    "#1864ab": "#74c0fc",
    "#4e8a45": "#1f4427", "#8fca74": "#3a6f40", "#5f9440": "#2a4a24", "#a6cf6c": "#476f38",
    "#3f7d49": "#1a3c26", "#78b96f": "#33653c", "#2e6a41": "#163524", "#5f9f66": "#2b573a",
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
        if layer["id"] in ("houses-3d", "roofs-3d"):
            layer["paint"]["fill-extrusion-color"] = house_colours(True)
            continue
        base = layer.get("source", "omt") in ("omt", "hnum", "trees", "treepts", "houses") or layer["type"] == "background"
        paint = layer.get("paint", {})
        for key in list(paint):
            if key == "text-halo-color":
                paint[key] = swap(paint[key], DARK_HALO)
            elif base:
                paint[key] = swap(paint[key], DARK)
    return out


# ------------------------------------------------------ satellite variant ---
# Aerial imagery under the road network and the labels. The pictures come from the network:
# the City of Calgary's own orthophoto tiles inside the city (10 cm a pixel, flown yearly),
# Sentinel-2 cloudless by EOX for the country around it.
SAT_SOURCES = {
    "sat-wide": {"type": "raster", "tileSize": 256, "maxzoom": 14,
                 "tiles": ["https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg"],
                 "attribution": "Sentinel-2 cloudless by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2016)"},
    "sat-city": {"type": "raster", "tileSize": 256, "minzoom": 9, "maxzoom": 20,
                 "bounds": [-114.352, 50.827, -113.817, 51.222],
                 "tiles": ["https://tiles.arcgis.com/tiles/AVP60cs0Q9PEA8rH/arcgis/rest/services/"
                           "CurrentOrthophoto_WMASP/MapServer/tile/{z}/{y}/{x}"],
                 "attribution": "Imagery: The City of Calgary"},
}
SAT_ROADS = ("service", "minor", "tertiary", "secondary", "ramp", "primary", "trunk", "motorway")


def sat_style():
    out = dark_style()                     # its labels are light on dark: right for a photograph too
    out["name"] = "Point B (satellite)"
    out["sources"] = dict(out["sources"], **SAT_SOURCES)
    layers = [{"id": "background", "type": "background", "paint": {"background-color": "#0b0f14"}},
              {"id": "sat-wide", "type": "raster", "source": "sat-wide"},
              {"id": "sat-city", "type": "raster", "source": "sat-city", "minzoom": 9},
              # buildings are not drawn over a photograph, but a tap still has to find one
              {"id": "building-hit", "type": "fill", "source": "omt", "source-layer": "building", "minzoom": 14,
               "paint": {"fill-color": "#000000", "fill-opacity": 0.01}}]
    for layer in out["layers"]:
        src = layer.get("source", "omt")
        if layer["type"] == "background" or src in ("trees", "treepts", "houses") or layer["id"] in ("bsel-3d", "bsel-base"):
            continue
        if src != "omt":
            layers.append(layer)
        elif layer["type"] == "symbol":
            layers.append(layer)
        elif layer["type"] == "line":
            level, _, kind = layer["id"].partition("-")
            if level in ("tunnel", "ground", "bridge") and kind in SAT_ROADS:
                # the road network as a light veil over the picture
                major = kind in ("primary", "trunk", "motorway", "ramp")
                paint = dict(layer["paint"])
                paint["line-color"] = "#ffd98a" if major else "#ffffff"
                paint["line-opacity"] = 0.5 if major else (0.22 if kind == "service" else 0.38)
                layer["paint"] = paint
                layers.append(layer)
    out["layers"] = layers
    return out


HOUSE_LAYERS = ("houses-3d", "roofs-3d")


def detach_houses(st):
    """The houses come from a source the app makes at run time (it builds them tile by tile
    from the building outlines), so their layers travel in the style's metadata: the app adds
    them under the layer named "before" once its source is there."""
    ids = [l["id"] for l in st["layers"]]
    last = max(ids.index(i) for i in HOUSE_LAYERS)
    before = next(i for i in ids[last + 1:] if i not in HOUSE_LAYERS)
    defs = [l for l in st["layers"] if l["id"] in HOUSE_LAYERS]
    st["layers"] = [l for l in st["layers"] if l["id"] not in HOUSE_LAYERS]
    st.setdefault("metadata", {})["pointb:houses"] = {"before": before, "layers": defs}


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
    photo_style = sat_style()
    # windows are lit at night only
    style["layers"] = [l for l in style["layers"] if l["id"] != "building-3d-lit"]
    detach_houses(style)
    detach_houses(night_style)
    write(out, style)
    night = out[:-5] + "-dark.json" if out.endswith(".json") else out + "-dark"
    write(night, night_style)
    write(out[:-5] + "-sat.json" if out.endswith(".json") else out + "-sat", photo_style)
    print(f"{out}: {len(layers)} layers, {os.path.getsize(out)} bytes; {night}")


if __name__ == "__main__":
    main()
