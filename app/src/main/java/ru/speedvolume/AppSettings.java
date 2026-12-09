package ru.speedvolume;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import ru.speedvolume.core.BluetoothRoutePolicy;
import ru.speedvolume.core.VolumeCurve;

final class AppSettings {
    final SharedPreferences preferences;

    AppSettings(Context context) {
        preferences = context.getSharedPreferences("speed_volume", Context.MODE_PRIVATE);
    }

    VolumeCurve curve() {
        try {
            String saved = preferences.getString("curve", null);
            if (saved == null) return VolumeCurve.defaults();
            JSONArray array = new JSONArray(saved);
            ArrayList<VolumeCurve.Point> points = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONArray point = array.getJSONArray(i);
                points.add(new VolumeCurve.Point(point.getInt(0), point.getInt(1)));
            }
            return new VolumeCurve(points);
        } catch (JSONException | IllegalArgumentException e) {
            return VolumeCurve.defaults();
        }
    }

    void saveCurve(VolumeCurve curve) {
        JSONArray array = new JSONArray();
        for (VolumeCurve.Point point : curve.points()) {
            JSONArray item = new JSONArray();
            item.put(point.speed);
            item.put(point.volume);
            array.put(item);
        }
        preferences.edit().putString("curve", array.toString()).apply();
    }

    int riseIntervalMs() {
        int legacySeconds = clampSeconds(preferences.getInt("rise_seconds", preferences.getInt("step_seconds", 2)));
        return clampIntervalMs(preferences.getInt("rise_interval_ms", legacySeconds * 1_000));
    }
    int fallIntervalMs() {
        int legacySeconds = clampSeconds(preferences.getInt("fall_seconds", 1));
        return clampIntervalMs(preferences.getInt("fall_interval_ms", legacySeconds * 1_000));
    }
    void saveRiseIntervalMs(int value) { preferences.edit().putInt("rise_interval_ms", clampIntervalMs(value)).apply(); }
    void saveFallIntervalMs(int value) { preferences.edit().putInt("fall_interval_ms", clampIntervalMs(value)).apply(); }
    private int clampIntervalMs(int value) { return value < 1_000 ? 500 : Math.min(10_000, value / 1_000 * 1_000); }
    private int clampSeconds(int value) { return Math.max(1, Math.min(10, value)); }

    boolean anyBluetoothDevice() { return preferences.getBoolean("any_bluetooth_device", true); }
    Set<String> bluetoothDevices() {
        return new HashSet<>(preferences.getStringSet("bluetooth_devices", new HashSet<>()));
    }
    void saveBluetoothDevices(boolean any, Set<String> addresses) {
        HashSet<String> normalized = new HashSet<>();
        for (String address : addresses) {
            String value = BluetoothRoutePolicy.normalizeAddress(address);
            if (!value.isEmpty()) normalized.add(value);
        }
        preferences.edit().putBoolean("any_bluetooth_device", any)
                .putStringSet("bluetooth_devices", normalized).apply();
    }
}

