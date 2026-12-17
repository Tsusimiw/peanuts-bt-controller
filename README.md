# Peanuts BT Controller

Standalone Android app (Android 9+ / API 28+) that turns your phone into a **Bluetooth HID Gamepad** with a Nintendo Switch layout, designed to work out of the box with **Peanuts Native** running on a tablet.

No changes to `peanuts-native` or root access are required.

## How it works

1. The phone registers with Android's `BluetoothHidDevice` API (`SUBCLASS1_GAMEPAD`) using a standard 7-byte HID Gamepad report:
   - 15 gamepad buttons mapped to Linux `hid-input` / Android `Generic.kl` keycodes (`A/B/X/Y`, `L/R/ZL/ZR`, `Minus/Plus`, `Home`, `LS/RS`)
   - 8-way Hat Switch D-Pad (`AXIS_HAT_X` / `AXIS_HAT_Y`)
   - Dual analog sticks (`AXIS_X/Y` and `AXIS_Z/RZ`)
2. Face buttons are arranged in Nintendo Switch layout (`X` top, `A` right, `B` bottom, `Y` left) and emit positional HID usages that match Peanuts Native's default external controller mapping (`dm/host/android/input_map.c`).
3. Includes a dedicated **`L+R`** button at the bottom center for joining Peanuts Native's multiplayer Players window (`JoinScreen`), and **`HOME`** (`KEYCODE_BUTTON_MODE`) to open the in-game menu.

## Building

Open `C:\Orca\00\peanuts-bt-controller` in **Android Studio** (or build with Gradle + Android SDK 35 installed):

```bash
gradle assembleDebug
```

Install the generated APK (`app/build/outputs/apk/debug/app-debug.apk`) on your **phone**.

## Pairing & Playing

1. Open **Peanuts BT Controller** on your phone and allow Bluetooth permissions.
2. Tap **Pair / Discover** on the phone, then pair with the phone from your **tablet's Bluetooth settings**.
3. Tap **Connect Tablet** on the phone and select your tablet.
4. Launch **Peanuts Native** on the tablet — it will detect the phone as an external Bluetooth controller automatically (and you can verify or remap buttons under **Settings → Controls → Controllers**).
