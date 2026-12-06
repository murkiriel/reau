# Instrumented tests (`app/src/androidTest`)

These tests run inside the app's process, on an Android device. They are written for an **emulator** (`scripts/emu/run_instrumented.py` runs one process per
class and never touches a phone). Running one on a real phone is possible, but read this first.

## Running one class on a phone

```
adb -s <serial> shell am instrument -w -e class com.reau.app.<package>.<Class> com.reau.app.dev.test/com.reau.app.KeepAppStateRunner
```

Always name the serial (`-s`) and run ONE class per `am instrument`. Never `am force-stop` the app while a run is going.

## The tests that change the phone's system

Some tests change what belongs to the whole device, not to the app: the Wi-Fi radio, the system's location, the battery simulation (`dumpsys battery`),
doze, battery saver, the screen (`KEYCODE_SLEEP`) and the app's battery exemption. They are:

- `service/BatteryOnDeviceTest`, `service/SystemEventsOnDeviceTest`, `service/DeviceStateOnDeviceTest`, `dash/DashWifiManagerTest` (every test), and
- `service/ProjectionEndToEndTest.fiveMinutesWithTheScreenOffAndTheDashNeverGoesASecondWithoutAFrame`.

On a real phone they are **skipped** (listed as skipped, never as passed) unless the run says so explicitly:

```
adb -s <serial> shell am instrument -w -e allowDeviceChanges true -e class com.reau.app.service.BatteryOnDeviceTest com.reau.app.dev.test/com.reau.app.KeepAppStateRunner
```

An emulator is recognised by its hardware (`ranchu`, `goldfish`), product or model (`DeviceKind`); a generic system image on a real phone is a phone.

Every system change goes into a book (`SystemChanges`, `UndoLedger`) BEFORE it is made, with the command that undoes it: the test's tearDown runs it, and if the run
dies in the middle, the next run's runner runs it first, before any test. A change is undone to how it was: the Wi-Fi goes back on only if it was on, the location off
only if it was off, battery saver off only if it was off, the battery exemption as it was. New tests that change the system use `SystemChanges` and the
`SystemChangesGuard` rule; do not call `dumpsys battery`, `svc wifi`, `input keyevent KEYCODE_SLEEP` or the like directly.

## What the runner keeps and puts back

`KeepAppStateRunner` copies the app's preferences when the run starts and puts them back when it ends, so the settings, the dash's name and the rider's choices come
back. A run that dies leaves the copy; `TestStateStarter` (a provider of the debug build, first in the process) puts it back when the next process starts, before
`Application.onCreate` reads a setting, whether that process is a new run or the rider opening the app. For the run, the debug build's "pretend to be another
maker" choice is off; it comes back with the copy.
