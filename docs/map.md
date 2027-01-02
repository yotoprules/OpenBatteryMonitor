# The map

The map is drawn from vector squares that [OpenFreeMap](https://openfreemap.org/tos/) serves. It needs no key, but it does need:

- the app's own User-Agent
- the credit line on the map
- offline saving of no more than 3,000 squares and 50 MB at a time, with four requests at once

The app stays inside those limits.

Android 6 and 7 get no new certificate authorities any more. `res/raw/roots.pem` adds four (GTS Root R1 and R4, ISRG Root X1 and X2) for
the map only, so that it keeps loading there when the server's certificate comes from one of those.

For a version without internet, replace `MapServer` and take `INTERNET` out of the manifest. `tools/offline-map` holds a tried script
that makes a small regional PMTiles file, and an untried reader for it.
