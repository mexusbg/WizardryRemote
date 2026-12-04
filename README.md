# Wizardry Remote

My kids lost the TV remote again, so I built one.

Wizardry Remote is an Android remote for LG TVs. It works over infrared on phones with a blaster, or over Wi-Fi with a paired LG webOS TV.

The button layout is based on the 2020 LG Magic Remote **MR20GA** (part **AKB75855501**). [LG product reference](https://www.lg.com/eg_en/tv-soundbars/tv-accessories/akb75855501/)

[Download the latest APK](https://github.com/mexusbg/WizardryRemote/releases/latest) · [Builds](https://github.com/mexusbg/WizardryRemote/actions/workflows/android.yml)

<img src="docs/remote.png" alt="Wizardry Remote handset showing the keypad, directional pad, scroll wheel and app shortcuts" width="320">

## Getting started

Install the release APK on Android 11 or later. For IR, point the phone at the TV. For Wi-Fi, connect the phone and TV to the same local network, tap the gear on the remote, then pick **Search for TVs** or enter the TV's address manually. Tap **Connect** and accept the prompt on the TV. Choose the button transport under **Settings → Remote buttons → Control method**.

If a TV changes IP address, open **Settings → Your TV → Manage paired TVs**, tap **Edit IP** next to its old address, and save the new one. Use **Connect** when you’re ready. **Forget** removes an individual saved pairing.

The side arrows open **Mouse & keyboard** once the TV is connected. Drag on the touchpad to move, use the narrow strip to scroll, or select **Air mouse** to aim with the phone. You can also type into a TV text field from the phone keyboard. Pointer speed, wheel speed, shake effort, and the air-mouse idle timer are in **Settings → Pointer & wheel**. The app follows Android's font-size setting.

The microphone supports phone dictation and offline English commands. Try “volume up,” “change channel to ninety-five,” or “turn screen off.” See the [voice command catalog](docs/COMMAND-CATALOG.md) and [Wi-Fi button mapping](docs/WIFI-BUTTON-AUDIT.md) for supported actions. Button and app availability varies with TV model, firmware, and region.

Wi-Fi commands need a reachable TV. Use IR to power on a TV that is offline. Set-top box power requires an IR blaster and a compatible LG Universal Remote setup. Quick Access holds also require IR.

## Build from source

Use JDK 17, Python 3.11 or later, Android SDK Platform 36, and Android SDK Build Tools 36.0.0. Set `ANDROID_HOME` to the installed SDK.

```sh
python3 tools/prepare_voice_model.py
./gradlew :app:assembleDebug :app:lintDebug
```

On Windows, use `python` and `gradlew.bat`. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The model preparation script downloads and verifies the offline English speech model. The model is bundled in the APK and recognition runs on the phone in offline mode.

GitHub Actions builds and verifies an APK on pushes and pull requests. Use the release APK for normal upgrades. CI APKs use the runner's debug signing key and may require a separate test install.

## Browser tests

With Node.js and Chrome installed, run `npm ci` and `npm run test:ui` for the browser checks.

## Trademarks

Wizardry Remote is an independent project and is not affiliated with or endorsed by LG Electronics. LG and Magic Remote are registered trademarks of their respective owners.

The bundled font, voice components, and app logos have their own license and attribution notices. [Third-party notices](app/assets/)
