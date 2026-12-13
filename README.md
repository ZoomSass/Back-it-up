<p align="center">
  <img src="docs/icon.png" width="112" alt="Back It Up icon: a Back key with the arrow backing up">
</p>

<h1 align="center">Back It Up</h1>

<p align="center">
  <b>It presses Back for you. That's the whole app.</b>
</p>

<p align="center">
  <img src="docs/demo.gif" width="720" alt="Animation: unfolding a locked phone shows the PIN pad without Back It Up, and the lock screen with it">
</p>

When you unfold your phone while it's on the lock screen, it goes straight to PIN entry. Back It Up presses Back for you, so your lock screen and notifications show instead. That's pretty much it.

## Install

Requires Android 11 or newer. Made and tested on the Galaxy Z Fold 8, and should work on other foldables.

1. Download `BackItUp-1.0.apk` from [Releases](../../releases/latest) and install it.
2. Open Back It Up and tap **Set it up**. The app walks you through the rest.

Android greys out the Accessibility switch for apps installed outside an app store, so setup has one extra step: allowing it in App info. If that option is missing, turn off **Auto Blocker** first.

## Settings

| Setting | What it does |
| --- | --- |
| **Back It Up** | Turns the app on or off. |
| **Fancy fade** | Hides the PIN pad behind a quick black fade while Back It Up presses Back. |

## FAQ

**Does it read my PIN?**
No. It never sees, stores or enters your PIN. It only checks whether the PIN pad is on screen.

**Does it unlock my phone?**
No. Your phone stays locked. You see your lock screen instead of the PIN pad.

**Why does it need Accessibility?**
It's the only way an app can notice the PIN pad and press Back. It has no internet permission.

## How it works

- An accessibility service watches for an unfold while the phone is locked, using the hinge, the device posture and the screen size.
- When the PIN pad appears, it presses Back once.
- The fade is a black overlay that's already in place before the inner screen lights up, then fades out.
- A 1-pixel invisible window stops One UI's app freezer from pausing the app, so it reacts straight away.

## Building

Requires JDK 17+ and the Android SDK.

```
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/BackItUp-<version>.apk`.

## Licence

GPL-3.0. See [LICENSE](LICENSE).
