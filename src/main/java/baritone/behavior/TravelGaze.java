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

/** Select a point of attention independently from the immediate steering direction. */
final class TravelGaze {
    private final ForkableRandom random;
    private int hold;
    private double lateral, vertical;
    private float heading;

    TravelGaze(ForkableRandom random) {
        this.random = random;
    }

    Rotation aim(float steering, double dx, double dy, double dz, double amount) {
        double run = Math.hypot(dx, dz);
        double lead = run < 0.75 ? 0 : Rotation.normalizeYaw((float) Math.toDegrees(Math.atan2(-dx, dz)) - steering);
        // Do not look back across a switchback or fixate on a block under our feet.
        if (Math.abs(lead) > 85) lead = 0;
        float direction = steering + (float) Math.clamp(lead * 0.82, -32, 32);
        double slope = Math.toDegrees(Math.atan2(dy, Math.max(2, run)));
        if (hold <= 0 || Math.abs(Rotation.normalizeYaw(direction - heading)) > 22) {
            heading = direction;
            hold = 10 + (int) (random.nextDouble() * 22);
            // Occasional wider glances alternate with more central fixations.
            double width = random.nextDouble() < 0.25 ? 8 : 3.5;
            lateral = (2 * random.nextDouble() - 1) * width;
            vertical = (2 * random.nextDouble() - 1) * 3.5;
        }
        hold--;
        double weight = Double.isFinite(amount) ? Math.clamp(amount, 0, 2) : 0;
        return new Rotation(direction + (float) (weight * lateral),
                (float) (7 - Math.clamp(slope, -26, 22) + weight * vertical));
    }

    void reset() { hold = 0; }
}
