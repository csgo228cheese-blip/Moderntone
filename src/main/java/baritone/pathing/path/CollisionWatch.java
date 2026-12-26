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

package baritone.pathing.path;

import baritone.api.pathing.movement.IMovement;

/** Detect a stationary ground or wading step even when the client reports no collision, never ordinary slow progress. */
final class CollisionWatch {
    private IMovement step;
    private double anchorX;
    private double anchorZ;
    private int blockedTicks;

    void reset() {
        blockedTicks = 0;
        step = null;
    }

    boolean update(IMovement current, boolean expectProgress, double x, double z) {
        if (!expectProgress) {
            reset();
            return false;
        }
        double dx = x - anchorX;
        double dz = z - anchorZ;
        if (current != step || blockedTicks == 0 || dx * dx + dz * dz >= 0.08 * 0.08) {
            step = current;
            anchorX = x;
            anchorZ = z;
            blockedTicks = 0;
        }
        return ++blockedTicks >= 24;
    }
}
