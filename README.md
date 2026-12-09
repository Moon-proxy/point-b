# Point B

Offline city map for Android: detailed vector map with 3D buildings and house
numbers, offline search over addresses (with postal codes) and organisations,
offline routes by car, on foot and by bicycle with alternatives, the traffic lights
along them and a trip mode that follows the route, and building entrances. The data pack covers Calgary, Alberta and 60–65 km around
its centre. An optional online layer shows the City of Calgary's current traffic
incidents and traffic cameras and, with the user's own free key, the highway
reports of 511 Alberta (the key is entered in the app and stays on the phone).

- **App** (`app/`): Kotlin + [MapLibre Native](https://maplibre.org). The map is a
  single PMTiles archive on the device; search is a SQLite FTS database; routes are
  calculated on the device by [Valhalla](https://github.com/valhalla/valhalla)
  (through [valhalla-mobile](https://github.com/Rallista/valhalla-mobile)). After the
  one-time download the map, search and routes work without a network; the only
  requests the app makes are the check for a newer data pack and, while the traffic
  layer is switched on, the City of Calgary's open data (incidents, camera pictures).
- **Data pipeline** (`pipeline/`, `ci/data.sh`): GitHub Actions rebuilds the data
  pack monthly and publishes it to the `data` release:
  [Planetiler](https://github.com/onthegomap/planetiler) turns an OpenStreetMap
  extract into vector tiles (OpenMapTiles schema); `build_search.py` merges places
  from OpenStreetMap, Overture Maps and the City of Calgary business licence
  register, addresses from the National Address Register (postal codes), the
  City's parcel address file and OpenStreetMap, and the entrances mapped on
  OpenStreetMap buildings; Valhalla builds the road graph from the same extract.
- **Style** (`tools/make_style.py`): generates `app/src/main/assets/style.json` and its night twin
  `style-dark.json` (the same layers, the base-map colours swapped).

## Install

Download the APK from the [latest release](../../releases/latest) and open it on the
phone. On first start the app downloads the data pack (map + search).

## Data sources and licences

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, ODbL.
- Tile schema © [OpenMapTiles](https://openmaptiles.org/), CC-BY.
- Addresses and postal codes: Statistics Canada, National Address Register,
  [Statistics Canada Open Licence](https://www.statcan.gc.ca/en/reference/licence).
- Addresses, business licences, current traffic incidents and traffic cameras:
  contains information licensed under the Open Government Licence – City of Calgary.
- Places: [Overture Maps Foundation](https://overturemaps.org) (CDLA Permissive 2.0, Apache 2.0).
- Intersection safety cameras: the public list of the Calgary Police Service, copied into
  `pipeline/data/isc_calgary.csv` (see `pipeline/data/README.md`). Speed limits come from the
  `maxspeed` tags of OpenStreetMap through the routing graph; a road without one has no limit
  in the app.
- Offline voice: [Supertonic 3](https://github.com/supertone-inc/supertonic) by Supertone Inc.
  (model weights under OpenRAIL-M), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)
  (Apache 2.0). The model is not in the APK: `ci/voice.sh` mirrors it into the `voice` release
  and the app downloads it once.
- Satellite view (online only, nothing of it is in the data pack): the City of Calgary's own
  orthophoto tile service inside the city, [Sentinel-2 cloudless](https://s2maps.eu) by EOX IT
  Services GmbH (contains modified Copernicus Sentinel data 2016) around it.
- Trees: the City of Calgary's "Public Trees" inventory (Open Government Licence – City of Calgary).
- Routing engine: Valhalla (MIT). Icons: [Maki](https://github.com/mapbox/maki) (CC0).
- Fonts: Noto Sans (SIL Open Font License), glyphs from
  [protomaps/basemaps-assets](https://github.com/protomaps/basemaps-assets).
