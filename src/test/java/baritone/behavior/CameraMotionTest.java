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
import org.junit.Test;

import static org.junit.Assert.*;

public class CameraMotionTest {
    private final CameraMotion motion = new CameraMotion(new ForkableRandom(101));

    @Test
    public void steadyWalkAndStationaryActionsBothMoveWithinBounds() {
        for (boolean focused : new boolean[]{false, true}) {
            motion.reset();
            double limit = focused ? 0.09 : 0.9;
            double maxYaw = 0, maxPitch = 0;
            for (int i = 0; i < 2000; i++) {
                motion.tick(0.9, true, focused, focused ? 0 : 0.21);
                maxYaw = Math.max(maxYaw, Math.abs(motion.yaw(0.5f)));
                maxPitch = Math.max(maxPitch, Math.abs(motion.pitch(0.5f)));
            }
            assertTrue(maxYaw > limit * 0.4 && maxYaw <= limit);
            assertTrue(maxPitch > limit * 0.2 && maxPitch <= limit * 0.62);
        }
    }

    @Test
    public void continuousAcrossTicksAndIndependentOfRenderRate() {
        CameraMotion other = new CameraMotion(new ForkableRandom(101));
        for (int i = 0; i < 400; i++) {
            float yaw = motion.yaw(1), pitch = motion.pitch(1);
            motion.tick(1.0, true, i % 53 < 15, 0.25);
            other.tick(1.0, true, i % 53 < 15, 0.25);
            assertEquals(yaw, motion.yaw(0), 0);
            assertEquals(pitch, motion.pitch(0), 0);
            for (int j = 0; j <= 60; j++) {
                motion.yaw(j / 60f);
                motion.pitch(j / 60f);
            }
            assertEquals(other.yaw(0.75f), motion.yaw(0.75f), 0);
            assertEquals(other.pitch(0.75f), motion.pitch(0.75f), 0);
        }
    }

    @Test
    public void fadesWhenControlEndsAndResetsOnDisable() {
        for (int i = 0; i < 100; i++) motion.tick(1, true, false, 0.2);
        for (int i = 0; i < 20; i++) motion.tick(1, false, false, 0.2);
        assertStill();
        for (double limit : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            for (int i = 0; i < 40; i++) motion.tick(1, true, false, 0.2);
            motion.tick(limit, true, false, 0.2);
            assertStill();
        }
    }

    private void assertStill() {
        for (float partial : new float[]{0, 0.5f, 1}) {
            assertEquals(0, motion.yaw(partial), 0);
            assertEquals(0, motion.pitch(partial), 0);
        }
    }
}
