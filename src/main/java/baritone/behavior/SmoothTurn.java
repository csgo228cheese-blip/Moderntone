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

/** Advance once per controlled game tick, independently of render rate. */
final class SmoothTurn {
    private final Axis yaw = new Axis();
    private final Axis pitch = new Axis();

    Rotation step(Rotation from, Rotation to, int ticks, double limit) {
        double omega = 3.0 / Math.clamp(ticks, 2, 20);
        double decay = Math.exp(-omega);
        double cap = Double.isFinite(limit) ? Math.clamp(limit, 1, 90) : 24;
        float dy = Rotation.normalizeYaw(to.getYaw() - from.getYaw());
        float dx = Rotation.clampPitch(to.getPitch()) - from.getPitch();
        return new Rotation(from.getYaw() + yaw.step(dy, omega, decay, cap),
                from.getPitch() + pitch.step(dx, omega, decay, cap)).clamp();
    }

    void reset() {
        yaw.reset();
        pitch.reset();
    }

    float yawRemaining(float partial) {
        return yaw.remaining(partial);
    }

    float pitchRemaining(float partial) {
        return pitch.remaining(partial);
    }

    private static final class Axis {
        private double velocity;
        private double startVelocity;
        private float travel;

        void reset() {
            velocity = startVelocity = travel = 0;
        }

        // Cubic Hermite interpolation expressed as distance back from the tick endpoint.
        // Bound both tangents so even an abrupt stop cannot overshoot the interval.
        float remaining(float partial) {
            double t = Math.clamp(partial, 0, 1);
            double u = 1 - t;
            double bound = 1.5 * Math.abs(travel);
            double start = Math.clamp(startVelocity, -bound, bound);
            double end = Math.clamp(velocity, -bound, bound);
            return (float) (u * u * (1 + 2 * t) * travel - t * u * u * start + t * t * u * end);
        }

        // Exact critically damped spring solution over one tick, with bounded travel.
        float step(float error, double omega, double decay, double cap) {
            if (velocity * error < 0) velocity = 0;
            startVelocity = velocity;
            double b = velocity - omega * error;
            double delta = error + (b - error) * decay;
            if (Math.abs(error) < 0.02 || Math.abs(delta) >= Math.abs(error)) {
                velocity = 0;
                travel = error;
                return travel;
            }
            velocity = Math.clamp((velocity - omega * b) * decay, -cap, cap);
            travel = (float) Math.clamp(delta, -cap, cap);
            return travel;
        }
    }
}
