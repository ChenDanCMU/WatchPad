# WatchPad

English · [简体中文](README.zh-CN.md)

Use an Android watch as a wireless touchpad and keyboard for a computer running [KDE Connect](https://kdeconnect.kde.org/). The watch connects directly to KDE Connect over Wi-Fi or Tailscale. No phone or additional desktop server is required.

## Pair a computer

1. Use a watch running Android 9 or later and a desktop running KDE Connect with protocol **8** and the **Remote Input** plugin enabled. The interface is designed for a 408 × 502 portrait display with rounded corners.
2. Connect both devices to the same trusted network. Open WatchPad and select the computer. For Tailscale, connect both devices to the same tailnet and enter the computer’s Tailscale IPv4 address in the device list.
3. Request pairing **from the watch**. Check that the codes match, then accept the request for **Watch Pad** on the computer.

WatchPad opens the touchpad automatically when the last computer reconnects. To switch computers, **hold the keyboard icon** and tap another connected computer. Hold a computer’s name to manage pairing.

**Language:** The first launch uses Chinese on a Chinese-language system and English otherwise. Tap **中文** or **EN** at the top of the device list to switch. WatchPad remembers the selection.

## Gestures

| On the watch | On the computer |
| --- | --- |
| Slide one finger | Move the pointer |
| Tap once or twice | Left-click or double-click |
| Hold outside the keyboard icon, then move | Drag until you lift your finger |
| Tap with two fingers | Right-click |
| Slide two fingers vertically | Scroll with the content following your fingers |
| Tap the keyboard icon | Open the keyboard |
| Hold the keyboard icon | Return to the device list |

The touchpad ignores the system Back action to prevent accidental exits. Other screens use normal system navigation.

## Type or dictate

Click the field you want to type into on the computer. Individual keys and shortcuts take effect immediately. The shortcut layout targets Windows.

To review a message first, open the text editor. Use the system input method, the built-in character keys, or speech recognition. Tap **Send** to send the whole draft without adding Enter. Check the desktop before retrying: the draft stays selected and KDE Connect does not confirm insertion into the target app.

Speech recognition depends on the watch’s installed services. If the voice button is unavailable, try the microphone on the system keyboard. The speech provider may process audio online.

## Connection tips and privacy

- Discovery uses UDP port 1716. Guest networks and firewalls can prevent devices from reaching one another. Check KDE Connect’s network permissions on a trusted network. mDNS-only discovery and protocol 7 are unsupported.
- A saved Tailscale address directs discovery through the VPN instead of broadcasting on Wi-Fi. Clear the address and save to resume local discovery.
- The watch stores its pairing key in Android Keystore and remembers trusted peer certificates, the last computer and an optional IP address locally. Pair only with computers you trust. Input goes to the focused desktop window.

## Build from source

Install JDK 17, Android SDK Platform 34, Build Tools 34.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME` or specify the Android SDK path in an untracked `local.properties` file.

```sh
./gradlew :app:packageWatch
adb install -r dist/WatchPad.apk
```

In Windows PowerShell use `.\gradlew.bat :app:packageWatch`. The task produces a **debug-signed** APK. The application ID is `watch.pad`. To keep existing pairings, update with the same signing key. Uninstalling clears the pairing identity.

### Gesture checks

With the app installed and a single test device attached, run:

```sh
./gradlew :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w watch.pad.test/watch.pad.GestureChecks
adb uninstall watch.pad.test
```

The checks use an isolated touchpad and do not send clicks to a computer. Check pairing, language switching and desktop input separately on real devices.
