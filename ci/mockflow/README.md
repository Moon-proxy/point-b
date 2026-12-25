# Traffic data for the emulator test

Tiles in the shape TomTom's traffic comes in (the "Traffic flow" layer of a vector tile), made
from the real roads of downtown Calgary with made-up speeds. The emulator test points the app at
this folder in place of TomTom (`--es flowtiles <address of this folder>/`), builds a route
through downtown and checks that the route found its slow stretches in these tiles. No key and
no TomTom data are involved.
