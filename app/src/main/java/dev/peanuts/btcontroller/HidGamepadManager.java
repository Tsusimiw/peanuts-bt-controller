package dev.peanuts.btcontroller;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppQosSettings;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages registration of this phone as a Bluetooth HID Gamepad via {@link BluetoothHidDevice}
 * and streams 7-byte {@link GamepadReport} payloads to the connected host tablet.
 */
@SuppressLint("MissingPermission")
public final class HidGamepadManager {

    public enum State {
        UNAVAILABLE,
        BLUETOOTH_OFF,
        REGISTERING,
        READY,
        CONNECTING,
        CONNECTED,
        ERROR
    }

    public interface Listener {
        void onStateChanged(State state, String detail);
    }

    private final Context context;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService hidExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bt-hid-worker");
        t.setDaemon(true);
        return t;
    });

    private static final int MAX_RECONNECT = 5;
    private static final long RECONNECT_DELAY_MS = 3000;
    private static final long KEEPALIVE_MS = 5000;
    private static final long STABLE_CONNECTION_MS = 10_000;

    private BluetoothAdapter adapter;
    private BluetoothHidDevice hidDevice;
    private BluetoothDevice connectedHost;
    private volatile boolean appRegistered;
    private volatile State currentState = State.REGISTERING;

    private BluetoothDevice lastConnectedDevice;
    private int reconnectAttempts;
    private long connectedAtMs;
    private volatile boolean keepaliveRunning;

    private final Object reportLock = new Object();
    private byte[] pendingReport;
    private final byte[] lastSentReport = new byte[GamepadReport.REPORT_BYTES];
    private boolean sendScheduled;

    private final Runnable keepaliveRunnable = new Runnable() {
        @Override
        public void run() {
            if (!keepaliveRunning) return;
            hidExecutor.execute(() -> {
                BluetoothHidDevice dev = hidDevice;
                BluetoothDevice host = connectedHost;
                if (dev != null && host != null && appRegistered) {
                    byte[] report;
                    synchronized (reportLock) {
                        report = Arrays.copyOf(lastSentReport, GamepadReport.REPORT_BYTES);
                    }
                    dev.sendReport(host, GamepadReport.REPORT_ID, report);
                }
            });
            if (keepaliveRunning) {
                mainHandler.postDelayed(this, KEEPALIVE_MS);
            }
        }
    };

    private final Runnable reconnectRunnable = new Runnable() {
        @Override
        public void run() {
            if (connectedHost != null || lastConnectedDevice == null) return;
            final BluetoothDevice target = lastConnectedDevice;
            hidExecutor.execute(() -> {
                if (hidDevice == null || !appRegistered || connectedHost != null) {
                    mainHandler.post(() -> {
                        reconnectAttempts = 0;
                        notifyState(State.READY, "Disconnected — ready to connect");
                    });
                    return;
                }
                boolean ok = hidDevice.connect(target);
                if (!ok) {
                    mainHandler.post(() -> {
                        if (lastConnectedDevice != null && reconnectAttempts < MAX_RECONNECT) {
                            reconnectAttempts++;
                            notifyState(State.CONNECTING,
                                    "Reconnecting (" + reconnectAttempts + "/" + MAX_RECONNECT + ")...");
                            mainHandler.postDelayed(reconnectRunnable, RECONNECT_DELAY_MS);
                        } else {
                            reconnectAttempts = 0;
                            notifyState(State.READY, "Could not reconnect");
                        }
                    });
                }
            });
        }
    };

    public HidGamepadManager(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        BluetoothManager bm = this.context.getSystemService(BluetoothManager.class);
        this.adapter = bm != null ? bm.getAdapter() : null;
    }

    public State getState() {
        return currentState;
    }

    public BluetoothDevice getConnectedHost() {
        return connectedHost;
    }

    public boolean isBluetoothEnabled() {
        return adapter != null && adapter.isEnabled();
    }

    public List<BluetoothDevice> getBondedDevices() {
        List<BluetoothDevice> out = new ArrayList<>();
        if (adapter == null || !adapter.isEnabled()) return out;
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded != null) {
            out.addAll(bonded);
        }
        return out;
    }

    public void start() {
        if (adapter == null) {
            notifyState(State.UNAVAILABLE, "Device does not support Bluetooth");
            return;
        }
        if (!adapter.isEnabled()) {
            notifyState(State.BLUETOOTH_OFF, "Turn on Bluetooth to continue");
            return;
        }
        if (hidDevice != null) {
            if (!appRegistered) {
                registerHidApp();
            }
            return;
        }
        notifyState(State.REGISTERING, "Opening Bluetooth HID profile...");
        boolean ok = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE);
        if (!ok) {
            notifyState(State.UNAVAILABLE, "Bluetooth HID Device profile unavailable on this phone");
        }
    }

    public void stop() {
        lastConnectedDevice = null;
        stopKeepalive();
        mainHandler.removeCallbacks(reconnectRunnable);
        hidExecutor.execute(() -> {
            if (hidDevice != null && connectedHost != null) {
                hidDevice.disconnect(connectedHost);
            }
            if (hidDevice != null && appRegistered) {
                hidDevice.unregisterApp();
            }
            appRegistered = false;
            connectedHost = null;
            if (adapter != null && hidDevice != null) {
                adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice);
                hidDevice = null;
            }
        });
    }

    public void connect(BluetoothDevice target) {
        if (target == null) return;
        hidExecutor.execute(() -> {
            if (hidDevice == null || !appRegistered) {
                notifyState(State.ERROR, "HID profile not ready yet");
                return;
            }
            if (connectedHost != null && !connectedHost.equals(target)) {
                hidDevice.disconnect(connectedHost);
            }
            notifyState(State.CONNECTING, "Connecting to " + safeName(target) + "...");
            boolean ok = hidDevice.connect(target);
            if (!ok) {
                notifyState(State.READY, "Connect rejected; try pairing again on tablet");
            }
        });
    }

    public void disconnect() {
        lastConnectedDevice = null;
        reconnectAttempts = 0;
        mainHandler.removeCallbacks(reconnectRunnable);
        stopKeepalive();
        hidExecutor.execute(() -> {
            if (hidDevice != null && connectedHost != null) {
                hidDevice.disconnect(connectedHost);
            }
        });
    }

    /**
     * Queues a report update; intermediate frames are coalesced so Bluetooth always receives the newest input state.
     */
    public void sendReport(byte[] report) {
        if (!appRegistered || hidDevice == null || connectedHost == null) return;
        synchronized (reportLock) {
            if (pendingReport == null && Arrays.equals(report, lastSentReport)) {
                return;
            }
            if (pendingReport != null && Arrays.equals(report, pendingReport)) {
                return;
            }
            pendingReport = Arrays.copyOf(report, GamepadReport.REPORT_BYTES);
            if (sendScheduled) return;
            sendScheduled = true;
        }
        hidExecutor.execute(this::flushReport);
    }

    private void flushReport() {
        while (true) {
            byte[] next;
            synchronized (reportLock) {
                next = pendingReport;
                pendingReport = null;
                if (next == null) {
                    sendScheduled = false;
                    return;
                }
            }
            BluetoothHidDevice dev = hidDevice;
            BluetoothDevice host = connectedHost;
            if (dev == null || host == null || !appRegistered) {
                synchronized (reportLock) {
                    sendScheduled = false;
                }
                return;
            }
            boolean sent = dev.sendReport(host, GamepadReport.REPORT_ID, next);
            if (sent) {
                System.arraycopy(next, 0, lastSentReport, 0, GamepadReport.REPORT_BYTES);
            }
        }
    }

    private void registerHidApp() {
        BluetoothHidDevice dev = hidDevice;
        if (dev == null) return;

        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "Peanuts Phone Controller",
                "Virtual Switch-layout Bluetooth Gamepad",
                "Peanuts",
                BluetoothHidDevice.SUBCLASS2_GAMEPAD,
                GamepadReport.REPORT_DESCRIPTOR
        );

        BluetoothHidDeviceAppQosSettings qos = new BluetoothHidDeviceAppQosSettings(
                BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
                800,
                9,
                0,
                11250,
                BluetoothHidDeviceAppQosSettings.MAX
        );

        boolean started = dev.registerApp(sdp, null, qos, hidExecutor, hidCallback);
        if (!started) {
            notifyState(State.ERROR, "Failed to register HID gamepad app");
        }
    }

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile != BluetoothProfile.HID_DEVICE) return;
            hidDevice = (BluetoothHidDevice) proxy;
            registerHidApp();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile != BluetoothProfile.HID_DEVICE) return;
            stopKeepalive();
            mainHandler.removeCallbacks(reconnectRunnable);
            appRegistered = false;
            connectedHost = null;
            hidDevice = null;
            notifyState(State.REGISTERING, "HID profile disconnected");
        }
    };

    private final BluetoothHidDevice.Callback hidCallback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
            appRegistered = registered;
            if (registered) {
                if (pluggedDevice != null && hidDevice != null
                        && hidDevice.getConnectionState(pluggedDevice) == BluetoothProfile.STATE_CONNECTED) {
                    connectedHost = pluggedDevice;
                    notifyState(State.CONNECTED, "Connected to " + safeName(pluggedDevice));
                } else {
                    notifyState(State.READY, "Ready — tap Connect to select your tablet");
                }
            } else {
                stopKeepalive();
                mainHandler.removeCallbacks(reconnectRunnable);
                connectedHost = null;
                notifyState(State.ERROR, "HID registration stopped");
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                connectedHost = device;
                lastConnectedDevice = device;
                connectedAtMs = android.os.SystemClock.elapsedRealtime();
                mainHandler.removeCallbacks(reconnectRunnable);
                synchronized (reportLock) {
                    Arrays.fill(lastSentReport, (byte) 0);
                }
                if (hidDevice != null) {
                    hidDevice.sendReport(device, GamepadReport.REPORT_ID, new byte[GamepadReport.REPORT_BYTES]);
                }
                startKeepalive();
                notifyState(State.CONNECTED, "Connected to " + safeName(device));
            } else if (state == BluetoothProfile.STATE_CONNECTING) {
                notifyState(State.CONNECTING, "Connecting to " + safeName(device) + "...");
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                stopKeepalive();
                boolean wasStable = (android.os.SystemClock.elapsedRealtime() - connectedAtMs)
                        >= STABLE_CONNECTION_MS;
                if (device != null && device.equals(connectedHost)) {
                    connectedHost = null;
                }
                if (wasStable) {
                    reconnectAttempts = 0;
                }
                if (lastConnectedDevice != null && appRegistered && reconnectAttempts < MAX_RECONNECT) {
                    reconnectAttempts++;
                    notifyState(State.CONNECTING,
                            "Reconnecting (" + reconnectAttempts + "/" + MAX_RECONNECT + ")...");
                    mainHandler.postDelayed(reconnectRunnable, RECONNECT_DELAY_MS);
                } else {
                    reconnectAttempts = 0;
                    notifyState(State.READY, "Disconnected — ready to connect");
                }
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            if (hidDevice == null) return;
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && id == GamepadReport.REPORT_ID) {
                hidDevice.replyReport(device, type, id, Arrays.copyOf(lastSentReport, GamepadReport.REPORT_BYTES));
            } else {
                hidDevice.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            }
        }

        @Override
        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            // Report protocol is used; nothing extra needed.
        }
    };

    private void startKeepalive() {
        keepaliveRunning = true;
        mainHandler.removeCallbacks(keepaliveRunnable);
        mainHandler.postDelayed(keepaliveRunnable, KEEPALIVE_MS);
    }

    private void stopKeepalive() {
        keepaliveRunning = false;
        mainHandler.removeCallbacks(keepaliveRunnable);
    }

    private void notifyState(State state, String detail) {
        currentState = state;
        mainHandler.post(() -> listener.onStateChanged(state, detail));
    }

    public static String safeName(BluetoothDevice d) {
        if (d == null) return "Unknown";
        String n = d.getName();
        return n != null && !n.trim().isEmpty() ? n : d.getAddress();
    }
}
