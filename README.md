# CB350Link: control Spotify from the left switch of your Honda CB350

CB350Link is a free iPhone app for the Honda CB350, H'ness CB350 and CB350RS. The left handlebar
switch controls the music app that is playing: Spotify, YouTube Music, podcasts and others.
You do not need the Honda RoadSync app.

Honda RoadSync on iPhone [controls only Apple Music](https://global.honda/en/voice-control-system/en-top/faq.html).

<p align="center"><img src="docs/images/app.png" width="300" alt="CB350Link home screen"></p>

> **Status: not tested on a bike yet.** The app compiles, the protocol tests pass, and it starts in the
> iOS Simulator. The Bluetooth messages come from another project's test on a real CB350RS. If you try it,
> please open an issue with your model, your model year and the Bluetooth log.

## Buttons

| Left switch | Action |
|---|---|
| Up | previous track |
| Down | next track |
| Left or right | play / pause |
| Hold down | pause |
| Hold left | give the buttons to the phone (when the meter has them) |
| Hold right | give the buttons back to the meter |

You can also tap a key in the app. Use this to test your music app without the bike.

## Meter icons

Tap the gauge button to turn the phone icons on the meter on or off: phone, navigation, music, message,
mute and no network. The app shows whether the meter accepted the command.

These six icons are all that a phone can change. The CB350 has an LCD with fixed segments, and the meter reports
that it supports icons only. It cannot show your own text, pictures or layout.

## Install

1. Open the latest successful run on the [Build page](https://github.com/oohsai/CB350Link/actions/workflows/build.yml).
2. Download `CB350Link-unsigned-ipa` and unzip it. GitHub asks you to sign in.
3. Install `CB350Link.ipa` with [Sideloadly](https://sideloadly.io), [SideStore](https://sidestore.io) or
   [AltStore](https://altstore.io). With a free Apple ID, the app expires after 7 days and you must refresh it.

The app cannot be on the App Store. It uses a private iOS framework (MediaRemote) to control other apps.

## Pair the bike

The meter remembers one phone. Stop the bike in a safe place first.

1. Remove Honda RoadSync, or turn off its Bluetooth permission.
2. In iOS **Settings → Bluetooth**, forget any `HONDA BTU` device.
3. Turn the ignition on.
4. Hold both buttons on the left of the meter until the display flashes.
5. Go to **Bluetooth reset**, change it to **Yes**, and confirm. The Bluetooth icon flashes.
6. In CB350Link, tap **Set up my bike**, then **Find my bike**, then `HONDA BTU …`.
7. Accept the pairing request if iOS shows one.

After that, the app connects when you turn the key. Do not swipe the app away in the app switcher,
because iOS does not restart an app that you force-quit.

## How it differs from ScooterLink

CB350Link is based on [ScooterLink](https://github.com/gdorgian/ScooterLink), which was built on a PCX125.

| | PCX125 (ScooterLink) | CB350 (CB350Link) |
|---|---|---|
| Meter | colour screen | icons only, so there is no screen or colour code |
| Security | RSA and AES key exchange | not needed for the buttons, so the app does not do it |
| Hold a button | the button repeats | the meter sends a separate code, so fast double presses count |

Details: [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Build it yourself

You need a Mac with Xcode 16 or later and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```bash
cp App/Config/Signing.example.xcconfig App/Config/Signing.xcconfig   # add your Team ID and a bundle ID
App/install-device.sh <your-iphone-identifier>                       # xcrun devicectl list devices
```

- `App/build-ipa.sh` builds the unsigned IPA.
- `App/run-tests.sh` runs the protocol tests. It needs only the Xcode Command Line Tools.

## Safety

- The app does not look for the meter's firmware-update service, so it cannot write to it.
- It writes only the button setup, the phone mode request and the icon command.
- It has no account, no network access and no location access.
- Do not use your phone while you ride.

## Credits

- [ScooterLink](https://github.com/gdorgian/ScooterLink) (MIT): the original app, its protocol notes and the MediaRemote method.
- [Handlebar Link](https://github.com/Massacre80/handlebar-link): the protocol test on a real CB350RS. CB350Link uses its
  published findings and none of its code.

CB350Link is an independent project. Honda does not endorse or support it. "Honda", "CB350", "H'ness" and "RoadSync"
are trademarks of their owners. License: [MIT](LICENSE).
