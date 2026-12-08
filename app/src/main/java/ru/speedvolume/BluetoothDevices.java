package ru.speedvolume;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import ru.speedvolume.core.BluetoothRoutePolicy;

final class BluetoothDevices {
    static final class SavedDevice {
        final String address;
        final String name;
        SavedDevice(String address, String name) {
            this.address = BluetoothRoutePolicy.normalizeAddress(address);
            this.name = name == null || name.trim().isEmpty() ? "Bluetooth-устройство" : name;
        }
        String label() { return name + " · …" + suffix(address); }
    }

    private BluetoothDevices() { }

    static boolean hasPermission(Context context) {
        return Build.VERSION.SDK_INT < 31
                || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    static BluetoothAdapter adapter(Context context) {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    @SuppressLint("MissingPermission") // Permission is checked here and may be revoked between binder calls.
    static List<SavedDevice> paired(Context context) {
        List<SavedDevice> result = new ArrayList<>();
        BluetoothAdapter adapter = adapter(context);
        if (adapter == null || !hasPermission(context)) return result;
        try {
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                result.add(new SavedDevice(device.getAddress(), device.getName()));
            }
        } catch (SecurityException | IllegalStateException ignored) { return result; }
        Collections.sort(result, (left, right) -> {
            int order = left.name.compareToIgnoreCase(right.name);
            return order == 0 ? left.address.compareTo(right.address) : order;
        });
        return result;
    }

    static String suffix(String address) {
        return address.length() > 5 ? address.substring(address.length() - 5) : address;
    }
}
