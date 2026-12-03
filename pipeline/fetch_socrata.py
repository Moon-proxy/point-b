#!/usr/bin/env python3
"""Download one dataset from a Socrata open-data portal as CSV.

The dataset is looked up by name in the portal catalogue (so a re-published
dataset with a new id keeps working); a known id is the fallback. Several
export endpoints are tried because portals retire the older ones over time.

Exit code 0 and a CSV at --out on success; exit code 1 otherwise. Everything
tried is printed, which is the point: this runs unattended in CI.
"""

import argparse
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

UA = {"User-Agent": "point-b-data-pipeline (https://github.com/Moon-proxy/point-b)"}


def get(url, timeout=120):
    req = urllib.request.Request(url, headers=UA)
    return urllib.request.urlopen(req, timeout=timeout)


def describe_error(e):
    body = ""
    if isinstance(e, urllib.error.HTTPError):
        try:
            body = e.read(300).decode("utf-8", "replace").replace("\n", " ")
        except Exception:
            pass
        return f"HTTP {e.code} {body}"
    return repr(e)


def find_ids(domain, name):
    """Dataset ids whose catalogue name equals `name` (case-insensitive), best first."""
    q = urllib.parse.urlencode({"q": name, "only": "datasets", "limit": 30})
    urls = [
        f"https://{domain}/api/catalog/v1?{q}",
        f"https://api.us.socrata.com/api/catalog/v1?domains={domain}&{q}",
    ]
    for url in urls:
        try:
            with get(url, 60) as r:
                results = json.load(r).get("results", [])
        except Exception as e:
            print(f"  catalogue {url.split('?')[0]}: {describe_error(e)}")
            continue
        found = [((x.get("resource") or {}).get("name", ""), (x.get("resource") or {}).get("id", "")) for x in results]
        print(f"  catalogue {url.split('?')[0]}: " + "; ".join(f"{n} [{i}]" for n, i in found[:12]))
        exact = [i for n, i in found if n.strip().lower() == name.lower() and i]
        if exact:
            return exact
    return []


def save_stream(url, out, timeout=1800):
    with get(url, timeout) as r, open(out, "wb") as fh:
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            fh.write(chunk)
    return os.path.getsize(out)


def paged(domain, dataset, out, page=50000):
    """SODA 2 resource endpoint, paged; the header line is kept from the first page only."""
    offset = 0
    rows = 0
    with open(out, "wb") as fh:
        while True:
            q = urllib.parse.urlencode({"$limit": page, "$offset": offset, "$order": ":id"})
            with get(f"https://{domain}/resource/{dataset}.csv?{q}", 600) as r:
                data = r.read()
            lines = data.split(b"\n", 1)
            if offset == 0:
                fh.write(data)
            elif len(lines) > 1:
                fh.write(lines[1])
            n = data.count(b"\n") - 1
            rows += max(n, 0)
            if n < page:
                break
            offset += page
    return rows


def looks_like_csv(path, min_bytes):
    if not os.path.exists(path) or os.path.getsize(path) < min_bytes:
        return False
    with open(path, "rb") as fh:
        head = fh.read(400).lstrip(b"\xef\xbb\xbf")
    return b"," in head and not head.lstrip().startswith((b"<", b"{"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--domain", required=True)
    ap.add_argument("--name", required=True, help="exact dataset name in the catalogue")
    ap.add_argument("--fallback-id", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--min-bytes", type=int, default=100_000)
    a = ap.parse_args()

    print(f"dataset '{a.name}' on {a.domain}")
    ids = find_ids(a.domain, a.name)
    if a.fallback_id not in ids:
        ids.append(a.fallback_id)

    for dataset in ids:
        attempts = [
            ("v3 export", lambda d=dataset: save_stream(f"https://{a.domain}/api/v3/views/{d}/export.csv?accessType=DOWNLOAD", a.out)),
            ("legacy export", lambda d=dataset: save_stream(f"https://{a.domain}/api/views/{d}/rows.csv?accessType=DOWNLOAD", a.out)),
            ("resource api, paged", lambda d=dataset: paged(a.domain, d, a.out)),
        ]
        for label, fn in attempts:
            try:
                n = fn()
            except Exception as e:
                print(f"  {dataset} via {label}: {describe_error(e)}")
                continue
            if looks_like_csv(a.out, a.min_bytes):
                with open(a.out, "rb") as fh:
                    header = fh.readline().decode("utf-8", "replace").strip()
                print(f"  {dataset} via {label}: OK, {os.path.getsize(a.out)} bytes ({n})")
                print(f"  columns: {header[:400]}")
                return 0
            print(f"  {dataset} via {label}: response is not a usable CSV")
    if os.path.exists(a.out):
        os.remove(a.out)
    print(f"WARNING: '{a.name}' could not be downloaded")
    return 1


if __name__ == "__main__":
    sys.exit(main())
