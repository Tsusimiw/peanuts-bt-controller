package dev.peanuts.btcontroller;

import java.util.Arrays;

/**
 * Standard Bluetooth HID Gamepad descriptor and 7-byte input report tailored for Android + Peanuts Native.
 *
 * <p>Linux hid-input maps HID Button usages 1..15 sequentially starting at BTN_GAMEPAD (0x130):
 * 1=BUTTON_A (bottom), 2=BUTTON_B (right), 3=BUTTON_C, 4=BUTTON_X (left), 5=BUTTON_Y (top),
 * 6=BUTTON_Z, 7=BUTTON_L1, 8=BUTTON_R1, 9=BUTTON_L2, 10=BUTTON_R2,
 * 11=BUTTON_SELECT, 12=BUTTON_START, 13=BUTTON_MODE, 14=BUTTON_THUMBL, 15=BUTTON_THUMBR.
 *
 * <p>Peanuts Native maps external pads by position by default (input_map.c), so:
 * bottom (BUTTON_A) -> Switch B, right (BUTTON_B) -> Switch A,
 * left (BUTTON_X) -> Switch Y, top (BUTTON_Y) -> Switch X.
 */
public final class GamepadReport {
    public static final int REPORT_ID = 1;
    public static final int REPORT_BYTES = 7;

    // Button bit positions matching Linux hid-input.c + Android Generic.kl
    public static final int BIT_B_BOTTOM = 1 << 0;  // HID Button 1  -> KEYCODE_BUTTON_A -> Switch B
    public static final int BIT_A_RIGHT  = 1 << 1;  // HID Button 2  -> KEYCODE_BUTTON_B -> Switch A
    // bit 2 = HID Button 3 (KEYCODE_BUTTON_C, unused)
    public static final int BIT_Y_LEFT   = 1 << 3;  // HID Button 4  -> KEYCODE_BUTTON_X -> Switch Y
    public static final int BIT_X_TOP    = 1 << 4;  // HID Button 5  -> KEYCODE_BUTTON_Y -> Switch X
    // bit 5 = HID Button 6 (KEYCODE_BUTTON_Z, unused)
    public static final int BIT_L        = 1 << 6;  // HID Button 7  -> KEYCODE_BUTTON_L1 -> Switch L
    public static final int BIT_R        = 1 << 7;  // HID Button 8  -> KEYCODE_BUTTON_R1 -> Switch R
    public static final int BIT_ZL       = 1 << 8;  // HID Button 9  -> KEYCODE_BUTTON_L2 -> Switch ZL
    public static final int BIT_ZR       = 1 << 9;  // HID Button 10 -> KEYCODE_BUTTON_R2 -> Switch ZR
    public static final int BIT_MINUS    = 1 << 10; // HID Button 11 -> KEYCODE_BUTTON_SELECT -> Switch Minus
    public static final int BIT_PLUS     = 1 << 11; // HID Button 12 -> KEYCODE_BUTTON_START -> Switch Plus
    public static final int BIT_HOME     = 1 << 12; // HID Button 13 -> KEYCODE_BUTTON_MODE -> In-game menu
    public static final int BIT_LS       = 1 << 13; // HID Button 14 -> KEYCODE_BUTTON_THUMBL -> Switch L3
    public static final int BIT_RS       = 1 << 14; // HID Button 15 -> KEYCODE_BUTTON_THUMBR -> Switch R3

    // Hat switch values (1..8 = N..NW clockwise, 0 = centered / null state)
    public static final int HAT_CENTER = 0;
    public static final int HAT_N  = 1;
    public static final int HAT_NE = 2;
    public static final int HAT_E  = 3;
    public static final int HAT_SE = 4;
    public static final int HAT_S  = 5;
    public static final int HAT_SW = 6;
    public static final int HAT_W  = 7;
    public static final int HAT_NW = 8;

