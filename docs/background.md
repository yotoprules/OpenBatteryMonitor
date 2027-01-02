# With the app closed

Since 1.5 the app no longer stays connected while it is closed. An alarm starts a short look every 5 minutes. Any time from 1 to 60
minutes, or a constant connection, can be chosen in Settings (1.5 used 15 minutes). A look searches for up to 15 seconds, takes a few
readings and any engine start, and disconnects.

- The monitor records its own history, so nothing is lost there. It is fetched when the app opens, or after six hours.
- A broken alarm limit keeps the connection for up to about two minutes, to see whether it lasts.
- With routes switched on, the phone's motion detector brings the next look forward, at least three minutes after the last. The
  connection then stays up while the engine runs. After 30 minutes without moving it is taken for a battery charger.
- One look makes at most two connections to a monitor. After a lost connection the next looks come after 1, 2, 4 and 8 minutes, up to
  the usual time.
- After three looks without success the waits double, up to ten minutes or the usual time if that is longer. The motion detector
  shortens them again.
- On a Wi-Fi chosen in the settings there are no looks and no alarms with the app closed. A drive being recorded is finished first. After
  leaving the Wi-Fi a look starts at once, or a minute after the last one, so a weak Wi-Fi that comes and goes does not cause many.

## Recognising a Wi-Fi

Android treats the name of a Wi-Fi as a hint to where you are. It needs the location permission and the phone's location switch. After a
restart of the phone it also needs location allowed all the time, until the app is opened. Without a name the looks carry on as usual.

## Being on time

A sleeping phone limits alarms. [Android's guide](https://developer.android.com/training/monitoring-device-state/doze-standby) gives
once per nine minutes for each app, and [apps that are rarely opened](https://developer.android.com/topic/performance/power/power-details)
get fewer. So 1 or 5 minutes only holds while the phone is in use, unless OpenBM is exempt from battery optimisation. The app then uses
exact alarms.

Android 6 keeps to the nine minutes even for exempt apps. That was read from its alarm code (6.0.1); Android 7 lifts the limit for them.

## In the simulation

Seconds per hour, with a monitor that is heard after two seconds. Real ones can take longer.

| | Connected | Searching |
| --- | --- | --- |
| Every minute | 365 | 106 |
| Every 5 minutes | 77 | 22 |
| Every 15 minutes | 28 | 8 |
| Every minute, monitor out of reach | 0 | 85 |
| Constant connection | 3600 | 0 |
