package ru.speedvolume;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRouter;
import android.os.Build;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ru.speedvolume.core.BluetoothRoutePolicy;

/** Observes audio profiles; never connects devices or changes the system's audio route. */
final class MediaRouteDetector implements AutoCloseable {
    static final class Route {
        final boolean bluetooth;
        final boolean selectedConnected;
        final boolean streaming;
        final String key;
        final String message;
        final String diagnostic;

        Route(boolean bluetooth, boolean selectedConnected, boolean streaming, String key, String message, String diagnostic) {
            this.bluetooth = bluetooth;
            this.selectedConnected = selectedConnected;
            this.streaming = streaming;
            this.key = key;
            this.message = message;
            this.diagnostic = diagnostic;
        }
    }

    private final Context context;
    private final AudioManager audio;
    private final MediaRouter router;
    private final BluetoothAdapter adapter;
    private final Runnable changed;
    private final Map<Integer, BluetoothProfile> profiles = new HashMap<>();
    private final Set<Integer> binding = new HashSet<>();
    private long retryAt;
    private boolean closed;
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
            synchronized (MediaRouteDetector.this) {
                if (closed) { closeProxy(profile, proxy); return; }
                BluetoothProfile old = profiles.put(profile, proxy);
                binding.remove(profile);
                if (old != null && old != proxy) closeProxy(profile, old);
            }
            changed.run();
        }
        @Override public void onServiceDisconnected(int profile) {
            synchronized (MediaRouteDetector.this) {
                profiles.remove(profile);
                binding.remove(profile);
                retryAt = SystemClock.elapsedRealtime() + 2_000;
            }
            changed.run();
        }
    };

    MediaRouteDetector(Context context, AudioManager audio, Runnable changed) {
        this.context = context.getApplicationContext();
        this.audio = audio;
        router = (MediaRouter) context.getSystemService(Context.MEDIA_ROUTER_SERVICE);
        adapter = BluetoothDevices.adapter(context);
        this.changed = changed;
    }

    @SuppressLint("MissingPermission") // Checked before every poll; revocation is caught below.
    synchronized Route current(AppSettings settings) {
        String header = "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n";
        if (!BluetoothDevices.hasPermission(context)) {
            return blocked("permission", "Разрешите доступ «Устройства поблизости»", header + "Нет разрешения BLUETOOTH_CONNECT");
        }
        if (adapter == null || closed) return blocked("unavailable", "Bluetooth недоступен", header + "Bluetooth-адаптер недоступен");
        try {
            if (!adapter.isEnabled()) {
                binding.clear();
                return blocked("off", "Включите Bluetooth", header + "Bluetooth выключен");
            }
            ensureProfiles();
            Map<String, BluetoothRoutePolicy.Endpoint> endpoints = new HashMap<>();
            StringBuilder details = new StringBuilder(header);
            details.append(settings.anyBluetoothDevice() ? "Фильтр: любое Bluetooth-аудио\n"
                    : "Фильтр: выбранных устройств — " + settings.bluetoothDevices().size() + "\n");
            for (Map.Entry<Integer, BluetoothProfile> entry : profiles.entrySet()) {
                String profileName = entry.getKey() == BluetoothProfile.A2DP ? "A2DP" : "LE Audio";
                try {
                    List<BluetoothDevice> devices = entry.getValue().getConnectedDevices();
                    if (devices.isEmpty()) details.append(profileName).append(": нет подключения\n");
                    for (BluetoothDevice device : devices) {
                        boolean playing = isPlaying(entry.getValue(), device, details);
                        String address = BluetoothRoutePolicy.normalizeAddress(device.getAddress());
                        String name = device.getName();
                        BluetoothRoutePolicy.Endpoint old = endpoints.get(address);
                        endpoints.put(address, new BluetoothRoutePolicy.Endpoint(address, name,
                                playing || (old != null && old.playing)));
                        details.append(profileName).append(": ").append(name == null ? "Bluetooth-аудио" : name)
                                .append(" · …").append(BluetoothDevices.suffix(address))
                                .append(playing ? " — передаёт медиа\n" : " — подключено\n");
                    }
                } catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
                    details.append(profileName).append(": данные временно недоступны\n");
                }
            }
            if (profiles.isEmpty()) details.append("Профили Bluetooth: ожидание ответа Android\n");

            List<BluetoothRoutePolicy.Output> outputs = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    List<AudioDeviceInfo> devices = audio.getAudioDevicesForAttributes(attributes);
                    details.append("Маршрут медиа: ");
                    if (devices.isEmpty()) details.append("не сообщён");
                    for (AudioDeviceInfo device : devices) {
                        outputs.add(new BluetoothRoutePolicy.Output(isBluetooth(device), usableAddress(device)));
                        details.append(outputName(device)).append(' ');
                    }
                    details.append('\n');
                } catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
                    // This optional query must never prevent checking actual A2DP streaming.
                    details.append("Маршрут медиа: запрос недоступен (").append(e.getClass().getSimpleName()).append(")\n");
                }
            }
            boolean legacyBluetooth = false;
            try {
                MediaRouter.RouteInfo selected = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
                legacyBluetooth = selected != null && selected.getDeviceType() == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH;
                details.append("Выбор системы: ").append(legacyBluetooth ? "Bluetooth" : "другой / неизвестно").append('\n');
            } catch (SecurityException | IllegalStateException | IllegalArgumentException ignored) { }
            details.append("Доступные аудиовыходы: ");
            try {
                for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    details.append(outputName(device)).append(' ');
                }
            } catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
                details.append("список недоступен");
            }
            if (!BluetoothDevices.hasPermission(context)) {
                return blocked("permission", "Разрешите доступ «Устройства поблизости»", header + "Разрешение Bluetooth отозвано");
            }
            List<BluetoothRoutePolicy.Endpoint> connected = new ArrayList<>(endpoints.values());
            boolean selectedConnected = BluetoothRoutePolicy.hasSelectedConnection(settings.anyBluetoothDevice(),
                    settings.bluetoothDevices(), connected);
            // Playback is never required. It only prevents treating an active phone/wired
            // output as a silent, connected Bluetooth route when Android gives no BT route.
            boolean mediaActive = audio.isMusicActive();
            BluetoothRoutePolicy.Decision decision = BluetoothRoutePolicy.evaluate(settings.anyBluetoothDevice(),
                    settings.bluetoothDevices(), connected, outputs, legacyBluetooth, mediaActive);
            details.append("\nАктивное медиа: ").append(mediaActive ? "да" : "нет (для регулировки не требуется)");
            details.append("\nВыбранное аудиоустройство подключено: ").append(selectedConnected ? "да" : "нет");
            details.append("\nРезультат: ").append(decision.message);
            return new Route(decision.allowed, selectedConnected, decision.streaming, decision.key, decision.message, details.toString());
        } catch (SecurityException e) {
            return blocked("permission", "Разрешите доступ «Устройства поблизости»", header + "Android запретил запрос состояния Bluetooth");
        } catch (IllegalStateException | IllegalArgumentException e) {
            return blocked("temporarily_unavailable", "Состояние Bluetooth временно недоступно", header + e.getClass().getSimpleName());
        }
    }

    @SuppressLint("MissingPermission") // Called only within the permission-checked poll above.
    private void ensureProfiles() {
        if (SystemClock.elapsedRealtime() < retryAt) return;
        requestProfile(BluetoothProfile.A2DP);
        if (Build.VERSION.SDK_INT >= 33) requestProfile(BluetoothProfile.LE_AUDIO);
        retryAt = SystemClock.elapsedRealtime() + 5_000;
    }

    @SuppressLint("MissingPermission")
    private void requestProfile(int profile) {
        if (profiles.containsKey(profile) || binding.contains(profile)) return;
        binding.add(profile);
        try {
            if (!adapter.getProfileProxy(context, profileListener, profile)) binding.remove(profile);
        } catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
            // An unsupported optional profile must not disable the other media profile.
            binding.remove(profile);
        }
    }

    private static String usableAddress(AudioDeviceInfo device) {
        if (Build.VERSION.SDK_INT < 28) return "";
        String address = BluetoothRoutePolicy.normalizeAddress(device.getAddress());
        if (!BluetoothAdapter.checkBluetoothAddress(address) || address.equals("00:00:00:00:00:00")
                || address.equals("02:00:00:00:00:00")) return "";
        return address;
    }

    @SuppressLint("MissingPermission") // Called within the permission-checked profile snapshot.
    private static boolean isPlaying(BluetoothProfile profile, BluetoothDevice device, StringBuilder details) {
        if (!(profile instanceof BluetoothA2dp)) return false;
        try { return ((BluetoothA2dp) profile).isA2dpPlaying(device); }
        catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
            // Presence is already confirmed by getConnectedDevices. An optional playback
            // query failing must not discard that connection and incorrectly suspend GPS.
            details.append("Статус передачи A2DP временно недоступен\n");
            return false;
        }
    }

    private static String outputName(AudioDeviceInfo device) {
        if (isBluetooth(device)) return "Bluetooth(" + device.getType() + ")";
        if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return "динамик";
        if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) return "разговорный динамик";
        return "тип " + device.getType();
    }

    private static boolean isBluetooth(AudioDeviceInfo device) {
        int type = device.getType();
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || (Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                || (Build.VERSION.SDK_INT >= 33 && type == AudioDeviceInfo.TYPE_BLE_BROADCAST);
    }

    private static Route blocked(String key, String message, String diagnostic) {
        return new Route(false, false, false, "wait:" + key, message, diagnostic);
    }

    private void closeProxy(int profile, BluetoothProfile proxy) {
        try { if (adapter != null) adapter.closeProfileProxy(profile, proxy); }
        catch (SecurityException | IllegalStateException ignored) { }
    }

    @Override public synchronized void close() {
        closed = true;
        for (Map.Entry<Integer, BluetoothProfile> entry : profiles.entrySet()) closeProxy(entry.getKey(), entry.getValue());
        profiles.clear();
        binding.clear();
    }
}

