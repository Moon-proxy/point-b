#!/usr/bin/env python3
"""Write manifest.json for the data pack: version, bounds and a checksum per file."""

import argparse
import hashlib
import json
import os
import time


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", required=True)
    ap.add_argument("--bbox", required=True, help="west,south,east,north")
    ap.add_argument("--center", default="-114.0652,51.0461", help="lon,lat")
    ap.add_argument("--out", required=True)
    ap.add_argument("files", nargs="+")
    a = ap.parse_args()

    manifest = {
        "version": a.version,
        "built_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "bbox": [float(x) for x in a.bbox.split(",")],
        "center": [float(x) for x in a.center.split(",")],
        "files": [
            {"name": os.path.basename(f), "size": os.path.getsize(f), "sha256": sha256(f)}
            for f in a.files
        ],
    }
    with open(a.out, "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, indent=1)
    print(json.dumps(manifest, indent=1))


if __name__ == "__main__":
    main()