    public static final byte[] REPORT_DESCRIPTOR = new byte[] {
            (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop Ctrls)
            (byte) 0x09, (byte) 0x05,       // Usage (Game Pad)
            (byte) 0xA1, (byte) 0x01,       // Collection (Application)
            (byte) 0x85, (byte) REPORT_ID,  //   Report ID (1)

            // 16 Buttons (2 bytes)
            (byte) 0x05, (byte) 0x09,       //   Usage Page (Button)
            (byte) 0x19, (byte) 0x01,       //   Usage Minimum (0x01)
            (byte) 0x29, (byte) 0x10,       //   Usage Maximum (0x10)
            (byte) 0x15, (byte) 0x00,       //   Logical Minimum (0)
            (byte) 0x25, (byte) 0x01,       //   Logical Maximum (1)
            (byte) 0x75, (byte) 0x01,       //   Report Size (1)
            (byte) 0x95, (byte) 0x10,       //   Report Count (16)
            (byte) 0x81, (byte) 0x02,       //   Input (Data,Var,Abs)

            // 8-way Hat Switch (4 bits) + 4-bit padding (1 byte total)
            (byte) 0x05, (byte) 0x01,       //   Usage Page (Generic Desktop Ctrls)
            (byte) 0x09, (byte) 0x39,       //   Usage (Hat switch)
            (byte) 0x15, (byte) 0x01,       //   Logical Minimum (1)
            (byte) 0x25, (byte) 0x08,       //   Logical Maximum (8)
            (byte) 0x35, (byte) 0x00,       //   Physical Minimum (0)
            (byte) 0x46, (byte) 0x3B, (byte) 0x01, // Physical Maximum (315)
            (byte) 0x65, (byte) 0x14,       //   Unit (Degrees)
            (byte) 0x75, (byte) 0x04,       //   Report Size (4)
            (byte) 0x95, (byte) 0x01,       //   Report Count (1)
            (byte) 0x81, (byte) 0x42,       //   Input (Data,Var,Abs,Null)
            (byte) 0x75, (byte) 0x04,       //   Report Size (4)
            (byte) 0x95, (byte) 0x01,       //   Report Count (1)
            (byte) 0x81, (byte) 0x03,       //   Input (Const,Var,Abs)

            // Left Stick (X, Y) and Right Stick (Z, Rz), -127..127 (4 bytes)
            (byte) 0x05, (byte) 0x01,       //   Usage Page (Generic Desktop Ctrls)
            (byte) 0x09, (byte) 0x30,       //   Usage (X)
            (byte) 0x09, (byte) 0x31,       //   Usage (Y)
            (byte) 0x09, (byte) 0x32,       //   Usage (Z)
            (byte) 0x09, (byte) 0x35,       //   Usage (Rz)
            (byte) 0x15, (byte) 0x81,       //   Logical Minimum (-127)
            (byte) 0x25, (byte) 0x7F,       //   Logical Maximum (127)
            (byte) 0x75, (byte) 0x08,       //   Report Size (8)
            (byte) 0x95, (byte) 0x04,       //   Report Count (4)
            (byte) 0x81, (byte) 0x02,       //   Input (Data,Var,Abs)

            (byte) 0xC0                     // End Collection
    };

    public int buttons;
    public int hat = HAT_CENTER;
    public byte lx;
    public byte ly;
    public byte rx;
    public byte ry;

    public void encode(byte[] out) {
        out[0] = (byte) (buttons & 0xFF);
        out[1] = (byte) ((buttons >> 8) & 0xFF);
        out[2] = (byte) (hat & 0x0F);
        out[3] = lx;
        out[4] = ly;
        out[5] = rx;
        out[6] = ry;
    }

    public byte[] toBytes() {
        byte[] out = new byte[REPORT_BYTES];
        encode(out);
        return out;
    }

    public static byte floatToAxis(float v) {
        float clamped = Math.max(-1f, Math.min(1f, v));
        int scaled = Math.round(clamped * 127f);
        if (scaled < -127) scaled = -127;
        if (scaled > 127) scaled = 127;
        return (byte) scaled;
    }

    public static boolean sameBytes(byte[] a, byte[] b) {
        return Arrays.equals(a, b);
    }
}
