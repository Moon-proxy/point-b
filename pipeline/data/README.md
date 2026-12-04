# Curated data

`isc_calgary.csv` — intersection safety cameras of the Calgary Police Service, copied from
its public list "Intersection Safety Cameras" (updated 2025-09-09, linked from
https://www.calgarypolice.ca/public-safety/traffic-and-road-safety/automated-traffic-enforcement.html).
`direction` is the direction of travel a camera watches; `speed` = 1 where the camera also
enforces speed on green. The pipeline finds the coordinates itself, from the two street
names; `lat` / `lon` are filled in by hand for a site it cannot locate (an interchange, a street
spelled differently on the map), and `bearing` where the road does not run by the compass.
Update the file when the police publish a new list.
