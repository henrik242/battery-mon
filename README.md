# Battery Mon

An Android app that shows the status of a Meritsun LiFePO4 battery over Bluetooth LE. It replaces
the vendor app (`com.meritsuser.bmsforAndroid3`). It talks to the battery's BMS directly. There is
no cloud service, account, ads or tracking.

## Features

- State of charge, and time to full or empty at the present current
- Pack voltage, current, power and temperature
- The voltage of each cell, with the spread between the highest and lowest cell
- Remaining, full charge and rated capacity, cycle count and heater state
- Alarms from the BMS: temperature limits, over-charge, over-discharge, over-current, short circuit
- Frames with a bad checksum are dropped, so a corrupt reading is never shown
- A home screen widget with the state of charge, the current and the time of the last reading
- A demo with a made-up battery, for trying the app without one

## Tested with

- Meritsun Lithium PRO III 200Ah HEAT (model `LFP200-PRO-III`): LiFePO4, 12.8 V, 200 Ah
  (2560 Wh), 4 cells, with heater. It shows up in the Bluetooth list as `M-12V200Ah-<number>`.

Other Meritsun batteries that work with the vendor app `com.meritsuser.bmsforAndroid3` probably use
the same protocol, but they are not tested.

## Use

1. Open the app and allow Nearby devices access.
2. Pick the battery from the list. Meritsun batteries have names such as `M-12V200Ah-0187`.
3. The app remembers the battery and connects to it each time you open the app. It reads the
   battery every 2 seconds and reconnects when the link drops.

The BMS accepts one connection at a time. The app disconnects when it goes to the background, so
other apps can connect. Close the vendor app before you use this one.

The widget shows the last reading the app saved. While a widget is placed, the app also tries to
read the battery in the background every 30 minutes.

At the edge of Bluetooth range the first connection attempts often fail. The app tries again
after 1, 2, 4 and 8 seconds, then every 10 seconds.

## Command-line tool

`tools/meritsun-poll.py` reads the battery once from a Linux computer with BlueZ, for example a
Raspberry Pi with Venus OS, and prints the same values as the app. It needs only `dbus-python` and
PyGObject, which Venus OS has.

```
meritsun-poll            # first battery named M-12V*
meritsun-poll -j         # JSON
meritsun-poll AA:BB:CC:DD:EE:FF -v
```

It connects, reads one frame and disconnects, so the app can still connect between polls.

## Build

Requirements: JDK 21 or later and the Android SDK with API 37.2. Open the project in the latest
Android Studio, or use Gradle:

```sh
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:runDebug             # install and launch on a device (ANDROID_SERIAL picks one)
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug            # lint
```

The BMS protocol is described in [AGENTS.md](AGENTS.md).

Releases are built by GitHub Actions. They go to Google Play, and each GitHub release has the
APK, which installs without Play. See [fastlane/README.md](fastlane/README.md).

## Privacy

The app collects no data. See [PRIVACY.md](PRIVACY.md).

## License

[GNU General Public License v2.0 or later](LICENSE) (GPL-2.0-or-later).
