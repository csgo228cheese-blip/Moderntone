/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.behavior;

import baritone.behavior.look.ForkableRandom;

/** Visual offsets only. Never feed these angles back into aim, ray casts or steering. */
final class CameraMotion {
    private final ForkableRandom random;
    private final Axis yaw = new Axis();
    private final Axis pitch = new Axis();
    private double stride, breath, walking, strength;
    private int age, duration;

    CameraMotion(ForkableRandom random) {
        this.random = random;
    }

    void tick(double limit, boolean active, boolean focused, double distance) {
        if (!Double.isFinite(limit) || limit <= 0 || !Double.isFinite(distance)) {
            reset();
            return;
        }
        if (!active && strength < 0.001) {
            if (duration != 0) reset();
            return;
        }
        if (age >= duration) {
            // Drift between small points of attention, returning near centre between longer looks.
            duration = 13 + (int) (random.nextDouble() * 32);
            age = 0;
            double radius = 0.25 + 0.75 * random.nextDouble();
            yaw.retarget(radius * (2 * random.nextDouble() - 1));
            pitch.retarget(radius * (2 * random.nextDouble() - 1));
        }
        double t = ++age / (double) duration;
        double blend = t * t * (3 - 2 * t);
        double step = Math.clamp(distance, 0, 0.35);
        stride = (stride + step * Math.PI / 1.4) % (2 * Math.PI);
        breath = (breath + 0.089) % (2 * Math.PI);
        walking += 0.35 * (Math.min(step / 0.22, 1) - walking);
        double desired = active ? Math.min(limit, 2) * (focused ? 0.10 : 0.48 + 0.52 * walking) : 0;
        strength += (desired - strength) * (desired < strength ? 0.48 : 0.2);
        yaw.push(strength * (0.86 * yaw.drift(blend) + 0.14 * walking * Math.sin(stride)));
        pitch.push(strength * (0.46 * pitch.drift(blend) + 0.085 * Math.sin(breath)
                + 0.075 * walking * Math.sin(2 * stride)));
    }

    float yaw(float partial) { return yaw.sample(partial); }
    float pitch(float partial) { return pitch.sample(partial); }

    void reset() {
        age = duration = 0;
        stride = breath = walking = strength = 0;
        yaw.reset();
        pitch.reset();
    }

    private static final class Axis {
        private double start, end, a, b, c;

        void retarget(double value) {
            start = end;
            end = value;
        }

        double drift(double t) { return start + t * (end - start); }

        void push(double value) {
            a = b;
            b = c;
            c = value;
        }

        // Quadratic B-spline. Adjacent ticks share both position and slope at the seam.
        float sample(float partial) {
            double t = Math.clamp(partial, 0, 1);
            double u = 1 - t;
            return (float) (b + 0.5 * (u * u * (a - b) + t * t * (c - b)));
        }

        void reset() { start = end = a = b = c = 0; }
    }
}
