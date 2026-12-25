# AGENTS.md

Android app that shows the status of a Meritsun LiFePO4 battery over Bluetooth LE
(`no.synth.batterymon`). Replaces the vendor app `com.meritsuser.bmsforAndroid3`.

## Build & Test

- Build: `./gradlew :app:assembleDebug`
- Test: `./gradlew :app:testDebugUnitTest`
- Lint: `./gradlew :app:lintDebug`
- Install + launch: `./gradlew :app:runDebug` (`ANDROID_SERIAL` picks the device)
- Release: the **Release Android** workflow on `main`. See `fastlane/README.md` for secrets and the Play Console.

## Layout

- `bms/MeritsunProtocol`: UUIDs, request, checksum, frame parser and `FrameAssembler`. Pure Kotlin, unit-tested.
- `bms/BmsStatus`: parsed status and derived values (current, power, mode, time left).
- `bms/BmsClient`: scan and connection session as cold flows. Closing the collector closes the GATT link.
- `bms/DemoBms`: made-up battery for Play review (`SavedBattery.isDemo`). Builds real frames, needs no Bluetooth.
- `ui/BatteryViewModel`: saved battery, reconnect loop with backoff. Runs only while the screen is visible,
  because the BMS accepts one connection at a time.
- `ui/Screens`: Compose screens.
- `data/BatteryStore`: the chosen battery, its last reading and the overcharge counter, in SharedPreferences. Shared by app and widget.
- `widget/`: Glance widget showing the last reading. It re-reads the store on `BatteryStore.changes`,
  because a running Glance session only recomposes on update. `RefreshWorker` reads the battery every 30 min while a
  widget is placed, but not while the app is open (`AppVisibility`). The app refreshes the widget when it saves.
- `tools/meritsun-poll.py`: command-line tool that reads one frame and prints it. Python with BlueZ over D-Bus,
  no other dependencies, so it runs on Venus OS. A port of `MeritsunProtocol` and `BmsStatus`: keep them in step.
  Test the parser with `--parse <frame>`.

## Protocol

Nordic UART service `6e400001-b5a3-f393-e0a9-e50e24dcca9e`: write to `...0002`, notifications on `...0003`.
Send `:000250000E03~` every 2 s. The reply is a 140-character ASCII hex frame, split over notifications.
Checksum: the 2 hex characters before `~` are `~(sum of chars between ':' and checksum) & 0xFF`.

Status frame, by character index:

| Index   | Field                                            |
|---------|--------------------------------------------------|
| 0       | `:`                                              |
| 1-24    | header                                           |
| 25-88   | 16 cell voltages, u16 mV, 0 = no cell            |
| 89-92   | charge current, u16, 10 mA                       |
| 93-96   | discharge current, u16, 10 mA                    |
| 97-98   | temperature, u8, +40 °C offset                   |
| 99-104  | unknown (3 bytes, `28` when idle)                |
| 105-108 | state code, alarm codes in `BmsStatus.Alarm`. Not reliable for mode: reads `F000` while charging |
| 109-110 | heater, 0 = off                                  |
| 111-114 | unknown (vendor app calls it added capacity)     |
| 115-118 | cycles                                           |
| 119-122 | unknown                                          |
| 123-124 | state of charge, %                               |
| 125-128 | remaining capacity, 0.1 Ah                       |
| 129-132 | full charge capacity, 0.1 Ah                     |
| 133-136 | rated capacity, 0.1 Ah                           |
| 137-138 | checksum                                         |
| 139     | `~`                                              |

## Code Guidelines

- Manual constructor injection, no DI framework.
- Use Timber for logging, never `println` or `Log.*`.
- Never use the Kotlin `!!` operator.

## Writing Style (commits, comments, docs)

- Keep commit messages and code comments brief. No emojis, no long dashes.
- No AI attribution in commits or PRs.
- Never push. The repository owner pushes.
