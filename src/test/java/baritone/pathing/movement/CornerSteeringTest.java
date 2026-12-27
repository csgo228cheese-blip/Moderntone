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

package baritone.pathing.movement;

import org.junit.Test;
import static org.junit.Assert.*;

public class CornerSteeringTest {
    @Test
    public void turnVariationIsStableAndBounded() {
        var state = new MovementState();
        for (int i = 0; i <= 100; i++) {
            assertSame(state.turn(), state.turn());
            double lead = state.turn().adjust(0.36, i * 0.02, i * 0.003);
            assertTrue(lead >= 0.23 && lead < 0.39);
        }
    }

    @Test
    public void noLeadOnStraightLinesReversalsOrDistantTurns() {
        assertEquals(0, CornerSteering.lead(1, 0, 1, 0, 0.5), 0);
        assertEquals(0, CornerSteering.lead(1, 0, -1, 1, 0.5), 0);
        assertEquals(0, CornerSteering.lead(1, 0, 0, 1, 1.6), 0);
    }

    @Test
    public void leadIncreasesSmoothlyAndIsBoundedEvenOnDiagonals() {
        double previous = 0;
        for (int i = 0; i <= 150; i++) {
            double distance = 1.5 - i / 100.0;
            double lead = CornerSteering.lead(1, 0, 0, 1, distance);
            assertTrue(lead >= previous && lead <= 0.36);
            assertEquals(lead, CornerSteering.lead(1, 0, 1, 1, distance) * Math.sqrt(2), 1e-8);
            previous = lead;
        }
        assertEquals(0.36, previous, 0);
    }
}
