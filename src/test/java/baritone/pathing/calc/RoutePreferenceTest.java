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

package baritone.pathing.calc;

import org.junit.Test;

import static org.junit.Assert.*;

public class RoutePreferenceTest {
    @Test
    public void weightsAreStablePerSearchAndBounded() {
        RoutePreference a = new RoutePreference(42, 0.035, 0.45);
        RoutePreference b = new RoutePreference(43, 0.035, 0.45);
        for (long i = -5000; i < 5000; i++) {
            assertTrue(a.factor(i) >= 1 && a.factor(i) <= 1.035);
            assertEquals(a.factor(i), a.factor(i), 0);
            assertNotEquals(a.factor(i), b.factor(i), 0);
        }
    }

    @Test
    public void straightAndVerticalMovesHaveNoTurnCost() {
        RoutePreference a = new RoutePreference(42, 0, 1);
        assertEquals(0, a.bend(1, 1, 2, 2), 0);
        assertEquals(0, a.bend(0, 0, 1, 1), 0);
        assertEquals(1, a.bend(1, 0, 0, 1), 0);
        assertEquals(2, a.bend(1, 0, -1, 0), 0);
        assertTrue(a.bend(1, 0, 1, 1) < 1);
    }

    @Test
    public void zeroOrInvalidSettingsDisablePreference() {
        RoutePreference a = new RoutePreference(50, Double.NaN, -10);
        assertEquals(1, a.factor(42), 0);
        assertEquals(0, a.bend(1, 0, 0, 1), 0);
    }
}
