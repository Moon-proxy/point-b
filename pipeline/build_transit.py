#!/usr/bin/env python3
"""Add public transport to the search database: stops, routes and timetables.

Reads a GTFS feed (the zip a transit agency publishes: routes, stops, trips, the times of
every trip at every stop, and the days each trip runs) and writes it to the database of the
data pack in a shape a phone can ask quickly:

  troute  the routes: their number, name, kind (0 a train, 3 a bus) and colour
  tstop   the stops: the number riders know the stop by ("code") and the one the agency's data
          names it by ("sid", which the live data uses), its name, its place, the routes that call
  thead   the destinations shown on the front of a bus
  ttime   for a stop, a route, a destination and a kind of day: every departure of that day,
          minutes after midnight, packed (each as its difference from the one before)
  tsvc    the kinds of day ("services"): the days of the week and the dates they hold between
  tsvcx   the exceptions: dates a service runs on all the same, or does not
  ttrip   every trip: its route and destination (the live data names buses by their trip)

The last stop of a trip is left out of the timetable: nobody gets on there.

Usage: build_transit.py --gtfs gtfs.zip --db search.db [--bbox w,s,e,n] [--stats out.json]
"""

import argparse
import csv
import io
import json
import sqlite3
import sys
import zipfile
from collections import defaultdict


def rows(z, name):
    """The rows of one table of the feed as dicts; nothing when the feed has no such table."""
    names = {n.lower().split("/")[-1]: n for n in z.namelist()}
    if name not in names:
        return
    with z.open(names[name]) as fh:
        text = io.TextIOWrapper(fh, encoding="utf-8-sig", newline="")
        for r in csv.DictReader(text):
            yield {(k or "").strip(): (v or "").strip() for k, v in r.items()}


def minutes(t):
    """'25:07:30' -> 1507 (a time after midnight belongs to the day the trip began on)."""
    p = t.split(":")
    if len(p) < 2:
        return None
    try:
        return int(p[0]) * 60 + int(p[1])
    except ValueError:
        return None


def pack(values):
    """Sorted whole numbers as bytes: the first as it is, each next as its difference, 7 bits a byte."""
    out = bytearray()
    last = 0
    for v in values:
        d = v - last
        last = v
        while True:
            b = d & 0x7F
            d >>= 7
            if d:
                out.append(b | 0x80)
            else:
                out.append(b)
                break
    return bytes(out)


def unpack(blob):
    out, v, shift, last = [], 0, 0, 0
    for b in blob:
        v |= (b & 0x7F) << shift
        if b & 0x80:
            shift += 7
        else:
            last += v
            out.append(last)
            v, shift = 0, 0
    return out


