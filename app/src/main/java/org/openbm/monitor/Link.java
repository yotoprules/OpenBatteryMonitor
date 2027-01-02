package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;

import java.util.UUID;

/** One Bluetooth connection. Everything after the radio callbacks runs on the main thread. */
final class Link extends BluetoothGattCallback {
    interface Owner extends Session.Io {
        void state(Link l);
        int historyWanted();
        int model();
    }

    static final int OFF = 0, CONNECTING = 1, ON = 2;
    static final UUID SERVICE = uuid("fff0"), WRITE = uuid("fff3"), NOTIFY = uuid("fff4"), CCCD = uuid("2902");

    private final Context ctx;
    private final Handler h;
    private final Owner owner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic out;
    private boolean discovering;
    Session session;
    int state = OFF, rssi;

    Link(Context ctx, Handler h, Owner owner) { this.ctx = ctx; this.h = h; this.owner = owner; }

    private static UUID uuid(String s) { return UUID.fromString("0000" + s + "-0000-1000-8000-00805f9b34fb"); }

    void connect(BluetoothDevice d) {
        if (state != OFF) return;
        state = CONNECTING;
        discovering = false;
        owner.log("connecting");
        gatt = d.connectGatt(ctx, false, this, BluetoothDevice.TRANSPORT_LE);
        h.postDelayed(giveUp, 25000);
        if (gatt == null) close("no gatt");
        else owner.state(this);
    }

    private final Runnable giveUp = new Runnable() {
        @Override public void run() { close("timed out"); }
    };

    private final Runnable discover = new Runnable() {
        @Override public void run() {
            if (gatt == null || discovering || state != CONNECTING) return;
            discovering = true;
            if (!gatt.discoverServices()) close("service discovery refused");
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (session == null) return;
            session.tick(MonitorService.now());
            h.postDelayed(this, 200);
        }
    };

    void close(String why) {
        h.removeCallbacks(giveUp);
        h.removeCallbacks(discover);
        h.removeCallbacks(tick);
        session = null;
        out = null;
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
        if (state == OFF) return;
        state = OFF;
        owner.log("closed: " + why);
        owner.state(this);
    }

    boolean write(byte[] data) {
        if (gatt == null || out == null) return false;
        out.setValue(data);
        return gatt.writeCharacteristic(out);
    }

    /** Carries on in the right way once the kind of monitor is known. */
    void identified(int model) {
        session = Session.of(owner, model);
        session.ready(MonitorService.now(), owner.historyWanted());
    }

    void fast(boolean on) {
        if (gatt != null) gatt.requestConnectionPriority(on
                ? BluetoothGatt.CONNECTION_PRIORITY_HIGH : BluetoothGatt.CONNECTION_PRIORITY_BALANCED);
    }

    void askRssi() { if (gatt != null && state == ON) gatt.readRemoteRssi(); }

    // ---- radio callbacks: hop to the main thread, ignore anything from an old connection

    private void post(final BluetoothGatt from, final Runnable r) {
        h.post(new Runnable() {
            @Override public void run() { if (from == gatt) r.run(); }
        });
    }

    @Override public void onConnectionStateChange(final BluetoothGatt g, final int status, final int now) {
        post(g, new Runnable() {
            @Override public void run() {
                if (now == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    // History packets are 160 bytes, so the default packet size is too small.
                    if (!gatt.requestMtu(247)) h.postDelayed(discover, 300);
                    else h.postDelayed(discover, 3000);
                } else {
                    close("link lost, status " + status);
                }
            }
        });
    }

    @Override public void onMtuChanged(final BluetoothGatt g, final int mtu, int status) {
        post(g, new Runnable() {
            @Override public void run() { owner.log("mtu " + mtu); discover.run(); }
        });
    }

    @Override public void onServicesDiscovered(final BluetoothGatt g, final int status) {
        post(g, new Runnable() {
            @Override public void run() {
                BluetoothGattService s = gatt.getService(SERVICE);
                BluetoothGattCharacteristic in = s == null ? null : s.getCharacteristic(NOTIFY);
                out = s == null ? null : s.getCharacteristic(WRITE);
                BluetoothGattDescriptor d = in == null ? null : in.getDescriptor(CCCD);
                if (out == null || d == null) { close("not a monitor this app knows"); return; }
                out.setWriteType((out.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                        ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                gatt.setCharacteristicNotification(in, true);
                // Android 6 writes the subscription below in this way, and could otherwise choose one without an answer.
                in.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                if (!gatt.writeDescriptor(d)) close("could not subscribe");
            }
        });
    }

    @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, final int status) {
        post(g, new Runnable() {
            @Override public void run() {
                if (status != BluetoothGatt.GATT_SUCCESS) { close("subscribe failed " + status); return; }
                h.removeCallbacks(giveUp);
                state = ON;
                session = Session.of(owner, owner.model());
                session.ready(MonitorService.now(), owner.historyWanted());
                h.post(tick);
                owner.state(Link.this);
                askRssi();
            }
        });
    }

    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
        final byte[] v = c.getValue() == null ? null : c.getValue().clone();
        post(g, new Runnable() {
            @Override public void run() {
                if (session != null && v != null) session.received(v, MonitorService.now());
            }
        });
    }

    @Override public void onReadRemoteRssi(BluetoothGatt g, final int value, int status) {
        post(g, new Runnable() { @Override public void run() { rssi = value; } });
    }
}
