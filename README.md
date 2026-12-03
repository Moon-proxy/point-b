# Point B

Offline city map for Android: detailed vector map with 3D buildings and house
numbers, plus offline search over addresses and organisations. The first data
pack covers Calgary, Alberta and the towns around it.

- **App** (`app/`): Kotlin + [MapLibre Native](https://maplibre.org). The map is a
  single PMTiles archive on the device; search is a SQLite FTS database. Nothing
  is sent anywhere — after the one-time download the app works without a network.
- **Data pipeline** (`pipeline/`, `ci/data.sh`): GitHub Actions rebuilds the data
  pack monthly and publishes it to the `data` release:
  [Planetiler](https://github.com/onthegomap/planetiler) turns an OpenStreetMap
  extract into vector tiles (OpenMapTiles schema); `build_search.py` merges places
  from OpenStreetMap, Overture Maps and the City of Calgary business licence
  register, and addresses from the City's parcel address file.
- **Style** (`tools/make_style.py`): generates `app/src/main/assets/style.json`.

## Install

Download the APK from the [latest release](../../releases/latest) and open it on the
phone. On first start the app downloads the data pack (map + search).

## Data sources and licences

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, ODbL.
- Tile schema © [OpenMapTiles](https://openmaptiles.org/), CC-BY.
- Addresses and business licences: contains information licensed under the
  Open Government Licence – City of Calgary.
- Places: [Overture Maps Foundation](https://overturemaps.org) (CDLA Permissive 2.0, Apache 2.0).
- Fonts: Noto Sans (SIL Open Font License), glyphs from
  [protomaps/basemaps-assets](https://github.com/protomaps/basemaps-assets).
