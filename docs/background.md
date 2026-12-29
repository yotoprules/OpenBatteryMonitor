# With the app closed

Since 1.5 the app no longer stays connected while it is closed. An alarm starts a short look every 15 minutes (5, 15, 30, 60 or
always, in Settings). It searches for up to 15 seconds, takes a few readings and any engine start, and disconnects.

- The monitor records its own history, so nothing is lost there. It is fetched when the app opens, or after six hours.
- A broken alarm limit keeps the connection for up to about two minutes, to see whether it lasts.
- With routes switched on, the phone's motion detector brings the next look forward, at least three minutes after the last. The
  connection then stays up while the engine runs. After 30 minutes without moving it is taken for a battery charger.
- After a lost connection the app looks again at once, then after 1, 2, 4 and 8 minutes, up to the usual wait.
- Android may delay alarms by some minutes while the phone sleeps.
