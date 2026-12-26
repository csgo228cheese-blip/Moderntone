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

import org.junit.Test;
import static org.junit.Assert.*;

public class CollisionWatchTest {
    @Test
    public void sweptFootprintIncludesNarrowCornersInEitherDirection() {
        assertTrue(DirectWalk.crosses(0.5, 0.5, 6, 3, 0.39, 2, 2));
        assertTrue(DirectWalk.crosses(6.5, 3.5, -6, -3, 0.39, 2, 2));
        assertFalse(DirectWalk.crosses(0.5, 0.5, 6, 3, 0.39, 0, 3));
    }

    @Test
    public void axisAlignedFootprintStopsAtEndpoints() {
        assertTrue(DirectWalk.crosses(-3.5, 0.5, 0, 6, 0.39, -4, 6));
        assertFalse(DirectWalk.crosses(-3.5, 0.5, 0, 6, 0.39, -4, 7));
        assertFalse(DirectWalk.crosses(-3.5, 0.5, 0, 6, 0.39, -3, 2));
        assertFalse(DirectWalk.crosses(-3.5, 0.5, -6, 0, 0.39, -2, 0));
    }

    private final CollisionWatch watch = new CollisionWatch();

    @Test
    public void interruptionRestartsTheWindow() {
        for (int i = 0; i < 23; i++) assertFalse(watch.update(null, true, 1, 1));
        assertFalse(watch.update(null, false, 1, 1));
        for (int i = 0; i < 23; i++) assertFalse(watch.update(null, true, 1, 1));
        assertTrue(watch.update(null, true, 1, 1));
    }

    @Test
    public void slowWalkAlongWallIsNotStuck() {
        for (int i = 0; i < 200; i++) assertFalse(watch.update(null, true, i * 0.01, 0));
    }
}
