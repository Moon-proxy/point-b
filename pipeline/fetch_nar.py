#!/usr/bin/env python3
"""Extract civic addresses with postal codes from Statistics Canada's National Address Register.

The register is one ~1.7 GB zip for the whole country. Only the members of one
province are read, straight out of the remote zip with HTTP range requests, and
only the addresses inside the bounding box are kept.

Output: a CSV with one row per civic address (apartment units are folded into
their building):

    civic,suffix,street,type,dir,mun,prov,postal,lat,lon,units

Source and licence: Statistics Canada, National Address Register,
Statistics Canada Open Licence.
"""

import argparse
import csv
import datetime
import io
import os
import re
import sys
import urllib.request
import zipfile

UA = {"User-Agent": "Mozilla/5.0 (compatible; point-b-data-pipeline; +https://github.com/Moon-proxy/point-b)"}
BASE = "https://www150.statcan.gc.ca/n1/pub/46-26-0002/2022001/"


def log(*a):
    print(*a, flush=True)


def find_releases(most=3):
    """The newest published snapshots, newest first: files are named YYYYMM.zip."""
    now = datetime.date.today()
    found = []
    for ym in [f"{y}{m:02d}" for y in (now.year, now.year - 1, now.year - 2) for m in range(12, 0, -1)]:
        if ym > f"{now.year}{now.month:02d}":
            continue
        req = urllib.request.Request(BASE + ym + ".zip", method="HEAD", headers=UA)
        try:
            with urllib.request.urlopen(req, timeout=40) as r:
                if r.status == 200:
                    found.append((ym, BASE + ym + ".zip", int(r.headers.get("Content-Length") or 0)))
                    if len(found) >= most:
                        break
        except Exception:
            continue
    return found


def open_zip(url, workdir):
    """Remote zip with range requests; whole download as the fallback."""
    try:
        from remotezip import RemoteZip
        z = RemoteZip(url, headers=UA)
        z.namelist()
        log("  reading the zip remotely (range requests)")
        return z
    except Exception as e:
        log(f"  remote zip access failed ({e!r}); downloading the whole file")
    path = os.path.join(workdir, "nar.zip")
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=3600) as r, open(path, "wb") as fh:
        while True:
            chunk = r.read(1 << 22)
            if not chunk:
                break
            fh.write(chunk)
    return zipfile.ZipFile(path)