def build(gtfs, db_path, bbox=None):
    z = zipfile.ZipFile(gtfs)
    stats = {}

    # ---- routes
    routes = {}                      # route_id -> index
    route_rows = []
    for r in rows(z, "routes.txt"):
        rid = r.get("route_id", "")
        if not rid or rid in routes:
            continue
        try:
            kind = int(r.get("route_type") or 3)
        except ValueError:
            kind = 3
        # trams, light rail and trains of every sort are "a train" to the rider; the rest is a bus
        kind = 0 if kind in (0, 1, 2, 12) or 100 <= kind < 200 or 400 <= kind < 500 or 900 <= kind < 1000 else 3
        short = r.get("route_short_name", "") or r.get("route_long_name", "")[:8]
        colour = (r.get("route_color") or "").lstrip("#").lower()
        if len(colour) != 6 or any(c not in "0123456789abcdef" for c in colour):
            colour = ""
        routes[rid] = len(route_rows) + 1
        route_rows.append((len(route_rows) + 1, rid, short, r.get("route_long_name", ""), kind, colour))

    # ---- the kinds of day
    services = {}                    # service_id -> index
    svc_rows = {}
    for r in rows(z, "calendar.txt"):
        sid = r.get("service_id", "")
        if not sid:
            continue
        mask = 0
        for i, day in enumerate(("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")):
            if r.get(day) == "1":
                mask |= 1 << i
        services[sid] = len(services) + 1
        svc_rows[services[sid]] = [mask, int(r.get("start_date") or 0), int(r.get("end_date") or 0)]
    exceptions = []
    for r in rows(z, "calendar_dates.txt"):
        sid = r.get("service_id", "")
        try:
            day = int(r.get("date") or 0)
            kind = int(r.get("exception_type") or 0)
        except ValueError:
            continue
        if not sid or not day or kind not in (1, 2):
            continue
        if sid not in services:
            # a service that is nothing but a list of dates
            services[sid] = len(services) + 1
            svc_rows[services[sid]] = [0, day, day]
        row = svc_rows[services[sid]]
        if row[0] == 0:
            row[1] = min(row[1], day)
            row[2] = max(row[2], day)
        exceptions.append((services[sid], day, kind))

    # ---- trips
    heads = {}                       # destination text -> index
    trips = {}                       # trip_id -> (route, head, service)
    for r in rows(z, "trips.txt"):
        tid = r.get("trip_id", "")
        route = routes.get(r.get("route_id", ""))
        svc = services.get(r.get("service_id", ""))
        if not tid or route is None or svc is None:
            continue
        text = r.get("trip_headsign", "") or route_rows[route - 1][3]
        head = heads.setdefault(text, len(heads) + 1)
        trips[tid] = (route, head, svc)

    # ---- stops
    box = [float(x) for x in bbox.split(",")] if bbox else None
    stops = {}                       # stop_id -> index
    stop_rows = {}
    for r in rows(z, "stops.txt"):
        sid = r.get("stop_id", "")
        # a station as a whole (location_type 1) and its entrances are not places a bus stops at
        if not sid or (r.get("location_type") or "0") not in ("0", ""):
            continue
        try:
            lat = float(r.get("stop_lat") or "x")
            lon = float(r.get("stop_lon") or "x")
        except ValueError:
            continue
        if box and not (box[0] <= lon <= box[2] and box[1] <= lat <= box[3]):
            continue
        stops[sid] = len(stops) + 1
        stop_rows[stops[sid]] = [r.get("stop_code", "") or sid, r.get("stop_name", ""), lat, lon, sid]

    # ---- the times: first where every trip ends, then every departure before that
    last_seq = {}
    count = 0
    for r in rows(z, "stop_times.txt"):
        tid = r.get("trip_id", "")
        if tid not in trips:
            continue
        try:
            seq = int(r.get("stop_sequence") or 0)
        except ValueError:
            continue
        if seq > last_seq.get(tid, -1):
            last_seq[tid] = seq
        count += 1
    times = defaultdict(list)        # (stop, route, head, service) -> minutes
    stop_routes = defaultdict(set)
    stop_kind = {}
    for r in rows(z, "stop_times.txt"):
        tid = r.get("trip_id", "")
        trip = trips.get(tid)
        stop = stops.get(r.get("stop_id", ""))
        if trip is None or stop is None:
            continue
        route, head, svc = trip
        stop_routes[stop].add(route)
        if route_rows[route - 1][4] == 0:
            stop_kind[stop] = 0
        try:
            seq = int(r.get("stop_sequence") or 0)
        except ValueError:
            continue
        if seq >= last_seq.get(tid, -1):
            continue
        if (r.get("pickup_type") or "0") == "1":
            continue
        m = minutes(r.get("departure_time", "") or r.get("arrival_time", ""))
        if m is None:
            continue
        times[(stop, route, head, svc)].append(m)

    def route_order(i):
        short = route_rows[i - 1][2]
        digits = "".join(c for c in short if c.isdigit())
        return (route_rows[i - 1][4], int(digits) if digits else 10 ** 6, short)

    db = sqlite3.connect(db_path)
    db.executescript("""
        CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT);
        DROP TABLE IF EXISTS troute; DROP TABLE IF EXISTS tstop; DROP TABLE IF EXISTS thead;
        DROP TABLE IF EXISTS ttime; DROP TABLE IF EXISTS tsvc; DROP TABLE IF EXISTS tsvcx; DROP TABLE IF EXISTS ttrip;
        CREATE TABLE troute (id INTEGER PRIMARY KEY, rid TEXT NOT NULL, short TEXT NOT NULL, name TEXT NOT NULL,
                             kind INTEGER NOT NULL, color TEXT NOT NULL);
        CREATE TABLE tstop (id INTEGER PRIMARY KEY, code TEXT NOT NULL, name TEXT NOT NULL, lat REAL NOT NULL,
                            lon REAL NOT NULL, routes TEXT NOT NULL, kind INTEGER NOT NULL, sid TEXT NOT NULL);
        CREATE TABLE thead (id INTEGER PRIMARY KEY, text TEXT NOT NULL);
        CREATE TABLE ttime (stop INTEGER NOT NULL, route INTEGER NOT NULL, head INTEGER NOT NULL, svc INTEGER NOT NULL,
                            times BLOB NOT NULL, PRIMARY KEY (stop, route, head, svc)) WITHOUT ROWID;
        CREATE TABLE tsvc (id INTEGER PRIMARY KEY, days INTEGER NOT NULL, first INTEGER NOT NULL, last INTEGER NOT NULL);
        CREATE TABLE tsvcx (svc INTEGER NOT NULL, day INTEGER NOT NULL, kind INTEGER NOT NULL,
                            PRIMARY KEY (svc, day)) WITHOUT ROWID;
        CREATE TABLE ttrip (tid TEXT PRIMARY KEY, route INTEGER NOT NULL, head INTEGER NOT NULL) WITHOUT ROWID;
    """)
    db.executemany("INSERT INTO troute VALUES (?,?,?,?,?,?)", route_rows)
    # a stop no trip calls at is of no use on the map
    used = [s for s in stop_rows if s in stop_routes]
    db.executemany("INSERT INTO tstop VALUES (?,?,?,?,?,?,?,?)", [
        (s, stop_rows[s][0], stop_rows[s][1], stop_rows[s][2], stop_rows[s][3],
         # a route comes once for each edition of the timetable in the feed: its number once
         ",".join(dict.fromkeys(route_rows[i - 1][2] for i in sorted(stop_routes[s], key=route_order))), stop_kind.get(s, 3),
         stop_rows[s][4])
        for s in used])
    db.execute("CREATE INDEX tstop_at ON tstop (lat, lon)")
    db.execute("CREATE INDEX tstop_code ON tstop (code)")
    db.executemany("INSERT INTO thead VALUES (?,?)", [(i, t) for t, i in heads.items()])
    db.executemany("INSERT INTO ttime VALUES (?,?,?,?,?)", [
        (k[0], k[1], k[2], k[3], pack(sorted(v))) for k, v in times.items()])
    db.executemany("INSERT INTO tsvc VALUES (?,?,?,?)", [(i, r[0], r[1], r[2]) for i, r in svc_rows.items()])
    db.executemany("INSERT OR REPLACE INTO tsvcx VALUES (?,?,?)", exceptions)
    db.executemany("INSERT OR REPLACE INTO ttrip VALUES (?,?,?)", [(t, v[0], v[1]) for t, v in trips.items()])
    first = min((r[1] for r in svc_rows.values() if r[1]), default=0)
    last = max((r[2] for r in svc_rows.values() if r[2]), default=0)
    agency = ""
    for r in rows(z, "agency.txt"):
        agency = r.get("agency_name", "")
        break
    for key, value in (("transit_agency", agency), ("transit_first", str(first)), ("transit_last", str(last))):
        db.execute("INSERT OR REPLACE INTO meta VALUES (?,?)", (key, value))
    db.commit()
    db.execute("VACUUM")
    db.close()
    stats.update(routes=len(route_rows), stops=len(used), trips=len(trips), stop_times=count,
                 departures=sum(len(v) for v in times.values()), timetables=len(times),
                 services=len(svc_rows), exceptions=len(exceptions), first=first, last=last, agency=agency)
    return stats


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--gtfs", required=True)
    ap.add_argument("--db", required=True)
    ap.add_argument("--bbox", default="")
    ap.add_argument("--stats", default="")
    ap.add_argument("--min-stops", type=int, default=1)
    a = ap.parse_args()
    stats = build(a.gtfs, a.db, a.bbox or None)
    print("transit:", json.dumps(stats, ensure_ascii=False))
    if a.stats:
        with open(a.stats, "w", encoding="utf-8") as fh:
            json.dump(stats, fh, indent=1)
    if stats["stops"] < a.min_stops or stats["departures"] == 0:
        print("ERROR: the feed gave too few stops or no departures at all")
        sys.exit(1)


if __name__ == "__main__":
    main()
