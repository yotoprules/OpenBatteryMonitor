# Other monitors

OpenBatteryMonitor was made for, and has only been tried on, the Ancel BM300 Pro (BM7). Since 1.5 it also speaks to its older
relatives. That part is written from published notes and checked against a simulated monitor, not a real one.

| Monitor | Works out as | Basis |
| --- | --- | --- |
| Ancel BM300 Pro, BM7 | BM7 | Tried on a real one |
| Ancel BM200, QuickLynks BM6, Sealey BT2020 | BM6 | Published notes. Not tried |
| QuickLynks BM2 and its rebrands | BM2 | Published notes. Not tried |

## BM200 / BM6

The BM7's protocol with another key, which ends in `0100009`. Readings, history, cranking results, battery type and charging
test. Differences handled:

- The whole history cannot be fetched at once, so it is read in pages of 8,000 records that overlap by one.
- A cranking result carries its age in 2-minute steps, not a time. The clock command is not sent.
- Battery type codes have no voltage digit. The monitor is for 12 V only.
- The first five readings after connecting can be wrong and are skipped.

## BM2

A protocol of its own, with a key that ends in `1882466`. It sends `F5 volts(3 digits) status(1 digit) charge` every second by
itself. History: `E7 01` gives the size, `E3 00 00 size(4)` fetches it all, oldest first, voltage only.

- No temperature, cranking results or battery type.
- Published notes disagree about the status digit. The app calls 13.2 V and above charging, also to find trips.

## Working out which one it is

Names are not reliable: some BM200s call themselves BM6. For anything not named BM300 or BM7, the app listens for 2.5 seconds,
then asks for a reading with each key in turn. Nothing else is sent until it knows. The result is kept.

## Not supported

- Jump starters that also show the battery, such as the Ancel BS400 (named "Engine Booster") and the JS series. They use almost
  the same protocol, but also take a command that starts an engine, so the app leaves them alone.
- Monitors for which no notes were found, such as the BM3. A diagnostic log from an owner would help.

## Sources

[bm6-ble-protocol](https://github.com/antonkostryukov/bm6-ble-protocol),
[vehicle-ble-monitor](https://github.com/thatchmanai/vehicle-ble-monitor),
[batmon-ha](https://github.com/fl4p/batmon-ha),
[bm2-battery-monitor](https://github.com/KrystianD/bm2-battery-monitor),
[BMGateway](https://github.com/marcomc/BMGateway) and
[haxrob's BM2 notes](https://haxrob.net/bm2/bm2-reversing-the-ble-protocol-of-the-bm2-battery-monitor/). Facts only; no code was copied.