def rows(z, name):
    with z.open(name) as raw:
        rd = csv.reader(io.TextIOWrapper(raw, encoding="utf-8-sig", newline=""))
        header = next(rd)
        idx = {h.strip(): i for i, h in enumerate(header)}
        yield idx
        for row in rd:
            yield row


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bbox", required=True, help="west,south,east,north")
    ap.add_argument("--province", default="48", help="province code; 48 = Alberta")
    ap.add_argument("--out", required=True)
    ap.add_argument("--workdir", default=".")
    a = ap.parse_args()
    w, s, e, n = [float(x) for x in a.bbox.split(",")]

    releases = find_releases()
    if not releases:
        log("WARNING: no National Address Register release found")
        return 1
    pat = re.compile(rf"_{re.escape(a.province)}(_part_\d+)?\.csv$", re.I)
    z = None
    # A new snapshot may come in a different shape (December 2026 had no location files):
    # the newest one that has both kinds of files is used.
    for release, url, size in releases:
        log(f"National Address Register {release}: {url} ({size / 1e9:.2f} GB)")
        try:
            z = open_zip(url, a.workdir)
        except Exception as e:
            log(f"  cannot open it: {e!r}")
            z = None
            continue
        names = z.namelist()
        loc_names = sorted(x for x in names if pat.search(x) and "location" in x.lower())
        addr_names = sorted(x for x in names if pat.search(x) and "address" in x.lower())
        log(f"  location files: {loc_names}")
        log(f"  address files: {addr_names}")
        if loc_names and addr_names:
            break
        log("WARNING: the expected province files are not in this snapshot; members: " + ", ".join(names[:30]))
        z = None
    if z is None:
        return 1

    # 1. building locations inside the box
    locs = {}
    total = 0
    for name in loc_names:
        it = rows(z, name)
        idx = next(it)
        g, la, lo = idx["LOC_GUID"], idx["BG_LATITUDE"], idx["BG_LONGITUDE"]
        fla, flo = idx.get("BF_REPPOINT_LATITUDE"), idx.get("BF_REPPOINT_LONGITUDE")
        for row in it:
            total += 1
            lat, lon = row[la], row[lo]
            if (not lat or not lon) and fla is not None:
                lat, lon = row[fla], row[flo]      # block-face point when the building has none
            if not lat or not lon:
                continue
            try:
                lat, lon = float(lat), float(lon)
            except ValueError:
                continue
            if s <= lat <= n and w <= lon <= e:
                locs[row[g]] = (lat, lon)
    log(f"  {total} locations in the province, {len(locs)} inside the box")

    # 2. their addresses, apartment units folded into the civic address
    out = {}
    total = 0
    for name in addr_names:
        it = rows(z, name)
        idx = next(it)
        c = {k: idx[k] for k in (
            "LOC_GUID", "CIVIC_NO", "CIVIC_NO_SUFFIX", "OFFICIAL_STREET_NAME", "OFFICIAL_STREET_TYPE",
            "OFFICIAL_STREET_DIR", "CSD_ENG_NAME", "MAIL_STREET_NAME", "MAIL_STREET_TYPE",
            "MAIL_STREET_DIR", "MAIL_MUN_NAME", "MAIL_PROV_ABVN", "MAIL_POSTAL_CODE")}
        for row in it:
            total += 1
            ll = locs.get(row[c["LOC_GUID"]])
            if ll is None:
                continue
            civic = row[c["CIVIC_NO"]].strip()
            street = row[c["OFFICIAL_STREET_NAME"]].strip() or row[c["MAIL_STREET_NAME"]].strip().title()
            if not civic or not street:
                continue
            typ = (row[c["OFFICIAL_STREET_TYPE"]] or row[c["MAIL_STREET_TYPE"]]).strip().upper()
            direction = (row[c["OFFICIAL_STREET_DIR"]] or row[c["MAIL_STREET_DIR"]]).strip().upper()
            key = (row[c["LOC_GUID"]], civic, row[c["CIVIC_NO_SUFFIX"]].strip().upper(), street, typ, direction)
            rec = out.get(key)
            if rec is None:
                out[key] = [
                    row[c["MAIL_MUN_NAME"]].strip() or row[c["CSD_ENG_NAME"]].strip(),
                    row[c["MAIL_PROV_ABVN"]].strip() or "AB",
                    row[c["MAIL_POSTAL_CODE"]].strip().upper().replace(" ", ""),
                    ll[0], ll[1], 1,
                ]
            else:
                rec[5] += 1
                if not rec[2]:
                    rec[2] = row[c["MAIL_POSTAL_CODE"]].strip().upper().replace(" ", "")
    log(f"  {total} address rows in the province, {len(out)} civic addresses inside the box")

    with open(a.out, "w", encoding="utf-8", newline="") as fh:
        wr = csv.writer(fh)
        wr.writerow(["civic", "suffix", "street", "type", "dir", "mun", "prov", "postal", "lat", "lon", "units"])
        for (guid, civic, suffix, street, typ, direction), (mun, prov, postal, lat, lon, units) in out.items():
            wr.writerow([civic, suffix, street, typ, direction, mun, prov, postal, f"{lat:.6f}", f"{lon:.6f}", units])
    with_postal = sum(1 for v in out.values() if v[2])
    log(f"  wrote {a.out}: {len(out)} addresses, {with_postal} with a postal code (release {release})")
    return 0 if out else 1


if __name__ == "__main__":
    # The register is read out of a remote 1.7 GB zip, piece by piece; Statistics Canada's server
    # now and then drops a piece. The whole reading is tried again a few times before giving up.
    code = 1
    for attempt in range(1, 4):
        try:
            code = main()
            break
        except Exception as e:      # noqa: BLE001 - any failure of the network or of the zip
            log(f"WARNING: reading the register failed (attempt {attempt} of 3): {e!r}")
            if attempt < 3:
                import time
                time.sleep(60 * attempt)
    sys.exit(code)
