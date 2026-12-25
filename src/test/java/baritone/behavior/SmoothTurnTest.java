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
import org.junit.Test;

import static org.junit.Assert.*;

public class SmoothTurnTest {
    private final SmoothTurn turn = new SmoothTurn();

    @Test
    public void crossesSeamInBothDirections() {
        for (int sign : new int[]{-1, 1}) {
            Rotation current = new Rotation(sign * 179, 0);
            for (int i = 0; i < 30; i++) {
                current = turn.step(current, new Rotation(-sign * 179, 0), 5, 24);
                assertTrue(sign * current.getYaw() >= 179 && sign * current.getYaw() <= 181);
            }
            assertEquals(sign * 181, current.getYaw(), 0);
        }
    }

    @Test
    public void limitsTravelAndSettlesWithoutOvershoot() {
        Rotation current = new Rotation(0, -90);
        for (int i = 0; i < 80; i++) {
            Rotation next = turn.step(current, new Rotation(180, 105), 5, 12);
            assertTrue(next.getYaw() >= current.getYaw() && next.getYaw() <= 180);
            assertTrue(next.getPitch() >= current.getPitch() && next.getPitch() <= 90);
            assertTrue(next.getYaw() - current.getYaw() <= 12.001);
            assertTrue(next.getPitch() - current.getPitch() <= 12.001);
            current = next;
        }
        assertEquals(180, current.getYaw(), 0);
        assertEquals(90, current.getPitch(), 0);
    }

    @Test
    public void reversesAndResets() {
        Rotation start = new Rotation(0, 0);
        Rotation target = new Rotation(75, -30);
        Rotation first = turn.step(start, target, 5, 24);
        Rotation second = turn.step(first, target, 5, 24);
        assertTrue(second.getYaw() > 2 * first.getYaw());
        assertTrue(turn.step(second, start, 5, 24).getYaw() < second.getYaw());
        turn.reset();
        assertTrue(first.isReallyCloseTo(turn.step(start, target, 5, 24)));
    }

    @Test
    public void invalidSettingsStillProduceBoundedSteps() {
        Rotation result = turn.step(new Rotation(0, 0), new Rotation(170, 90), -1, Double.NaN);
        assertEquals(24, result.getYaw(), 0);
    }

    @Test
    public void framesAreMonotoneAndDoNotAdvanceTheController() {
        Rotation current = new Rotation(0, 0);
        for (int tick = 0; tick < 30; tick++) {
            Rotation next = turn.step(current, new Rotation(130, -70), 5, 24);
            float last = turn.yawRemaining(0);
            assertEquals(current.getYaw(), next.getYaw() - last, 0.0001);
            for (int frame = 1; frame <= 100; frame++) {
                float remaining = turn.yawRemaining(frame / 100f);
                assertTrue(remaining >= 0 && remaining <= last);
                assertTrue(turn.pitchRemaining(frame / 100f) <= 0);
                last = remaining;
            }
            assertEquals(0, last, 0);
            current = next;
        }
        turn.reset();
        assertEquals(0, turn.yawRemaining(0.5f), 0);
    }
}
