# The map

The map is drawn from vector squares that [OpenFreeMap](https://openfreemap.org/tos/) serves. It needs no key, but it does need:

- the app's own User-Agent
- the credit line on the map
- offline saving of no more than 3,000 squares and 50 MB at a time, with four requests at once

The app stays inside those limits.

For a version without internet, replace `MapServer` and take `INTERNET` out of the manifest. `tools/offline-map` holds a tried script
that makes a small regional PMTiles file, and an untried reader for it.
