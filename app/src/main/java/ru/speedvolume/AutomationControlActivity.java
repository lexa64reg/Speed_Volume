package ru.speedvolume;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;
import ru.speedvolume.core.AutomationCommand;

/** A resumed activity lets Android 14+ start the location foreground service normally. */
public final class AutomationControlActivity extends Activity implements LiveState.Listener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AutomationCommand command = AutomationCommand.NONE;
    private LiveState.Snapshot initialState;
    private boolean submitted;
    private boolean resumed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = getIntent();
        command = AutomationCommand.from(intent.getAction(), intent.getComponent() == null
                ? null : intent.getComponent().getClassName());
        if (command == AutomationCommand.STOP) {
            stopService(new Intent(this, SpeedVolumeService.class));
            finish();
            return;
        }
        if (command != AutomationCommand.START) { finish(); return; }
        initialState = LiveState.current;
        TextView message = new TextView(this);
        message.setText(R.string.automation_starting);
        message.setTextColor(0xFFF0F5FA);
        message.setTextSize(18);
        message.setGravity(Gravity.CENTER);
        setContentView(message);
    }

    @Override protected void onStart() {
        super.onStart();
        if (command == AutomationCommand.START) LiveState.subscribe(this);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        resumed = true;
        if (command == AutomationCommand.START && !submitted) {
            // Run after the resume/window dispatch, while this activity is visible.
            handler.post(this::startAutomation);
        }
    }

    private void startAutomation() {
        if (isFinishing() || submitted || !resumed) return;
        if (LiveState.current.running) { finish(); return; }
        LocationManager location = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                || !BluetoothDevices.hasPermission(this) || !location.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            startActivity(new Intent(this, MainActivity.class).setAction(AutomationCommand.ACTION_START)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        submitted = true;
        try {
            startForegroundService(new Intent(this, SpeedVolumeService.class).setAction(AutomationCommand.ACTION_START));
            // Keep the activity resumed until the service publishes its first state.
            handler.postDelayed(() -> {
                if (!isFinishing()) {
                    if (!LiveState.current.running) toast(getString(R.string.automation_start_failed));
                    finish();
                }
            }, 5_000);
        } catch (SecurityException | IllegalStateException error) {
            toast(getString(R.string.automation_start_failed));
            finish();
        }
    }

    @Override public void changed(LiveState.Snapshot state) {
        if (state.running) finish();
        else if (submitted && state != initialState) {
            toast(state.status);
            finish();
        }
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onStop() {
        LiveState.unsubscribe(this);
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
