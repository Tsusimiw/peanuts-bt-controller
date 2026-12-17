# Peanuts BT Controller

Turn your Android phone (Android 9+) into a **Bluetooth HID Gamepad** with a Nintendo Switch layout, designed to work out of the box with [**Peanuts Native**](https://github.com/igawa6/peanuts-native) running on a tablet — no root and no modifications to Peanuts Native required.

## Download

Grab the latest installable APK from the [**Releases page**](https://github.com/Tsusimiw/peanuts-bt-controller/releases/latest) and install it on your **phone**.

## Features

- **Standard Bluetooth HID Gamepad (`BluetoothHidDevice`)** — your tablet sees the phone as a real external Bluetooth controller.
- **Nintendo Switch layout** (`X` top, `A` right, `B` bottom, `Y` left) emitting positional HID usages that match Peanuts Native's default external controller mapping automatically.
- **Multi-touch controls**:
  - Left & Right analog sticks + `LS` / `RS` stick clicks
  - 8-way D-Pad (with diagonals & slide)
  - `ZL` / `L` and `ZR` / `R` shoulder buttons
  - `-` (Minus), `HOME` (opens Peanuts Native's in-game menu), `+` (Plus)
  - Dedicated **`L+R`** quick button for joining Peanuts Native's multiplayer Players window
  - Optional button press haptic feedback

## Setup & Pairing

1. Install the APK from [Releases](https://github.com/Tsusimiw/peanuts-bt-controller/releases/latest) on your **phone** and grant Bluetooth permissions.
2. Tap **Pair / Discover** on your phone, then pair with the phone in your **tablet's Bluetooth settings**.
3. Tap **Connect Tablet** on your phone and pick your tablet from the paired devices list.
4. Launch **Peanuts Native** on your tablet — the phone connects automatically as Player 1 (you can also test or remap buttons in **Settings → Controls → Controllers**).

## Building from Source

Open the repository in **Android Studio** or run:

```bash
./gradlew assembleDebug
```

Requires Android SDK 35 and JDK 17+.
