package ru.speedvolume;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import ru.speedvolume.core.VolumeCurve;

final class CurveView extends View {
    interface PointClick { void onPoint(int index); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final Path fill = new Path();
    private final DashPathEffect previewDash;
    private LinearGradient fillGradient;
    private VolumeCurve curve = VolumeCurve.defaults();
    private double live = Double.NaN;
    private int preview = 60;
    private PointClick click;

    CurveView(Context context) {
        super(context);
        previewDash = new DashPathEffect(new float[]{dp(4), dp(4)}, 0);
        setContentDescription("График зависимости громкости от скорости. Точки также доступны в списке ниже");
        setClickable(true);
    }

    void setCurve(VolumeCurve curve) { this.curve = curve; invalidate(); }
    void setLive(double speed) { live = speed; invalidate(); }
    void setPreview(int speed) { preview = speed; invalidate(); }
    void setPointClick(PointClick click) { this.click = click; }
    int maximumSpeed() { return Math.max(150, ((curve.points().get(curve.points().size() - 1).speed + 49) / 50) * 50); }
    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private float x(double speed) { return dp(37) + (getWidth() - dp(53)) * (float) Math.min(1, Math.max(0, speed / maximumSpeed())); }
    private float y(double percent) { return dp(20) + (getHeight() - dp(53)) * (1 - (float) percent / 100); }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        fillGradient = new LinearGradient(0, y(100), 0, y(0), 0x3091F4CC, 0x0291F4CC, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setStrokeWidth(dp(1));
        paint.setTextSize(dp(10));
        paint.setStyle(Paint.Style.FILL);
        for (int percent = 0; percent <= 100; percent += 25) {
            paint.setColor(0xFF293747);
            canvas.drawLine(x(0), y(percent), x(maximumSpeed()), y(percent), paint);
            if (percent % 50 == 0) {
                paint.setColor(0xFF92A3B8);
                paint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(String.valueOf(percent), dp(28), y(percent) + dp(3), paint);
            }
        }
        for (int i = 0; i <= 3; i++) {
            int speed = (int) Math.round(maximumSpeed() * i / 3.0);
            paint.setColor(0xFF92A3B8);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(String.valueOf(speed), x(speed), getHeight() - dp(10), paint);
        }
        line.reset();
        line.moveTo(x(0), y(curve.percentAt(0)));
        for (VolumeCurve.Point point : curve.points()) line.lineTo(x(point.speed), y(point.volume));
        line.lineTo(x(maximumSpeed()), y(curve.percentAt(maximumSpeed())));
        fill.set(line);
        fill.lineTo(x(maximumSpeed()), y(0));
        fill.lineTo(x(0), y(0));
        fill.close();
        paint.setShader(fillGradient);
        canvas.drawPath(fill, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.5f));
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xFF91F4CC);
        canvas.drawPath(line, paint);
        paint.setStyle(Paint.Style.FILL);
        for (VolumeCurve.Point point : curve.points()) {
            paint.setColor(0xFF91F4CC);
            canvas.drawCircle(x(point.speed), y(point.volume), dp(5), paint);
            paint.setColor(0xFF15202E);
            canvas.drawCircle(x(point.speed), y(point.volume), dp(2.5f), paint);
        }
        paint.setStrokeWidth(dp(1));
        paint.setColor(0xFFFFCB80);
        paint.setPathEffect(previewDash);
        canvas.drawLine(x(preview), y(0), x(preview), y(curve.percentAt(preview)), paint);
        paint.setPathEffect(null);
        canvas.drawCircle(x(preview), y(curve.percentAt(preview)), dp(4), paint);
        if (Double.isFinite(live)) {
            paint.setColor(0x4091F4CC);
            canvas.drawCircle(x(live), y(curve.percentAt(live)), dp(10), paint);
            paint.setColor(0xFF91F4CC);
            canvas.drawCircle(x(live), y(curve.percentAt(live)), dp(6), paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            performClick();
            int closest = -1;
            double distance = dp(28) * dp(28);
            for (int i = 0; i < curve.points().size(); i++) {
                VolumeCurve.Point point = curve.points().get(i);
                double dx = event.getX() - x(point.speed);
                double dy = event.getY() - y(point.volume);
                double candidate = dx * dx + dy * dy;
                if (candidate < distance) { distance = candidate; closest = i; }
            }
            if (closest >= 0 && click != null) click.onPoint(closest);
            return true;
        }
        return event.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(event);
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}

