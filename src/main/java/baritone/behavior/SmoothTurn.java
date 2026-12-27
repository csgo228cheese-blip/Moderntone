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

import baritone.api.utils.Rotation;
import baritone.behavior.look.ForkableRandom;

/** A finite two-axis reach followed, when necessary, by a smaller correction. */
final class SmoothTurn {
    private final ForkableRandom random;
    private final Axis yaw = new Axis();
    private final Axis pitch = new Axis();
    private Rotation destination;
    private int age, duration;
    private double skew, pitchLag, arc, residual, cadence, phase;
    private boolean precise;

    SmoothTurn(ForkableRandom random) {
        this.random = random;
    }

    Rotation step(Rotation from, Rotation to, int ticks, double limit, boolean focus) {
        double cap = Double.isFinite(limit) ? Math.clamp(limit, 1, 90) : 24;
        // Keep sub-tick precision when the raw difference is almost a full turn.
        double dy = ((double) to.getYaw() - from.getYaw()) % 360;
        if (dy > 180) dy -= 360;
        if (dy < -180) dy += 360;
        float dp = Rotation.clampPitch(to.getPitch()) - from.getPitch();
        double distance = Math.hypot(dy, dp);
        // RotationUtils.reachable marks an already acquired block with pitch + 0.0001.
        // Replaying that marker each tick would slowly push the crosshair off the face.
        if (focus && dy == 0 && Math.abs(dp) <= 0.00011f) {
            reset();
            return from;
        }
        double shift = destination == null ? Double.POSITIVE_INFINITY :
                Math.hypot(Rotation.normalizeYaw(destination.getYaw() - to.getYaw()),
                        destination.getPitch() - to.getPitch());
        // Retain progress for a moving target. Restart only for a distinct new intent.
        if (age >= duration || focus != precise || shift > Math.max(4, distance * 0.65)) {
            begin(distance, dy, dp, ticks, cap, focus);
        }
        destination = to;
        double t0 = age / (double) duration;
        double t1 = ++age / (double) duration;
        double y0 = progress(t0, skew);
        double y1 = progress(t1, skew);
        double p0 = progress(t0, skew - pitchLag);
        double p1 = progress(t1, skew - pitchLag);
        double yawStep = reach(dy, y0, y1);
        // A wide horizontal sweep follows a shallow arc. Its contribution vanishes
        // at the endpoint, even if the destination moved during the sweep.
        double pitchStep = reach(dp, p0, p1) + arc * 4 * (p1 - p0) * (1 - p1);
        if (distance < 0.01) {
            yawStep = dy;
            pitchStep = dp;
            age = duration;
        }
        float nextYaw = from.getYaw() + (float) Math.clamp(yawStep, -cap, cap);
        float nextPitch = Rotation.clampPitch(from.getPitch() + (float) Math.clamp(pitchStep, -cap, cap));
        yaw.record(nextYaw - from.getYaw(), age == duration);
        pitch.record(nextPitch - from.getPitch(), age == duration);
        return new Rotation(nextYaw, nextPitch);
    }

    private void begin(double distance, double dy, double dp, int ticks, double cap, boolean focus) {
        age = 0;
        precise = focus;
        double tempo = (0.84 + 0.32 * random.nextDouble()) * Math.clamp(ticks, 2, 20) / 5.0;
        double time = tempo * (1.5 + 1.15 * Math.log1p(distance));
        duration = distance < 0.15 ? 1 : (int) Math.ceil(Math.max(time, 1.85 * Math.max(Math.abs(dy), Math.abs(dp)) / cap));
        // Front-load the major movement. Vary timing locally, preserving both endpoints.
        skew = 0.37 + 0.28 * random.nextDouble();
        cadence = 0.008 + random.nextDouble() * 0.026;
        phase = 2 * Math.PI * random.nextDouble();
        pitchLag = (random.nextDouble() - 0.30) * 0.44;
        arc = Math.abs(dy) > 24 && Math.abs(dp) < 0.25 * Math.abs(dy)
                ? Math.min(4.5, Math.abs(dy) * 0.04) * (2 * random.nextDouble() - 1) : 0;
        // Reserve a little of a long movement for a separate, slower final adjustment.
        residual = distance > 18 ? (0.015 + 0.035 * random.nextDouble()) : 0;
    }

    private double reach(double error, double a, double b) {
        double scale = 1 - residual;
        return error * (b - a) * scale / (1 - a * scale);
    }

    private double progress(double t, double skew) {
        // A short hesitation is a local slowdown, never a frozen tick.
        double pace = skew + cadence * Math.sin(phase + 3 * Math.PI * t);
        double u = Math.clamp(t + pace * t * (1 - t),0,1);
        return u * u * u * (10 + u * (-15 + 6 * u));
    }

    void reset() {
        destination = null;
        age = duration = 0;
        yaw.reset();
        pitch.reset();
    }

    float yawRemaining(float partial) { return yaw.remaining(partial); }
    float pitchRemaining(float partial) { return pitch.remaining(partial); }

    private static final class Axis {
        private float travel, start, end;

        void reset() { travel = start = end = 0; }

        void record(float delta, boolean last) {
            start = end * delta > 0 ? Math.copySign(Math.min(Math.abs(end), 1.5f * Math.abs(delta)), delta) : 0;
            travel = delta;
            end = last ? 0 : delta;
        }

        float remaining(float partial) {
            double t = Math.clamp(partial, 0, 1);
            double u = 1 - t;
            return (float) (u * u * (1 + 2 * t) * travel - t * u * u * start + t * t * u * end);
        }
    }
}
