package dev.peanuts.btcontroller;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@SuppressLint("MissingPermission")
public final class BleHidManager {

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

    private static UUID uuid16(int shortId) {
        return UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", shortId));
    }

    private static final UUID HID_SERVICE = uuid16(0x1812);
    private static final UUID DEVICE_INFO_SERVICE = uuid16(0x180A);

    private static final UUID HID_INFORMATION = uuid16(0x2A4A);
    private static final UUID REPORT_MAP = uuid16(0x2A4B);
    private static final UUID HID_REPORT = uuid16(0x2A4D);
    private static final UUID HID_CONTROL_POINT = uuid16(0x2A4C);
    private static final UUID PROTOCOL_MODE = uuid16(0x2A4E);

    private static final UUID PNP_ID = uuid16(0x2A50);
    private static final UUID MANUFACTURER_NAME = uuid16(0x2A29);

    private static final UUID CCCD = uuid16(0x2902);
    private static final UUID REPORT_REFERENCE = uuid16(0x2908);

    private static final long KEEPALIVE_MS = 5000;

    private final Context context;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private BluetoothManager btManager;
    private BluetoothAdapter adapter;
    private BluetoothGattServer gattServer;
    private BluetoothLeAdvertiser advertiser;
    private BluetoothGattCharacteristic inputReportChar;
    private BluetoothDevice connectedHost;
    private volatile boolean notificationsEnabled;
    private volatile State currentState = State.REGISTERING;
    private volatile boolean keepaliveRunning;
    private boolean advertising;

    private final Object reportLock = new Object();
    private final byte[] lastSentReport = new byte[GamepadReport.REPORT_BYTES];

    private final Runnable keepaliveRunnable = new Runnable() {
        @Override
        @SuppressWarnings("deprecation")
        public void run() {
            if (!keepaliveRunning) return;
            BluetoothDevice host = connectedHost;
            if (host != null && gattServer != null && inputReportChar != null && notificationsEnabled) {
                byte[] report;
                synchronized (reportLock) {
                    report = Arrays.copyOf(lastSentReport, GamepadReport.REPORT_BYTES);
                }
                inputReportChar.setValue(report);
                gattServer.notifyCharacteristicChanged(host, inputReportChar, false);
            }
            if (keepaliveRunning) {
                mainHandler.postDelayed(this, KEEPALIVE_MS);
            }
        }
    };

    public BleHidManager(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        btManager = this.context.getSystemService(BluetoothManager.class);
        adapter = btManager != null ? btManager.getAdapter() : null;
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
        if (bonded != null) out.addAll(bonded);
        return out;
    }

    public void start() {
        if (adapter == null || btManager == null) {
            notifyState(State.UNAVAILABLE, "Bluetooth not available");
            return;
        }
        if (!adapter.isEnabled()) {
            notifyState(State.BLUETOOTH_OFF, "Turn on Bluetooth to continue");
            return;
        }
        if (gattServer != null) {
            if (!advertising) startAdvertising();
            return;
        }
        notifyState(State.REGISTERING, "Setting up BLE gamepad...");
        gattServer = btManager.openGattServer(context, gattCallback);
        if (gattServer == null) {
            notifyState(State.UNAVAILABLE, "Could not open BLE GATT server");
            return;
        }
        addDeviceInfoService();
    }

    public void stop() {
        stopKeepalive();
        stopAdvertising();
        if (gattServer != null) {
            if (connectedHost != null) {
                gattServer.cancelConnection(connectedHost);
            }
            gattServer.close();
            gattServer = null;
        }
        connectedHost = null;
        notificationsEnabled = false;
        inputReportChar = null;
    }

    public void connect(BluetoothDevice target) {
        if (!advertising) startAdvertising();
    }

    public void disconnect() {
        stopKeepalive();
        if (gattServer != null && connectedHost != null) {
            gattServer.cancelConnection(connectedHost);
        }
        connectedHost = null;
        notificationsEnabled = false;
        notifyState(State.READY, "Ready — connect from tablet Bluetooth settings");
    }

