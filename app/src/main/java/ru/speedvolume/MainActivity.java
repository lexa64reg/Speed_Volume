package ru.speedvolume;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import ru.speedvolume.core.VolumeCurve;

public final class MainActivity extends Activity implements LiveState.Listener {
    private static final int BACKGROUND = 0xFF0B111A;
    private static final int CARD = 0xFF15202E;
    private static final int TEXT = 0xFFF0F5FA;
    private static final int MUTED = 0xFF98A9BD;
    private static final int MINT = 0xFF91F4CC;
    private static final int AMBER = 0xFFFFCB80;
    private static final int PERMISSIONS = 100;
    private static final int BLUETOOTH_SELECTION_PERMISSION = 101;
    private static final String LAUNCH_SESSION = UUID.randomUUID().toString();
    private AppSettings settings;
    private AudioManager audio;
    private TextView speedLabel;
    private TextView stateLabel;
    private TextView actualLabel;
    private TextView targetLabel;
    private TextView statusLabel;
    private TextView gpsLabel;
    private TextView bluetoothLabel;
    private TextView previewLabel;
    private TextView deviceSummary;
    private Button startButton;
    private CurveView chart;
    private LinearLayout pointRows;
    private SeekBar preview;
    private boolean startOnOpen;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new AppSettings(this);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildScreen();
        if (savedInstanceState != null) preview.setProgress(savedInstanceState.getInt("preview", 60));
        refreshCurve();
        // A restored task in a new process is a new opening; rotation in this process is not.
        startOnOpen = savedInstanceState == null
                || !LAUNCH_SESSION.equals(savedInstanceState.getString("launch_session"))
                || savedInstanceState.getBoolean("start_on_open");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        startOnOpen = true;
    }

    @Override protected void onStart() { super.onStart(); refreshBluetoothSummary(); LiveState.subscribe(this); }
    @Override protected void onResume() {
        super.onResume();
        LiveState.uiResumed = true;
    }
    @Override protected void onPostResume() {
        super.onPostResume();
        if (startOnOpen) {
            startOnOpen = false;
            requestStart();
        }
    }
    @Override protected void onPause() { LiveState.uiResumed = false; super.onPause(); }
    @Override protected void onStop() { LiveState.unsubscribe(this); super.onStop(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("preview", preview.getProgress());
        state.putString("launch_session", LAUNCH_SESSION);
        state.putBoolean("start_on_open", startOnOpen);
        super.onSaveInstanceState(state);
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        FrameLayout host = new FrameLayout(this);
        scroll.addView(host, new ScrollView.LayoutParams(-1, -2));
        LinearLayout content = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(width), dp(660)), MeasureSpec.EXACTLY), height);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(22), dp(20), dp(28));
        host.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(scroll);

        LinearLayout heading = horizontal();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_app);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        heading.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout titles = vertical();
        titles.setPadding(dp(10), 0, 0, 0);
        titles.addView(text("Speed Volume", 23, TEXT, true));
        TextView subtitle = text("ГРОМКОСТЬ В РИТМЕ ДВИЖЕНИЯ", 10, MUTED, false);
        subtitle.setLetterSpacing(0.10f);
        titles.addView(subtitle);
        heading.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(heading);

        LinearLayout hero = card(content, 22);
        stateLabel = text("АВТОМАТИКА ВЫКЛЮЧЕНА", 11, MUTED, true);
        stateLabel.setLetterSpacing(0.08f);
        hero.addView(stateLabel);
        LinearLayout speedRow = horizontal();
        speedRow.setGravity(Gravity.BOTTOM);
        speedLabel = text("—", 70, TEXT, true);
        speedLabel.setFontFeatureSettings("tnum");
        speedRow.addView(speedLabel);
        TextView unit = text("км/ч", 18, MUTED, false);
        unit.setPadding(dp(12), 0, 0, dp(18));
        speedRow.addView(unit);
        hero.addView(speedRow);
        LinearLayout values = horizontal();
        actualLabel = stat(values, "ГРОМКОСТЬ СЕЙЧАС", "—");
        targetLabel = stat(values, "ПО КРИВОЙ", "—");
        hero.addView(values);
        statusLabel = text("Автоматика выключена", 14, MUTED, false);
        statusLabel.setMinHeight(dp(54));
        statusLabel.setGravity(Gravity.CENTER_VERTICAL);
        hero.addView(statusLabel);
        startButton = button("Включить автоматику", true);
        startButton.setOnClickListener(view -> {
            if (LiveState.current.running) stopService(new Intent(this, SpeedVolumeService.class));
            else requestStart();
        });
        hero.addView(startButton, new LinearLayout.LayoutParams(-1, dp(54)));
        LinearLayout signals = horizontal();
        signals.setPadding(0, dp(14), 0, 0);
        gpsLabel = text("● GPS", 12, MUTED, false);
        bluetoothLabel = text("● Bluetooth", 12, MUTED, false);
        signals.addView(gpsLabel, new LinearLayout.LayoutParams(0, -2, 1));
        bluetoothLabel.setGravity(Gravity.END);
        signals.addView(bluetoothLabel, new LinearLayout.LayoutParams(0, -2, 1));
        hero.addView(signals);

        LinearLayout bluetoothCard = card(content, 16);
        bluetoothCard.addView(text("Устройства Bluetooth", 18, TEXT, true));
        deviceSummary = text("", 14, MINT, false);
        deviceSummary.setPadding(0, dp(8), 0, dp(6));
        bluetoothCard.addView(deviceSummary);
        TextView deviceHelp = text("Выберите одну или несколько магнитол. Автоматика реагирует на вывод медиа через выбранные устройства.", 13, MUTED, false);
        deviceHelp.setPadding(0, 0, 0, dp(14));
        bluetoothCard.addView(deviceHelp);
        LinearLayout bluetoothButtons = horizontal();
        Button selectDevices = button("Выбрать", false);
        selectDevices.setOnClickListener(view -> requestBluetoothPicker());
        bluetoothButtons.addView(selectDevices, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button diagnostic = button("Диагностика", false);
        diagnostic.setOnClickListener(view -> showBluetoothDiagnostic());
        LinearLayout.LayoutParams diagnosticParams = new LinearLayout.LayoutParams(0, dp(48), 1);
        diagnosticParams.setMarginStart(dp(10));
        bluetoothButtons.addView(diagnostic, diagnosticParams);
        bluetoothCard.addView(bluetoothButtons);

        LinearLayout graphCard = card(content, 16);
        graphCard.addView(text("Ваша кривая", 20, TEXT, true));
        TextView graphDescription = text("Нажмите на точку, чтобы изменить её", 13, MUTED, false);
        graphDescription.setPadding(0, dp(5), 0, dp(6));
        graphCard.addView(graphDescription);
        chart = new CurveView(this);
        chart.setPointClick(this::editPoint);
        graphCard.addView(chart, new LinearLayout.LayoutParams(-1, dp(205)));
        LinearLayout legend = horizontal();
        legend.addView(text("● GPS", 11, MINT, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView checkLegend = text("● Проверка", 11, AMBER, false);
        checkLegend.setGravity(Gravity.END);
        legend.addView(checkLegend, new LinearLayout.LayoutParams(0, -2, 1));
        graphCard.addView(legend);
        pointRows = vertical();
        pointRows.setPadding(0, dp(12), 0, dp(8));
        graphCard.addView(pointRows);
        LinearLayout curveButtons = horizontal();
        Button add = button("+ Точка", false);
        add.setOnClickListener(view -> editPoint(-1));
        curveButtons.addView(add, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button reset = button("Сбросить", false);
        reset.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("Вернуть исходную кривую?")
                .setMessage("Текущие точки будут заменены стандартными.")
                .setPositiveButton("Сбросить", (dialog, which) -> {
                    settings.saveCurve(VolumeCurve.defaults()); refreshCurve();
                }).setNegativeButton("Отмена", null).show());
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(0, dp(48), 1);
        resetParams.setMarginStart(dp(10));
        curveButtons.addView(reset, resetParams);
        graphCard.addView(curveButtons);

        LinearLayout previewCard = card(content, 16);
        previewCard.addView(text("Проверка кривой", 18, TEXT, true));
        TextView previewHelp = text("Двигайте ползунок — звук не изменится", 13, MUTED, false);
        previewHelp.setPadding(0, dp(4), 0, dp(10));
        previewCard.addView(previewHelp);
        previewLabel = text("", 23, AMBER, true);
        previewCard.addView(previewLabel);
        preview = seekBar();
        preview.setContentDescription("Скорость для проверки графика без изменения громкости");
        preview.setMax(150);
        preview.setProgress(60);
        preview.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { refreshPreview(); }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        previewCard.addView(preview, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout behavior = card(content, 16);
        behavior.addView(text("Плавность", 18, TEXT, true));
        addSmoothingControl(behavior, "Повышение громкости", true);
        addSmoothingControl(behavior, "Снижение громкости", false);
        TextView rules = text("Нет выбранной магнитолы → GPS на паузе\nРучная громкость → плавный возврат к кривой\nПотеря GPS-скорости → громкость по точке 0 км/ч\nРучное выключение звука → звук остаётся выключенным", 13, MUTED, false);
        rules.setLineSpacing(dp(5), 1);
        rules.setPadding(0, dp(6), 0, 0);
        behavior.addView(rules);

        TextView help = text("Только Bluetooth · Без интернета\nКак это работает", 12, MUTED, false);
        help.setGravity(Gravity.CENTER);
        help.setPadding(0, dp(24), 0, dp(8));
        help.setLineSpacing(dp(6), 1);
        help.setBackground(selectableBackground());
        help.setOnClickListener(view -> showHelp());
        content.addView(help, new LinearLayout.LayoutParams(-1, -2));
    }

    @Override public void changed(LiveState.Snapshot state) {
        stateLabel.setText(state.running ? (state.adjusting ? "● АВТОМАТИКА АКТИВНА" : "● АВТОМАТИКА · ОЖИДАНИЕ") : "АВТОМАТИКА ВЫКЛЮЧЕНА");
        stateLabel.setTextColor(state.running ? (state.adjusting ? MINT : AMBER) : MUTED);
        speedLabel.setText(state.gpsReady ? String.format(Locale.forLanguageTag("ru"), "%.0f", state.speed) : "—");
        actualLabel.setText(state.running && state.actualPercent >= 0
                ? getString(R.string.percent_value, state.actualPercent) : "—");
        targetLabel.setText(state.targetPercent >= 0 ? getString(R.string.percent_value, state.targetPercent) : "—");
        statusLabel.setText(state.status);
        startButton.setText(state.running ? "Остановить автоматику" : "Включить автоматику");
        startButton.setBackground(rounded(state.running ? 0xFF263B3C : MINT, 14, state.running ? MINT : 0));
        startButton.setTextColor(state.running ? MINT : BACKGROUND);
        gpsLabel.setText(state.gpsReady ? "● GPS · есть скорость"
                : state.gpsListening ? "● GPS · ожидание" : "● GPS · пауза");
        gpsLabel.setTextColor(state.gpsReady ? MINT : MUTED);
        bluetoothLabel.setText(state.bluetooth ? "● Bluetooth · подключён" : "● Bluetooth");
        bluetoothLabel.setTextColor(state.bluetooth ? MINT : MUTED);
        chart.setLive(state.gpsReady ? state.speed : Double.NaN);
    }

    private void requestStart() {
        if (LiveState.current.running) return;
        if (audio.isVolumeFixed()) { toast("Это устройство не разрешает менять громкость медиа"); return; }
        ArrayList<String> permissions = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 31 && !BluetoothDevices.hasPermission(this)) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !settings.preferences.getBoolean("notification_asked", false)) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
            settings.preferences.edit().putBoolean("notification_asked", true).apply();
        }
        if (!permissions.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("GPS и Bluetooth")
                    .setMessage("Для скорости разрешите точное местоположение «При использовании приложения». Доступ «Устройства поблизости» нужен для списка сохранённых Bluetooth-устройств и проверки передачи медиа. После запуска приложение продолжит работу с выключенным экраном; уведомление позволит остановить автоматику. Координаты не сохраняются.")
                    .setPositiveButton("Продолжить", (dialog, which) -> requestPermissions(permissions.toArray(new String[0]), PERMISSIONS))
                    .setNegativeButton("Отмена", null).show();
        } else startAutomation();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == BLUETOOTH_SELECTION_PERMISSION) {
            refreshBluetoothSummary();
            if (BluetoothDevices.hasPermission(this)) openBluetoothPicker();
            else showBluetoothPermissionHelp();
            return;
        }
        if (code != PERMISSIONS) return;
        if (!BluetoothDevices.hasPermission(this)) { showBluetoothPermissionHelp(); return; }
        refreshBluetoothSummary();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startAutomation();
        else new AlertDialog.Builder(this).setTitle("Нужно точное местоположение")
                .setMessage("Приблизительного местоположения недостаточно для GPS-скорости. Разрешите точное местоположение в настройках приложения.")
                .setPositiveButton("Настройки", (dialog, which) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Закрыть", null).show();
    }

    private void startAutomation() {
        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            new AlertDialog.Builder(this).setTitle("Включите GPS")
                    .setMessage("После включения местоположения вернитесь и нажмите «Включить автоматику».")
                    .setPositiveButton("Настройки", (dialog, which) -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)))
                    .setNegativeButton("Отмена", null).show();
            return;
        }
        try {
            startForegroundService(new Intent(this, SpeedVolumeService.class).setAction(SpeedVolumeService.ACTION_START));
        } catch (SecurityException | IllegalStateException e) {
            toast("Android не разрешил запуск. Проверьте доступ к GPS и повторите");
        }
    }

    private void refreshCurve() {
        VolumeCurve curve = settings.curve();
        chart.setCurve(curve);
        preview.setMax(chart.maximumSpeed());
        pointRows.removeAllViews();
        for (int i = 0; i < curve.points().size(); i++) {
            final int index = i;
            VolumeCurve.Point point = curve.points().get(i);
            LinearLayout row = horizontal();
            row.setPadding(dp(12), 0, dp(12), 0);
            row.setBackground(selectableBackground());
            row.setContentDescription(point.speed + " километров в час, громкость " + point.volume + " процентов. Изменить точку");
            row.setOnClickListener(view -> editPoint(index));
            row.setMinimumHeight(dp(48));
            row.addView(text(point.speed + " км/ч", 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(text(point.volume + " %   ›", 15, MINT, true));
            pointRows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        refreshPreview();
    }

    private void refreshPreview() {
        int speed = preview.getProgress();
        chart.setPreview(speed);
        previewLabel.setText(getString(R.string.preview_value, speed, Math.round(settings.curve().percentAt(speed))));
    }

    private void editPoint(int index) {
        VolumeCurve curve = settings.curve();
        if (index < 0 && curve.points().size() >= 12) { toast("Можно добавить до 12 точек"); return; }
        int defaultSpeed = Math.min(250, curve.points().get(curve.points().size() - 1).speed + 20);
        for (int candidate = defaultSpeed; candidate >= 1; candidate--) {
            boolean used = false;
            for (VolumeCurve.Point item : curve.points()) used |= item.speed == candidate;
            if (!used) { defaultSpeed = candidate; break; }
        }
        VolumeCurve.Point point = index >= 0 ? curve.points().get(index) : new VolumeCurve.Point(defaultSpeed,
                curve.points().get(curve.points().size() - 1).volume);
        LinearLayout fields = vertical();
        fields.setPadding(dp(24), dp(12), dp(24), dp(4));
        fields.addView(text("Скорость, км/ч", 13, MUTED, false));
        EditText speed = new EditText(this);
        speed.setSingleLine(true);
        speed.setTextColor(TEXT);
        speed.setTextSize(24);
        speed.setInputType(InputType.TYPE_CLASS_NUMBER);
        speed.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        speed.setText(String.valueOf(point.speed));
        speed.setContentDescription("Скорость точки, километров в час");
        if (index == 0) speed.setEnabled(false);
        fields.addView(speed, new LinearLayout.LayoutParams(-1, dp(56)));
        TextView volume = text(getString(R.string.volume_value, point.volume), 18, MINT, true);
        volume.setPadding(0, dp(16), 0, dp(4));
        fields.addView(volume);
        SeekBar slider = seekBar();
        slider.setMax(100);
        slider.setProgress(point.volume);
        slider.setContentDescription("Громкость точки в процентах");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { volume.setText(getString(R.string.volume_value, progress)); }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        fields.addView(slider, new LinearLayout.LayoutParams(-1, dp(52)));
        fields.addView(text("Проценты шкалы медиа Android", 12, MUTED, false));
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(index < 0 ? "Новая точка" : "Изменить точку")
                .setView(fields).setPositiveButton("Сохранить", null).setNegativeButton("Отмена", null);
        if (index > 0 && curve.points().size() > 2) builder.setNeutralButton("Удалить", (dialog, which) -> {
            ArrayList<VolumeCurve.Point> points = new ArrayList<>(curve.points());
            points.remove(index);
            settings.saveCurve(new VolumeCurve(points)); refreshCurve();
        });
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                int value = Integer.parseInt(speed.getText().toString());
                ArrayList<VolumeCurve.Point> points = new ArrayList<>(curve.points());
                VolumeCurve.Point replacement = new VolumeCurve.Point(value, slider.getProgress());
                if (index >= 0) points.set(index, replacement); else points.add(replacement);
                settings.saveCurve(new VolumeCurve(points));
                refreshCurve(); dialog.dismiss();
            } catch (NumberFormatException e) { speed.setError("Введите скорость от 0 до 250"); }
            catch (IllegalArgumentException e) { speed.setError(e.getMessage()); }
        }));
        dialog.show();
    }

    private void showHelp() {
        new AlertDialog.Builder(this).setTitle("Как пользоваться")
                .setMessage("1. Подключите Bluetooth автомобиля и выберите его для звука медиа.\n\n2. В разделе «Устройства Bluetooth» можно отметить несколько сохранённых магнитол или выбрать «Любое». Разрешите доступ «Устройства поблизости». Приложение проверяет передачу медиа и не переключает аудиовыход телефона. Одного сопряжения недостаточно.\n\n3. Настройте точки графика. Проценты относятся к шкале медиа Android; усилитель магнитолы может иметь отдельную регулировку. В разделе «Плавность» отдельно задаются интервалы повышения и снижения громкости.\n\n4. Автоматика включается при открытии приложения. Остановить её можно кнопкой на главном экране или в уведомлении. Музыка может быть на паузе, а плеер — закрыт: воспроизведение для регулировки не требуется. GPS лучше принимает сигнал на улице.\n\nКогда ни одна выбранная магнитола не подключена для медиа, запросы GPS приостанавливаются. При подключении они возобновляются автоматически; приложение ждёт две свежие скорости. Пока магнитола подключена, пауза музыки не отключает GPS. В режиме «Любое» подключённые Bluetooth-наушники также включают GPS.\n\nПри выключенной автоматике и в ожидании магнитолы «Громкость сейчас» показывает прочерк без опроса громкости.\n\nСкорость сглаживается. Через 8 секунд без свежей GPS-скорости громкость плавно переходит к точке 0 км/ч. При выключении GPS во время работы переход начинается сразу. После двух пригодных измерений громкость снова следует реальной скорости. Громкость меняется абсолютными значениями с шагом 1 % в пределах точности шкалы Android. Команды, имитирующие кнопки громкости, не используются. После ручного изменения регулировка продолжается с обычным интервалом, без паузы на 20 секунд. Ручное выключение звука сохраняется до ручного включения. Для MacroDroid доступны активности включения и остановки автоматики; инструкции опубликованы в README проекта.\n\nПриложение работает с выключенным экраном и уведомлением. Если телефон останавливает его, разрешите работу в фоне в настройках батареи. После перезагрузки откройте приложение, чтобы включить автоматику. Остановка автоматики оставляет текущую громкость.\n\nИнтернет не нужен. Координаты и история поездок не сохраняются.")
                .setPositiveButton("Понятно", null).show();
    }

    private void addSmoothingControl(LinearLayout parent, String title, boolean rising) {
        TextView heading = text(title, 15, TEXT, true);
        heading.setPadding(0, dp(18), 0, dp(4));
        parent.addView(heading);
        int intervalMs = rising ? settings.riseIntervalMs() : settings.fallIntervalMs();
        TextView label = text(stepText(intervalMs), 14, MUTED, false);
        parent.addView(label);
        SeekBar slider = seekBar();
        slider.setContentDescription(title + ": интервал 0,5 секунды или от 1 до 10 секунд на изменение на 1 процент");
        slider.setMax(10);
        slider.setProgress(intervalMs == 500 ? 0 : intervalMs / 1_000);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int selectedMs = progress == 0 ? 500 : progress * 1_000;
                label.setText(stepText(selectedMs));
                if (fromUser) {
                    if (rising) settings.saveRiseIntervalMs(selectedMs);
                    else settings.saveFallIntervalMs(selectedMs);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        parent.addView(slider, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void requestBluetoothPicker() {
        if (BluetoothDevices.hasPermission(this)) { openBluetoothPicker(); return; }
        if (Build.VERSION.SDK_INT >= 31) {
            new AlertDialog.Builder(this).setTitle("Сохранённые устройства Bluetooth")
                    .setMessage("Разрешите «Устройства поблизости», чтобы выбрать сохранённые магнитолы и проверять, какая из них передаёт медиа. Поиск новых устройств приложение не выполняет.")
                    .setPositiveButton("Продолжить", (dialog, which) -> requestPermissions(
                            new String[]{Manifest.permission.BLUETOOTH_CONNECT}, BLUETOOTH_SELECTION_PERMISSION))
                    .setNegativeButton("Отмена", null).show();
        }
    }

    private void showBluetoothPermissionHelp() {
        new AlertDialog.Builder(this).setTitle("Нужен доступ к Bluetooth")
                .setMessage("Разрешите «Устройства поблизости» в настройках приложения. Это нужно для сохранённых устройств и проверки звука медиа.")
                .setPositiveButton("Настройки", (dialog, which) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Закрыть", null).show();
    }

    private void openBluetoothPicker() {
        if (!BluetoothDevices.hasPermission(this)) { requestBluetoothPicker(); return; }
        List<BluetoothDevices.SavedDevice> devices = new ArrayList<>(BluetoothDevices.paired(this));
        Set<String> selected = settings.bluetoothDevices();
        for (String address : new TreeSet<>(selected)) {
            boolean listed = false;
            for (BluetoothDevices.SavedDevice device : devices) listed |= device.address.equals(address);
            if (!listed) devices.add(new BluetoothDevices.SavedDevice(address, "Ранее выбранное устройство"));
        }
        if (devices.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Нет сохранённых Bluetooth-устройств")
                    .setMessage("Включите Bluetooth и выполните сопряжение с магнитолой в настройках телефона. Затем вернитесь к выбору устройств.")
                    .setPositiveButton("Настройки Bluetooth", (dialog, which) -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
                    .setNeutralButton("Любое", (dialog, which) -> {
                        settings.saveBluetoothDevices(true, selected); refreshBluetoothSummary();
                    }).setNegativeButton("Закрыть", null).show();
            return;
        }
        String[] labels = new String[devices.size()];
        boolean[] checked = new boolean[devices.size()];
        for (int i = 0; i < devices.size(); i++) {
            labels[i] = devices.get(i).label();
            checked[i] = selected.contains(devices.get(i).address);
        }
        AlertDialog picker = new AlertDialog.Builder(this).setTitle("Устройства для автоматики")
                .setMultiChoiceItems(labels, checked, (dialog, index, enabled) -> checked[index] = enabled)
                .setPositiveButton("Выбрать", null)
                .setNeutralButton("Любое", (dialog, which) -> {
                    settings.saveBluetoothDevices(true, selected); refreshBluetoothSummary();
                }).setNegativeButton("Отмена", null).create();
        picker.setOnShowListener(ignored -> picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            HashSet<String> addresses = new HashSet<>();
            for (int i = 0; i < checked.length; i++) if (checked[i]) addresses.add(devices.get(i).address);
            if (addresses.isEmpty()) { toast("Отметьте хотя бы одно устройство или выберите «Любое»"); return; }
            settings.saveBluetoothDevices(false, addresses);
            refreshBluetoothSummary();
            picker.dismiss();
        }));
        picker.show();
    }

    private void refreshBluetoothSummary() {
        if (settings.anyBluetoothDevice()) { deviceSummary.setText("Любое Bluetooth-аудиоустройство"); return; }
        Set<String> selected = settings.bluetoothDevices();
        List<String> names = new ArrayList<>();
        for (BluetoothDevices.SavedDevice device : BluetoothDevices.paired(this)) {
            if (selected.contains(device.address)) names.add(device.name);
        }
        if (names.size() == selected.size() && !names.isEmpty()) deviceSummary.setText(String.join(", ", names));
        else deviceSummary.setText(getString(R.string.selected_devices, selected.size()));
    }

    private void showBluetoothDiagnostic() {
        android.os.PowerManager power = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        android.app.ActivityManager activity = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        String report = "Speed Volume " + BuildConfig.VERSION_NAME + "\n"
                + "Устройство: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Прошивка: " + Build.DISPLAY + "\n"
                + "Экран включён: " + (power.isInteractive() ? "да" : "нет") + "\n"
                + "Энергосбережение: " + (power.isPowerSaveMode() ? "да" : "нет") + "\n"
                + "Исключение из оптимизации батареи: " + (power.isIgnoringBatteryOptimizations(getPackageName()) ? "да" : "нет") + "\n"
                + "Ограничение фоновой работы: " + (Build.VERSION.SDK_INT >= 28 && activity.isBackgroundRestricted() ? "да" : "нет") + "\n"
                + LiveState.current.bluetoothDiagnostic;
        ScrollView scroll = new ScrollView(this);
        TextView details = text(report, 13, TEXT, false);
        details.setTypeface(Typeface.MONOSPACE);
        details.setTextIsSelectable(true);
        details.setPadding(dp(20), dp(12), dp(20), dp(8));
        scroll.addView(details);
        new AlertDialog.Builder(this).setTitle("Диагностика работы").setView(scroll)
                .setPositiveButton("Закрыть", null)
                .setNeutralButton("Скопировать", (dialog, which) -> {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Speed Volume Bluetooth", report));
                    toast("Диагностика скопирована");
                }).show();
    }

    private String stepText(int intervalMs) {
        return "Изменение на 1 % каждые " + (intervalMs == 500 ? "0,5" : intervalMs / 1_000) + " с";
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setFontFeatureSettings("tnum");
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private LinearLayout vertical() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout horizontal() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.HORIZONTAL); view.setGravity(Gravity.CENTER_VERTICAL); return view; }

    private LinearLayout card(LinearLayout parent, int topMargin) {
        LinearLayout view = vertical();
        view.setPadding(dp(20), dp(20), dp(20), dp(20));
        view.setBackground(rounded(CARD, 22, 0));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(topMargin);
        parent.addView(view, params);
        return view;
    }

    private TextView stat(LinearLayout parent, String label, String value) {
        LinearLayout column = vertical();
        column.addView(text(label, 10, MUTED, false));
        TextView number = text(value, 27, TEXT, true);
        number.setPadding(0, dp(3), 0, 0);
        column.addView(number);
        parent.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        return number;
    }

    private Button button(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(primary ? BACKGROUND : MINT);
        button.setBackground(rounded(primary ? MINT : 0xFF203240, 14, 0));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setStateListAnimator(null);
        return button;
    }

    private SeekBar seekBar() {
        SeekBar bar = new SeekBar(this);
        bar.setProgressTintList(ColorStateList.valueOf(MINT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF344657));
        bar.setThumbTintList(ColorStateList.valueOf(MINT));
        bar.setPadding(dp(8), 0, dp(8), 0);
        return bar;
    }

    private GradientDrawable rounded(int fill, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private android.graphics.drawable.Drawable selectableBackground() {
        android.util.TypedValue value = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        return getDrawable(value.resourceId);
    }
}
