# CB350Link: use your Honda CB350's meter as a phone display

CB350Link is a free Android app for the Honda CB350, H'ness CB350 and CB350RS with Honda RoadSync.
It shows things from your phone on the bike's own LCD. It adds no hardware and does not change the bike.

<p align="center"><img src="docs/images/app.png" width="300" alt="CB350Link home screen with a preview of the meter"></p>

> **Status: not tested on a bike yet.** The app passes a full test ride against a simulated meter in an Android
> emulator. The simulated meter copies what other projects recorded on real bikes. If you try the app, please open an
> issue with your model, your model year and the Bluetooth log.

## What the meter can show

The LCD works like a calculator: it has fixed segments, so it cannot show text or pictures.
A phone can change two parts of it.

**The clock digits**, from 1:00 to 12:59. Choose what they show:

| Choice | Example | Meaning |
|---|---|---|
| Time | 3:50 | the real time |
| Date | 12:25 | 25 December (month on the left, day on the right) |
| Ride | 1:23 | 1 hour 23 minutes since the bike connected |
| Battery | 8:07 | phone battery at 87 % (tens on the left, ones on the right) |
| My digits | 11:11 | any digits that you choose |
| Next turn | 3:51 | left in 350 m, while you navigate and the turn is less than 1 km away |

The clock has no zero hour. In Ride, Battery and Next turn, 12 on the left means 0.

In Next turn, the last digit is the direction:

| Last digit | Example | Meaning |
|---|---|---|
| 1 | 3:51 | left in 350 m |
| 0 | 3:50 | right in 350 m |
| 5 | 3:55 | 350 m, but look at the map: a roundabout, a U-turn or an unknown arrow |

**Four icons:** calls, navigation, messages and music. Each icon can follow the phone, stay on, blink or stay off.

The phone cannot change the speedometer, warning lights, fuel gauge, odometer or gear display.

If your meter does not follow new digits during a ride, turn the ignition off and on. The meter reads the digits each
time it connects.

## Left switch

| Switch | Action |
|---|---|
| Up | previous track |
| Down | next track |
| Right | play / pause |
| Left | change the clock digits |
| Hold down | mute |
| Hold right | give the switch back to the meter |

## Install

You need Android 12 or later.

1. Open the latest successful run on the [Build page](https://github.com/oohsai/CB350Link/actions/workflows/build.yml).
2. Download `CB350Link-apk` and unzip it. GitHub asks you to sign in.
3. Open `app-debug.apk` on the phone. Allow the installation when Android asks.

Each build has a different signature. To update, uninstall the old version, install the new one and pair the bike again.

## Pair the bike

The meter remembers one phone. Stop the bike in a safe place first.

1. Uninstall Honda RoadSync, or turn off its Nearby devices permission.
2. In the phone's Bluetooth settings, remove any `HONDA BTU` device.
3. Turn the ignition on.
4. Hold SEL and SET on the meter until the display flashes.
5. Go to Bluetooth reset, choose YES and confirm. The Bluetooth icon flashes for 2 minutes.
6. In the app, tap **Find my bike**, then `HONDA BTU …`. Accept the pairing request.
7. Tap **Allow notification access** if you want the navigation icon, the message icon and the next turn.
   If Android blocks this setting, open the app's info page and choose **Allow restricted settings** first.

After that, the app connects when you turn the key. Some phones stop apps in the background. If that happens, turn off
battery optimization for CB350Link.

## Safety and privacy

- **The clock can show a wrong time.** Tap **Disconnect** to restore the real time. If you turn the key off first,
  the last digits can stay until the next connection. You can also set the clock with the buttons on the meter.
- The app does not touch the meter's firmware-update service.
- The app has no internet permission. It checks notifications only for messages and for the next turn.
- The next turn is read from the navigation notification. It needs kilometres and metres, and it can be late or wrong.
- Google Maps gives the direction as a picture. The app compares it with the arrows in the installed Google Maps app.
- Do not use the phone while you ride.

## Build and test

You need JDK 21 and the Android SDK.

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

`android/simulator/meter.py` is a simulated CB350 meter. `android/simulator/ride.py` drives the app against it in an
emulator. CI runs both on every pull request. Protocol details are in [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Credits

- [ScooterLink](https://github.com/gdorgian/ScooterLink) (MIT): the original idea and the first protocol notes.
- [Handlebar Link](https://github.com/Massacre80/handlebar-link) and [OpenSAB](https://github.com/subenoeva/OpenSAB):
  records from real bikes. CB350Link uses their published findings and none of their code.
- The icons come from Google's [Material Icons](https://github.com/google/material-design-icons) (Apache 2.0).

CB350Link is an independent project. Honda does not endorse or support it. "Honda", "CB350", "H'ness" and "RoadSync"
are trademarks of their owners. License: [MIT](LICENSE).