    @SuppressWarnings("deprecation")
    public void sendReport(byte[] report) {
        BluetoothDevice host = connectedHost;
        if (host == null || gattServer == null || inputReportChar == null || !notificationsEnabled) return;
        byte[] copy;
        synchronized (reportLock) {
            if (Arrays.equals(report, lastSentReport)) return;
            System.arraycopy(report, 0, lastSentReport, 0, GamepadReport.REPORT_BYTES);
            copy = Arrays.copyOf(report, GamepadReport.REPORT_BYTES);
        }
        inputReportChar.setValue(copy);
        gattServer.notifyCharacteristicChanged(host, inputReportChar, false);
    }

    @SuppressWarnings("deprecation")
    private void addDeviceInfoService() {
        BluetoothGattService dis = new BluetoothGattService(
                DEVICE_INFO_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY);

        BluetoothGattCharacteristic mfr = new BluetoothGattCharacteristic(
                MANUFACTURER_NAME,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ);
        mfr.setValue("Peanuts".getBytes());
        dis.addCharacteristic(mfr);

        BluetoothGattCharacteristic pnp = new BluetoothGattCharacteristic(
                PNP_ID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ);
        pnp.setValue(new byte[]{0x02, 0x00, 0x00, 0x01, 0x00, 0x00, 0x01});
        dis.addCharacteristic(pnp);

        gattServer.addService(dis);
    }

    @SuppressWarnings("deprecation")
    private void addHidService() {
        BluetoothGattService hid = new BluetoothGattService(
                HID_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY);

        BluetoothGattCharacteristic hidInfo = new BluetoothGattCharacteristic(
                HID_INFORMATION,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED);
        hidInfo.setValue(new byte[]{0x11, 0x01, 0x00, 0x02});
        hid.addCharacteristic(hidInfo);

        BluetoothGattCharacteristic reportMap = new BluetoothGattCharacteristic(
                REPORT_MAP,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED);
        reportMap.setValue(GamepadReport.REPORT_DESCRIPTOR);
        hid.addCharacteristic(reportMap);

        inputReportChar = new BluetoothGattCharacteristic(
                HID_REPORT,
                BluetoothGattCharacteristic.PROPERTY_READ | BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED);
        inputReportChar.setValue(new byte[GamepadReport.REPORT_BYTES]);

        BluetoothGattDescriptor cccd = new BluetoothGattDescriptor(
                CCCD,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
                        | BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED);
        cccd.setValue(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE);
        inputReportChar.addDescriptor(cccd);

        BluetoothGattDescriptor reportRef = new BluetoothGattDescriptor(
                REPORT_REFERENCE,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED);
        reportRef.setValue(new byte[]{GamepadReport.REPORT_ID, 0x01});
        inputReportChar.addDescriptor(reportRef);

        hid.addCharacteristic(inputReportChar);

        BluetoothGattCharacteristic controlPoint = new BluetoothGattCharacteristic(
                HID_CONTROL_POINT,
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED);
        hid.addCharacteristic(controlPoint);

        BluetoothGattCharacteristic protocolMode = new BluetoothGattCharacteristic(
                PROTOCOL_MODE,
                BluetoothGattCharacteristic.PROPERTY_READ
                        | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
                        | BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED);
        protocolMode.setValue(new byte[]{0x01});
        hid.addCharacteristic(protocolMode);

        gattServer.addService(hid);
    }

