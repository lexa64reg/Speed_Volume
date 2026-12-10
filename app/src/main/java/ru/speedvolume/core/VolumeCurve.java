package ru.speedvolume.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** A piecewise linear curve in km/h and percent of the device's media volume range. */
public final class VolumeCurve {
    public static final class Point {
        public final int speed;
        public final int volume;

        public Point(int speed, int volume) {
            this.speed = speed;
            this.volume = volume;
        }
    }

    private final List<Point> points;

    public VolumeCurve(List<Point> source) {
        if (source == null || source.size() < 2 || source.size() > 12) {
            throw new IllegalArgumentException("Нужно от 2 до 12 точек");
        }
        ArrayList<Point> sorted = new ArrayList<>(source);
        if (sorted.contains(null)) throw new IllegalArgumentException("Пустая точка");
        sorted.sort(Comparator.comparingInt(point -> point.speed));
        int previous = -1;
        for (Point point : sorted) {
            if (point.speed < 0 || point.speed > 250 || point.speed == previous) {
                throw new IllegalArgumentException("Скорости должны различаться и быть от 0 до 250 км/ч");
            }
            if (point.volume < 0 || point.volume > 100) {
                throw new IllegalArgumentException("Громкость должна быть от 0 до 100 %");
            }
            previous = point.speed;
        }
        if (sorted.get(0).speed != 0) {
            throw new IllegalArgumentException("Первая точка должна быть на 0 км/ч");
        }
        points = Collections.unmodifiableList(sorted);
    }

    public static VolumeCurve defaults() {
        return new VolumeCurve(Arrays.asList(new Point(0, 25), new Point(30, 40),
                new Point(60, 55), new Point(100, 70), new Point(130, 80)));
    }

    public List<Point> points() { return points; }

    public double percentAt(double speedKmh) {
        if (!Double.isFinite(speedKmh)) throw new IllegalArgumentException("Некорректная скорость");
        if (speedKmh <= 0) return points.get(0).volume;
        for (int i = 1; i < points.size(); i++) {
            Point left = points.get(i - 1);
            Point right = points.get(i);
            if (speedKmh <= right.speed) {
                double ratio = (speedKmh - left.speed) / (right.speed - left.speed);
                return left.volume + ratio * (right.volume - left.volume);
            }
        }
        return points.get(points.size() - 1).volume;
    }

    public int indexAt(double speedKmh, int minIndex, int maxIndex) {
        if (minIndex < 0 || maxIndex < minIndex) throw new IllegalArgumentException("Invalid volume range");
        return minIndex + (int) Math.round((maxIndex - minIndex) * percentAt(speedKmh) / 100.0);
    }

    /** A small dead band around a step boundary prevents alternating volume steps. */
    public int targetIndex(double speedKmh, int minIndex, int maxIndex, int current) {
        int nominal = indexAt(speedKmh, minIndex, maxIndex);
        int floorPercent = points.get(0).volume;
        for (Point point : points) floorPercent = Math.min(floorPercent, point.volume);
        int floorIndex = minIndex + (int) Math.ceil((maxIndex - minIndex) * floorPercent / 100.0);
        nominal = Math.max(floorIndex, nominal);
        double exact = minIndex + (maxIndex - minIndex) * percentAt(speedKmh) / 100.0;
        return current >= floorIndex && current <= maxIndex && Math.abs(exact - current) <= 0.65
                ? current : nominal;
    }
}

