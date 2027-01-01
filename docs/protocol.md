# How the BM300 Pro talks

What this app relies on, for firmware 2.2. `Proto.java` and `Session.java` hold the code, and `tests/ProtoTest.java` the tests.

- History: `D15505 start(3) end(3)`, newest first. The trailer `FFFEFE` carries no length and the last
  packet is not padded, unlike the BM6. Readings fall on odd minutes.
- Driving counters, in live readings and after an engine stop: hard acceleration and braking. A BM300 Pro with firmware 2.2 sent 0 in every
  reading and stop seen so far, and the Ancel app reads them without showing them. The app shows them only above 0.
- History flags, low digit: 8 below zero, 4 stop (next word: driving counters), 2 start, 1 power cut
  (next word: Unix time).
- Cranking: `D15503 status volts(2) ms(2) unixtime(4) FFFFFE samples FFFEFE`. The BM6 has an age here instead.
- Clock: `D15509 unixtime(4)`, sent on every connection.
- Battery type: `D15508 VK`, V = 1/2/3 for 6/12/24 V. K: 1 lead, EFB or gel, 2 AGM, 3 custom smart, 4 custom by
  voltage, 5 lithium, 6 and 7 custom lithium; add 7 for energy storage. Custom kinds send a table in two frames.
- Charging test: `D1550401`, `02`, `03`; reply `D1550403 status idle(2) revving(2) ripple mV(2)`,
  status 1 good, 2 high, 3 low.

Command 02 (lock/unlock) is never sent. Firmware updates are not supported.

## Sources

Protocol facts come from slydiman/bm7-battery-monitor, marcomc/bmgateway, antonkostryukov/bm6-ble-protocol, ilVolpi/bm6-pro and
caduaraxa/zm6-battery-monitor, and from watching one real monitor. "Ancel app" in the [README](../README.md#what-has-been-tested)
means that a command was read from version 1.1.12 of the official app. No code was copied from any of them.