    private void startAdvertising() {
        if (advertising) return;
        advertiser = adapter.getBluetoothLeAdvertiser();
        if (advertiser == null) {
            notifyState(State.ERROR, "BLE advertising not available");
            return;
        }

        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setConnectable(true)
                .setTimeout(0)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .build();

        AdvertiseData data = new AdvertiseData.Builder()
                .addServiceUuid(new ParcelUuid(HID_SERVICE))
                .build();

        AdvertiseData scanResponse = new AdvertiseData.Builder()
                .setIncludeDeviceName(true)
                .build();

        advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback);
    }

    private void stopAdvertising() {
        if (advertiser != null && advertising) {
            advertiser.stopAdvertising(advertiseCallback);
        }
        advertising = false;
    }

    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override
        public void onStartSuccess(AdvertiseSettings settingsInEffect) {
            advertising = true;
            if (connectedHost == null) {
                notifyState(State.READY, "Ready — connect from tablet Bluetooth settings");
            }
        }

        @Override
        public void onStartFailure(int errorCode) {
            advertising = false;
            notifyState(State.ERROR, "BLE advertising failed (error " + errorCode + ")");
        }
    };

    private final BluetoothGattServerCallback gattCallback = new BluetoothGattServerCallback() {

        @Override
        public void onServiceAdded(int status, BluetoothGattService service) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                notifyState(State.ERROR, "Failed to add BLE service");
                return;
            }
            if (service.getUuid().equals(DEVICE_INFO_SERVICE)) {
                addHidService();
            } else if (service.getUuid().equals(HID_SERVICE)) {
                startAdvertising();
            }
        }

        @Override
        public void onConnectionStateChange(BluetoothDevice device, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedHost = device;
                synchronized (reportLock) {
                    Arrays.fill(lastSentReport, (byte) 0);
                }
                startKeepalive();
                notifyState(State.CONNECTED, "Connected to " + safeName(device));
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                boolean wasOurs = device.equals(connectedHost);
                if (wasOurs) {
                    connectedHost = null;
                    notificationsEnabled = false;
                    stopKeepalive();
                    synchronized (reportLock) {
                        Arrays.fill(lastSentReport, (byte) 0);
                    }
                }
                if (!advertising) startAdvertising();
                if (wasOurs) {
                    notifyState(State.READY, "Disconnected — waiting for reconnection...");
                }
            }
        }

        @Override
        public void onCharacteristicReadRequest(BluetoothDevice device, int requestId,
                int offset, BluetoothGattCharacteristic characteristic) {
            if (gattServer == null) return;
            UUID uuid = characteristic.getUuid();
            byte[] value;

            if (uuid.equals(HID_INFORMATION)) {
                value = new byte[]{0x11, 0x01, 0x00, 0x02};
            } else if (uuid.equals(REPORT_MAP)) {
                value = GamepadReport.REPORT_DESCRIPTOR;
            } else if (uuid.equals(HID_REPORT)) {
                synchronized (reportLock) {
                    value = Arrays.copyOf(lastSentReport, GamepadReport.REPORT_BYTES);
                }
            } else if (uuid.equals(PROTOCOL_MODE)) {
                value = new byte[]{0x01};
            } else if (uuid.equals(MANUFACTURER_NAME)) {
                value = "Peanuts".getBytes();
            } else if (uuid.equals(PNP_ID)) {
                value = new byte[]{0x02, 0x00, 0x00, 0x01, 0x00, 0x00, 0x01};
            } else {
                value = characteristic.getValue();
                if (value == null) value = new byte[0];
            }

            if (offset >= value.length) {
                gattServer.sendResponse(device, requestId,
                        BluetoothGatt.GATT_SUCCESS, offset, new byte[0]);
            } else {
                gattServer.sendResponse(device, requestId,
                        BluetoothGatt.GATT_SUCCESS, offset,
                        Arrays.copyOfRange(value, offset, value.length));
            }
        }

        @Override
        public void onDescriptorReadRequest(BluetoothDevice device, int requestId,
                int offset, BluetoothGattDescriptor descriptor) {
            if (gattServer == null) return;
            UUID uuid = descriptor.getUuid();
            byte[] value;

            if (uuid.equals(CCCD)) {
                value = notificationsEnabled
                        ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
            } else if (uuid.equals(REPORT_REFERENCE)) {
                value = new byte[]{GamepadReport.REPORT_ID, 0x01};
            } else {
                value = descriptor.getValue();
                if (value == null) value = new byte[0];
            }

            gattServer.sendResponse(device, requestId,
                    BluetoothGatt.GATT_SUCCESS, offset, value);
        }

        @Override
        public void onDescriptorWriteRequest(BluetoothDevice device, int requestId,
                BluetoothGattDescriptor descriptor, boolean preparedWrite,
                boolean responseNeeded, int offset, byte[] value) {
            if (gattServer == null) return;
            if (descriptor.getUuid().equals(CCCD)) {
                notificationsEnabled = value != null && value.length > 0 && (value[0] & 0x01) != 0;
            }
            if (responseNeeded) {
                gattServer.sendResponse(device, requestId,
                        BluetoothGatt.GATT_SUCCESS, 0, value);
            }
        }

        @Override
        public void onCharacteristicWriteRequest(BluetoothDevice device, int requestId,
                BluetoothGattCharacteristic characteristic, boolean preparedWrite,
                boolean responseNeeded, int offset, byte[] value) {
            if (gattServer == null) return;
            if (responseNeeded) {
                gattServer.sendResponse(device, requestId,
                        BluetoothGatt.GATT_SUCCESS, 0, value);
            }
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
