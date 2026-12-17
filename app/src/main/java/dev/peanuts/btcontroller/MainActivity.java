package dev.peanuts.btcontroller;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Hosts the fullscreen Bluetooth HID Gamepad UI and connection controls.
 */
public final class MainActivity extends Activity implements HidGamepadManager.Listener {

    private static final int REQ_BT_PERMS = 1001;
    private static final int REQ_DISCOVERABLE = 1002;
    private static final int REQ_NOTIF_PERM = 1003;

    private HidGamepadManager hidManager;
    private GamepadCanvasView gamepadView;
    private View statusDot;
    private TextView statusText;
    private Button connectBtn;
    private Button discoverBtn;
    private Button hapticsBtn;
    private Button editBtn;
    private Button resetBtn;
    private boolean hapticsOn = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111318);

        // Compact top bar for Bluetooth connection and controller options
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xFF181C24);
        int padH = dp(12);
        int padV = dp(6);
        topBar.setPadding(padH, padV, padH, padV);

        statusDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotLp.setMarginEnd(dp(8));
        statusDot.setLayoutParams(dotLp);
        statusDot.setBackgroundColor(0xFFF59E0B);
        topBar.addView(statusDot);

        statusText = new TextView(this);
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(13f);
        statusText.setText("Initializing Bluetooth HID...");
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(statusText, textLp);

        hapticsBtn = makeBarButton("Haptics: ON");
        hapticsBtn.setOnClickListener(v -> {
            hapticsOn = !hapticsOn;
            gamepadView.setHapticsEnabled(hapticsOn);
            hapticsBtn.setText(hapticsOn ? "Haptics: ON" : "Haptics: OFF");
        });
        topBar.addView(hapticsBtn);

        discoverBtn = makeBarButton("Pair / Discover");
        discoverBtn.setOnClickListener(v -> requestDiscoverable());
        topBar.addView(discoverBtn);

        connectBtn = makeBarButton("Connect Tablet");
        connectBtn.setOnClickListener(v -> onConnectClicked());
        topBar.addView(connectBtn);

        editBtn = makeBarButton("Edit Layout");
        editBtn.setOnClickListener(v -> toggleEditMode());
        topBar.addView(editBtn);

        resetBtn = makeBarButton("Reset");
        resetBtn.setBackgroundColor(0xFFEF4444);
        resetBtn.setOnClickListener(v -> gamepadView.resetLayout());
        resetBtn.setVisibility(View.GONE);
        topBar.addView(resetBtn);

        root.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        gamepadView = new GamepadCanvasView(this);
        root.addView(gamepadView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        hideSystemBars();

        hidManager = new HidGamepadManager(this, this);
        gamepadView.setOnReportListener(hidManager::sendReport);

        ensureBluetoothPermissionsAndStart();

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{ Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIF_PERM);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (hasBluetoothPermissions() && hidManager.getState() == HidGamepadManager.State.BLUETOOTH_OFF
                && hidManager.isBluetoothEnabled()) {
            hidManager.start();
        }
    }

    @Override
    protected void onDestroy() {
        stopControllerService();
        if (hidManager != null) {
            hidManager.stop();
        }
        super.onDestroy();
    }

    private Button makeBarButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12f);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0xFF283040);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(34));
        lp.setMarginStart(dp(8));
        b.setLayoutParams(lp);
        b.setPadding(dp(12), 0, dp(12), 0);
        return b;
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                ctrl.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void ensureBluetoothPermissionsAndStart() {
        if (hasBluetoothPermissions()) {
            hidManager.start();
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            List<String> perms = new ArrayList<>();
            perms.add(Manifest.permission.BLUETOOTH_CONNECT);
            perms.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            perms.add(Manifest.permission.BLUETOOTH_SCAN);
            if (Build.VERSION.SDK_INT >= 33) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            requestPermissions(perms.toArray(new String[0]), REQ_BT_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BT_PERMS) {
            if (hasBluetoothPermissions()) {
                hidManager.start();
            } else {
                onStateChanged(HidGamepadManager.State.ERROR, "Bluetooth permission required");
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void requestDiscoverable() {
        if (!hasBluetoothPermissions()) {
            ensureBluetoothPermissionsAndStart();
            return;
        }
        Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120);
        startActivityForResult(intent, REQ_DISCOVERABLE);
    }

    private void onConnectClicked() {
        if (!hasBluetoothPermissions()) {
            ensureBluetoothPermissionsAndStart();
            return;
        }
        if (hidManager.getState() == HidGamepadManager.State.CONNECTED) {
            hidManager.disconnect();
            return;
        }
        if (hidManager.getState() == HidGamepadManager.State.ERROR
                || hidManager.getState() == HidGamepadManager.State.UNAVAILABLE) {
            hidManager.start();
            return;
        }
        if (!hidManager.isBluetoothEnabled()) {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }

        List<BluetoothDevice> bonded = hidManager.getBondedDevices();
        if (bonded.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No paired tablet found")
                    .setMessage("Tap 'Pair / Discover' on this phone, then pair with this phone in your tablet's Bluetooth settings. After pairing, tap 'Connect Tablet'.")
                    .setPositiveButton("Bluetooth Settings", (d, w) -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }

        List<String> names = new ArrayList<>();
        for (BluetoothDevice d : bonded) {
            names.add(HidGamepadManager.safeName(d) + " (" + d.getAddress() + ")");
        }

        new AlertDialog.Builder(this)
                .setTitle("Select Tablet")
                .setItems(names.toArray(new String[0]), (d, which) -> hidManager.connect(bonded.get(which)))
                .setNeutralButton("Open BT Settings", (d, w) -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toggleEditMode() {
        boolean entering = !gamepadView.isEditMode();
        gamepadView.setEditMode(entering);
        editBtn.setText(entering ? "Done" : "Edit Layout");
        editBtn.setBackgroundColor(entering ? 0xFF10B981 : 0xFF283040);
        connectBtn.setVisibility(entering ? View.GONE : View.VISIBLE);
        discoverBtn.setVisibility(entering ? View.GONE : View.VISIBLE);
        hapticsBtn.setVisibility(entering ? View.GONE : View.VISIBLE);
        resetBtn.setVisibility(entering ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onStateChanged(HidGamepadManager.State state, String detail) {
        statusText.setText(detail);
        switch (state) {
            case CONNECTED:
                statusDot.setBackgroundColor(0xFF10B981);
                connectBtn.setText("Disconnect");
                Toast.makeText(this, detail, Toast.LENGTH_SHORT).show();
                startControllerService(detail);
                break;
            case CONNECTING:
                statusDot.setBackgroundColor(0xFFF59E0B);
                connectBtn.setText("Connecting...");
                break;
            case REGISTERING:
                statusDot.setBackgroundColor(0xFFF59E0B);
                connectBtn.setText("Connect Tablet");
                break;
            case READY:
                statusDot.setBackgroundColor(0xFF3B82F6);
                connectBtn.setText("Connect Tablet");
                stopControllerService();
                break;
            case BLUETOOTH_OFF:
                statusDot.setBackgroundColor(0xFFF59E0B);
                connectBtn.setText("Turn On BT");
                break;
            case UNAVAILABLE:
            case ERROR:
                statusDot.setBackgroundColor(0xFFEF4444);
                connectBtn.setText("Retry");
                stopControllerService();
                break;
        }
    }

    private void startControllerService(String deviceDetail) {
        Intent intent = new Intent(this, ControllerService.class);
        intent.putExtra("device_name", deviceDetail);
        startForegroundService(intent);
        requestBatteryExemption();
    }

    private void stopControllerService() {
        stopService(new Intent(this, ControllerService.class));
    }

    @SuppressLint("BatteryLife")
    private void requestBatteryExemption() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
            try {
                Intent intent = new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        android.net.Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception ignored) {
            }
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
