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

/** Smooth, nonperiodic offsets measured from a fixed aim, never from the previous frame. */
final class GazeMotion {
    private final ForkableRandom random;
    private final Curve slow = new Curve(), fast = new Curve(), tremor = new Curve();

    GazeMotion(ForkableRandom random) { this.random = random; }

    Rotation offset(Rotation target, double strength) {
        if (!(strength > 0) || !Double.isFinite(strength)) return target;
        slow.advance(11, 19);
        fast.advance(4, 6);
        tremor.advance(2, 2);
        double weight = Math.min(2, strength);
        return new Rotation(target.getYaw() + (float) ((slow.x * 0.355 + fast.x * 0.092 + tremor.x * 0.032) * weight),
                Rotation.clampPitch(target.getPitch() + (float) ((slow.y * 0.235 + fast.y * 0.062 + tremor.y * 0.023) * weight)));
    }

    private final class Curve {
        private int age, duration;
        private double x, y, x0, y0, dx, dy;

        void advance(int min, int range) {
            if (age >= duration) {
                age = 0;
                duration = min + (int) (range * random.nextDouble());
                x0 = x;
                y0 = y;
                dx = random.nextDouble() * 2 - 1 - x0;
                dy = random.nextDouble() * 2 - 1 - y0;
            }
            double t = ++age / (double) duration;
            double ease = t * t * (3 - 2 * t);
            x = x0 + dx * ease;
            y = y0 + dy * ease;
        }
    }
}
