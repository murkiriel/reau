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

## The Tripper Pod route lab (`pod/PodRouteSimTest`)

Not a gate: it does nothing unless it is given `-e simpodTrace <name>`. It plays a route (a trace of the navigation messages of Android Auto, in real time; `assets/simpod/*.trace`, or
`file:<name>` for `<external files dir>/simpod/<name>.trace`) through the real receiver (a fake Android Auto speaks the real protocol to it) and the pod's own pipeline, with a fake
pod in the process and no radio, and writes what the pod was shown (`frames.csv`, `guidance.csv` and one picture of the display for each `mark`) to `<external files dir>/simpod/<name>/`:

```
adb -s <emulator> shell am instrument -w -e simpodTrace rotaA -e class com.reau.app.pod.PodRouteSimTest com.reau.app.dev.test/com.reau.app.KeepAppStateRunner
adb -s <emulator> pull /sdcard/Android/data/com.reau.app.dev/files/simpod/rotaA
```

The pictures are a schematic of the display drawn from the bytes of the frame, not a photograph of a pod. The traces of the routes are made of OpenStreetMap-based routing (distances
only, no coordinates): the messages are synthesised, not recorded from Android Auto. Their streets have made-up names ("Rua 1", "Rua 2"...). Route data derived from OpenStreetMap, © OpenStreetMap contributors (ODbL).

The traces: `rotaA` (an avenue, three right turns and the arrival), `rotaB` (a dense city stretch with a recalculation), `rotaC` (close maneuvers, a roundabout with its exit number and a slight turn),
`rotaD1` (the navigation ends 10 m from the destination), `rotaD2` (it ends 40 m from it, after a recalculation), `rotaD1b` and `rotaD2b` (the same route as `rotaD1`, ending 20 m and 30 m from the destination; all four are arrivals, which go up to 200 m), and `rotaAj` and
`rotaBj` (the first two again). In `rotaC`, `rotaD1`, `rotaD2`, `rotaD1b`, `rotaD2b`, `rotaAj` and `rotaBj` the distance of a new maneuver comes 40 to 100 ms after its type, as in real rides; `rotaA` and `rotaB` send the two together.
