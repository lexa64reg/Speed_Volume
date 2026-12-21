package ru.speedvolume;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothLeAudio;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Locale;
import ru.speedvolume.core.AutomationCommand;
import ru.speedvolume.core.GpsSession;
import ru.speedvolume.core.VolumeCurve;
import ru.speedvolume.core.VolumeRamp;
import ru.speedvolume.core.VolumeWriteStrategy;

public final class SpeedVolumeService extends Service implements LocationListener {
    static final String ACTION_START = AutomationCommand.ACTION_START;
    static final String ACTION_STOP = AutomationCommand.ACTION_STOP;
    private static final String CHANNEL = "automatic_volume";
    private static final int NOTIFICATION_ID = 10;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private MediaVolumeWriter volumeWriter;
    private final VolumeWriteStrategy writeStrategy = new VolumeWriteStrategy();
    private LocationManager location;
    private NotificationManager notifications;
    private MediaRouteDetector routes;
    private AppSettings settings;
    private GpsSession gpsSession;
    private VolumeCurve curve;
    private VolumeRamp ramp;
    private boolean running;
    private boolean systemReceiverRegistered;
    private boolean bluetoothReceiverRegistered;
    private boolean evaluating;
    private boolean evaluateAgain;
    private long routeReadyAt;
    private long noisyUntil;
    private long lastNotification;
    private String lastNotificationText = "";
    private String previousRoute = "";
    private String stopMessage = "Автоматика выключена";
    private String audioError;
    private long audioErrorUntil;
    private int riseIntervalMs;
    private int fallIntervalMs;
    private long volumeCheckDelayMs = Long.MAX_VALUE;
    private long evaluations;
    private long backgroundEvaluations;
    private long backgroundFixes;
    private long gpsCallbacks;
    private long incompleteGpsFixes;
    private long rejectedGpsFixes;
    private long lastGpsCallback = -1;
    private long lastAcceptedFix = -1;
    private long lastEvaluation = -1;
    private long largestEvaluationGap;
    private long writesRequested;
    private long writesConfirmed;
    private long writesRejected;
    private long backgroundWritesRequested;
    private long backgroundWritesConfirmed;
    private long backgroundWritesRejected;
    private boolean lastWriteWasBackground;
    private String lastWriteMethod = "нет";

    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (prefs, key) -> {
        curve = settings.curve();
        riseIntervalMs = settings.riseIntervalMs();
        fallIntervalMs = settings.fallIntervalMs();
        requestEvaluation();
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            evaluateNow();
        }
    };
    private final Runnable connectionRecheck = this::requestEvaluation;

    private final AudioDeviceCallback deviceCallback = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) {
            routeReadyAt = now() + 3_000;
            requestEvaluation();
        }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
            routeReadyAt = now() + 3_000;
            requestEvaluation();
        }
    };

    private final BroadcastReceiver systemReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) noisyUntil = now() + 5_000;
            requestEvaluation();
        }
    };

    private final BroadcastReceiver bluetoothReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            requestEvaluation();
            // The profile proxy may still have the previous state when the broadcast arrives.
            handler.removeCallbacks(connectionRecheck);
            handler.postDelayed(connectionRecheck, 1_000);
            handler.postDelayed(connectionRecheck, 3_000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        volumeWriter = new MediaVolumeWriter(this, audio);
        location = (LocationManager) getSystemService(LOCATION_SERVICE);
        notifications = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        routes = new MediaRouteDetector(this, audio, this::requestEvaluation);
        settings = new AppSettings(this);
        curve = settings.curve();
        riseIntervalMs = settings.riseIntervalMs();
        fallIntervalMs = settings.fallIntervalMs();
        gpsSession = new GpsSession(new GpsSession.Source() {
            @Override public void subscribe() { subscribeToGps(); }
            @Override public void unsubscribe() { unsubscribeFromGps(); }
        });
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Автоматическая громкость",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("GPS-скорость, состояние автоматики и кнопка остановки");
        channel.setSound(null, null);
        notifications.createNotificationChannel(channel);
        settings.preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        audio.registerAudioDeviceCallback(deviceCallback, handler);
        IntentFilter systemFilter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        systemFilter.addAction(LocationManager.PROVIDERS_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(systemReceiver, systemFilter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(systemReceiver, systemFilter);
        systemReceiverRegistered = true;

        IntentFilter bluetoothFilter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        bluetoothFilter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        bluetoothFilter.addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED);
        bluetoothFilter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        bluetoothFilter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        if (Build.VERSION.SDK_INT >= 33) bluetoothFilter.addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED);
        // Bluetooth broadcasts originate from a privileged app with a different UID.
        // Only protected system actions are registered; eligibility is always queried anew.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(bluetoothReceiver, bluetoothFilter, RECEIVER_EXPORTED);
        else registerReceiver(bluetoothReceiver, bluetoothFilter);
        bluetoothReceiverRegistered = true;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        if (!hasLocationPermission() || !gpsEnabled()) {
            stopMessage = "Для запуска разрешите точное местоположение и включите GPS";
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification notification = notification("Ожидание магнитолы · GPS приостановлен");
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else startForeground(NOTIFICATION_ID, notification);
            running = true;
            // Keep the user-started foreground service alive; subscribe to GPS only on connection.
            requestEvaluation();
        } catch (SecurityException | IllegalStateException e) {
            stopMessage = "Android не разрешил запуск. Откройте приложение и проверьте доступ к GPS";
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void requestEvaluation() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(this::requestEvaluation);
            return;
        }
        if (!running) return;
        if (evaluating) { evaluateAgain = true; return; }
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private void evaluateNow() {
        if (!running) return;
        if (evaluating) { evaluateAgain = true; return; }
        handler.removeCallbacks(ticker);
        evaluating = true;
        evaluateAgain = false;
        try { evaluate(); }
        finally { evaluating = false; }
        if (running) {
            long delay = Math.min(gpsSession.nextCheckDelayMs(), volumeCheckDelayMs);
            handler.postDelayed(ticker, evaluateAgain ? 0 : delay);
        }
    }

    @SuppressLint("MissingPermission")
    private void subscribeToGps() {
        location.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000, 0, this, Looper.getMainLooper());
    }

    @SuppressLint("MissingPermission")
    private void unsubscribeFromGps() {
        try { location.removeUpdates(this); }
        catch (SecurityException ignored) { /* Android may have just revoked location access. */ }
    }

    private void evaluate() {
        volumeCheckDelayMs = Long.MAX_VALUE;
        long time = now();
        evaluations++;
        if (!LiveState.uiResumed) backgroundEvaluations++;
        if (lastEvaluation >= 0 && gpsSession.active()) {
            largestEvaluationGap = Math.max(largestEvaluationGap, time - lastEvaluation);
        }
        lastEvaluation = time;
        if (!hasLocationPermission()) {
            stopMessage = "Доступ к точному местоположению отозван";
            gpsSession.stop();
            running = false;
            stopSelf();
            return;
        }
        MediaRouteDetector.Route route = routes.current(settings);
        boolean gpsEnabled = gpsEnabled();
        boolean gpsChanged;
        try {
            gpsChanged = gpsSession.reconcile(route.selectedConnected, gpsEnabled, time);
        } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
            stopMessage = "Не удалось возобновить GPS. Проверьте разрешение и откройте приложение";
            running = false;
            stopSelf();
            return;
        }
        boolean fresh = gpsSession.ready(time);
        double speedForCurve = gpsSession.controlSpeedKmh(time);
        boolean hasCurveSpeed = Double.isFinite(speedForCurve);
        if (!gpsSession.active() && !hasCurveSpeed) {
            publishWaiting(route, gpsEnabled);
            return;
        }

        // Standstill control can continue while the GPS subscription is being restored.
        int current = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        int minimum = Build.VERSION.SDK_INT >= 28 ? audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) : 0;
        int maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        boolean muted = audio.isStreamMute(AudioManager.STREAM_MUSIC);
        if (ramp == null || !route.key.equals(previousRoute) || !ramp.rangeMatches(minimum, maximum)) {
            previousRoute = route.key;
            routeReadyAt = time + 3_000;
            ramp = new VolumeRamp(current, muted, minimum, maximum);
            ramp.resync(current, muted, time);
        }
        boolean normalMode = audio.getMode() == AudioManager.MODE_NORMAL;
        boolean fixed = audio.isVolumeFixed() || maximum <= minimum;
        boolean settling = time < routeReadyAt || time < noisyUntil;
        boolean error = time < audioErrorUntil;
        boolean allowed = hasCurveSpeed && route.bluetooth && normalMode && !fixed && !settling && !error;
        int target = hasCurveSpeed ? curve.targetIndex(speedForCurve, minimum, maximum, current) : -1;
        int confirmedBefore = ramp.appliedWrites();
        int rejectedBefore = ramp.rejectedWrites();
        int next = ramp.next(time, current, muted, target, allowed, riseIntervalMs, fallIntervalMs);
        volumeCheckDelayMs = ramp.nextCheckDelayMs(time, current, target, allowed, riseIntervalMs, fallIntervalMs);
        if (ramp.appliedWrites() > confirmedBefore) {
            writeStrategy.confirmed();
            writesConfirmed++;
            if (lastWriteWasBackground) backgroundWritesConfirmed++;
        }
        if (ramp.rejectedWrites() > rejectedBefore) {
            writeStrategy.rejected();
            volumeWriter.suspend();
            recordRejectedWrite();
        }
        if (next >= 0) {
            MediaRouteDetector.Route confirmed = routes.current(settings);
            if (!confirmed.selectedConnected) {
                gpsSession.reconcile(false, gpsEnabled, time);
                publishWaiting(confirmed, gpsEnabled);
                return;
            }
            if (confirmed.bluetooth && confirmed.key.equals(route.key)) {
                try {
                    writesRequested++;
                    lastWriteWasBackground = !LiveState.uiResumed;
                    if (lastWriteWasBackground) backgroundWritesRequested++;
                    VolumeWriteStrategy.Method method = writeStrategy.requested(lastWriteWasBackground);
                    lastWriteMethod = writeMethodName(method) + ": " + current + " → " + next + " (" + minimum + "…" + maximum + ")";
                    volumeWriter.write(next, method);
                } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
                    ramp.writeFailed(current, time);
                    writeStrategy.rejected();
                    volumeWriter.suspend();
                    recordRejectedWrite();
                    audioError = "Android ограничил изменение громкости";
                    audioErrorUntil = time + 10_000;
                    error = true;
                }
            } else {
                ramp.resync(current, muted, time);
                routeReadyAt = time + 3_000;
                settling = true;
            }
        }
        String status;
        if (!route.bluetooth) status = route.message;
        else if (settling) status = "Подключение Bluetooth…";
        else if (!hasCurveSpeed) status = gpsSession.recovering() ? "Восстановление GPS — ожидание свежей скорости"
                : "Ожидание GPS-скорости…";
        else if (fixed) status = "Устройство не позволяет менять громкость";
        else if (!normalMode) status = "Пауза на время звонка или связи";
        else if (ramp.userMuted()) status = "Звук выключен вручную";
        else if (error) status = audioError;
        else if (target != current && ramp.unconfirmedWrites() > 0) status = "Android не подтвердил изменение громкости";
        else if (!fresh) status = "Нет свежей GPS-скорости · громкость по точке 0 км/ч";
        else status = "Автоматика работает";

        boolean adjusting = allowed && !error && !settling && !ramp.userMuted()
                && (target == current || ramp.unconfirmedWrites() == 0);
        int percent = maximum > minimum ? (int) Math.round((current - minimum) * 100.0 / (maximum - minimum)) : 0;
        int targetPercent = hasCurveSpeed ? (int) Math.round(curve.percentAt(speedForCurve)) : -1;
        LiveState.publish(new LiveState.Snapshot(true, fresh, gpsSession.active(), route.selectedConnected, adjusting,
                fresh ? gpsSession.speedKmh() : Double.NaN, percent, targetPercent, status,
                route.diagnostic + "\nGPS-запросы: " + (gpsSession.active() ? "активны" : "приостановлены")
                        + "\nВоспроизведение музыки для регулировки: не требуется"
                        + "\nШкала медиа Android: " + minimum + "…" + maximum + "; сейчас " + current
                        + "\nМинимальная ступень Android: " + (maximum > minimum
                            ? String.format(Locale.forLanguageTag("ru"), "%.2f %%", 100.0 / (maximum - minimum)) : "фиксированная")
                        + "\nРегулировка: " + writeMethodName(writeStrategy.selected()) + ", шаг 1 % в пределах точности Android"
                        + "\nСостояние: " + status + diagnostics(time)));
        String line = fresh ? String.format(Locale.forLanguageTag("ru"), "%.0f км/ч · %d %% · %s",
                gpsSession.speedKmh(), percent, status) : status;
        updateNotification(line, gpsChanged);
    }

    private void publishWaiting(MediaRouteDetector.Route route, boolean providerEnabled) {
        volumeWriter.suspend();
        if (!route.selectedConnected) {
            ramp = null;
            previousRoute = "";
        }
        String status;
        if (!route.selectedConnected) {
            status = (route.bluetooth ? "Ожидание подключения магнитолы" : route.message) + " · GPS приостановлен";
        } else status = !providerEnabled ? "Включите GPS — громкость сохранена"
                : gpsSession.recovering() ? "Восстановление GPS — повторная попытка через 30 с" : "GPS приостановлен";
        LiveState.publish(new LiveState.Snapshot(true, false, false, route.selectedConnected, false,
                Double.NaN, -1, -1, status, route.diagnostic
                    + "\nGPS-запросы: приостановлены\nГромкость: без опроса"
                    + "\nКонтроль подключения: системные события и резервная проверка раз в 30 с"
                    + "\nСостояние: " + status + diagnostics(now())));
        updateNotification(status, true);
    }

    private void updateNotification(String text, boolean force) {
        boolean canNotify = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        if (canNotify && !text.equals(lastNotificationText) && (force || now() - lastNotification >= 5_000)) {
            notifications.notify(NOTIFICATION_ID, notification(text));
            lastNotification = now();
            lastNotificationText = text;
        }
    }

    @Override public void onLocationChanged(Location fix) {
        if (!running || !gpsSession.active()) return;
        long time = now();
        long fixTime = fix.getElapsedRealtimeNanos() / 1_000_000;
        gpsCallbacks++;
        lastGpsCallback = time;
        if (!fix.hasSpeed() || !fix.hasAccuracy()) {
            incompleteGpsFixes++;
        } else if (gpsSession.accept(fix.getSpeed(), fix.getAccuracy(), fix.hasSpeedAccuracy()
                        ? fix.getSpeedAccuracyMetersPerSecond() : Double.NaN,
                fixTime, time)) {
            lastAcceptedFix = fixTime;
            if (!LiveState.uiResumed) backgroundFixes++;
        } else {
            rejectedGpsFixes++;
        }
        // Finish the control step inside the location callback, while Android's location
        // wake-up is still in effect. An extra posted task could be deferred after sleep.
        evaluateNow();
    }

    private void recordRejectedWrite() {
        writesRejected++;
        if (lastWriteWasBackground) backgroundWritesRejected++;
    }

    private String diagnostics(long time) {
        return "\n\nФоновая работа:"
                + "\nЦиклы всего / в фоне: " + evaluations + " / " + backgroundEvaluations
                + "\nПакеты GPS всего / неполные / отклонены фильтром: "
                    + gpsCallbacks + " / " + incompleteGpsFixes + " / " + rejectedGpsFixes
                + "\nПоследний пакет GPS: " + (lastGpsCallback < 0 ? "ещё нет" : ((time - lastGpsCallback) / 1_000) + " с назад")
                + "\nПринято GPS-скоростей в фоне: " + backgroundFixes
                + "\nАвтовосстановлений GPS (попыток): " + gpsSession.recoveryAttempts()
                + "\nGPS восстанавливается: " + (gpsSession.recovering() ? "да" : "нет")
                + "\nПоследний сбой восстановления GPS: " + (gpsSession.recoveryError().isEmpty() ? "нет" : gpsSession.recoveryError())
                + "\nПоследняя GPS-скорость: " + (lastAcceptedFix < 0 ? "ещё нет" : ((time - lastAcceptedFix) / 1_000) + " с назад")
                + "\nНаибольший интервал активных циклов: " + (largestEvaluationGap / 1_000) + " с"
                + "\nКоманды громкости всего: " + writesRequested
                + "\nПодтверждено / без подтверждения: " + writesConfirmed + " / " + writesRejected
                + "\nВ фоне: команд / подтверждено / без подтверждения: " + backgroundWritesRequested
                    + " / " + backgroundWritesConfirmed + " / " + backgroundWritesRejected
                + "\nПоследний способ: " + lastWriteMethod
                + writeDiagnostics(VolumeWriteStrategy.Method.MEDIA_SESSION)
                + writeDiagnostics(VolumeWriteStrategy.Method.AUDIO_MANAGER);
    }

    private String writeDiagnostics(VolumeWriteStrategy.Method method) {
        return "\n" + writeMethodName(method) + " — команд / подтверждено / без подтверждения: "
                + writeStrategy.requests(method, false) + " / " + writeStrategy.confirmations(method, false)
                + " / " + writeStrategy.rejections(method, false)
                + "; в фоне: " + writeStrategy.requests(method, true) + " / " + writeStrategy.confirmations(method, true)
                + " / " + writeStrategy.rejections(method, true);
    }

    private static String writeMethodName(VolumeWriteStrategy.Method method) {
        return method == VolumeWriteStrategy.Method.MEDIA_SESSION ? "системная медиаслужба" : "прямой AudioManager";
    }

    @Override public void onProviderDisabled(String provider) { requestEvaluation(); }
    @Override public void onProviderEnabled(String provider) { requestEvaluation(); }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean gpsEnabled() {
        try { return location.isProviderEnabled(LocationManager.GPS_PROVIDER); }
        catch (IllegalArgumentException e) { return false; }
    }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, SpeedVolumeService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(0xFF91F4CC)
                .setContentTitle("Speed Volume")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Остановить", stop).build())
                .setOnlyAlertOnce(true).setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE).build();
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        gpsSession.stop();
        volumeWriter.close();
        audio.unregisterAudioDeviceCallback(deviceCallback);
        routes.close();
        if (systemReceiverRegistered) unregisterReceiver(systemReceiver);
        if (bluetoothReceiverRegistered) unregisterReceiver(bluetoothReceiver);
        settings.preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        stopForeground(STOP_FOREGROUND_REMOVE);
        LiveState.publish(LiveState.stopped(stopMessage));
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
