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

package baritone.process;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class WorkPlanTest {
    @Test public void seamAimingDoesNotRequireLargeTurns() {
        for (int angle=0;angle<360;angle++) for (int radius=100;radius<=346;radius+=3) {
            double r=radius/1000.0, inset=TreePlan.seamInset(r);
            double x=r*Math.cos(Math.toRadians(angle)),z=r*Math.sin(Math.toRadians(angle));
            for (int i:new int[]{-1,1}) for (int j:new int[]{-1,1}) {
                double yaw=Math.atan2(x-i*inset,z-j*inset)-Math.atan2(x,z);
                assertTrue(Math.abs(Math.IEEEremainder(Math.toDegrees(yaw),360))<8);
            }
        }
    }

    @Test public void collisionForecastUsesSpeedAndBrakesNearGoal() {
        var simulation = new PushSimulation();
        Vec3 heading = new Vec3(0, 0, 1);
        var far = simulation.choose(new Vec3(0, 0, -2), Vec3.ZERO, Vec3.ZERO, Vec3.ZERO,
                heading.scale(5), heading, 0.75, true);
        assertTrue(far.advance());
        assertTrue(far.sprint());
        var close = simulation.choose(new Vec3(0, 0, -0.5), Vec3.ZERO, heading.scale(0.18), heading.scale(0.14),
                heading.scale(0.28), heading, 0.75, true);
        assertFalse(close.advance());
    }

    @Test
    public void stairsRemainSupportedAndClearUntilDescent() {
        for (int height : new int[]{5, 6, 8, 15, 30, 55}) {
            for (int start = 0; start < 4; start++) {
                for (int direction : new int[]{-1, 1}) {
                    HashSet<BlockPos> logs = new HashSet<>();
                    BlockPos base = new BlockPos(-20, 64, 15);
                    for (int i = 0; i < height; i++)
                        for (int j = 0; j < 4; j++) logs.add(base.offset(j / 2, i, j % 2));
                    BlockPos feet = null;
                    int peak = 0;
                    for (var step : TreePlan.spiral(base, height, start, direction)) {
                        BlockPos at = step.pos();
                        switch (step.kind()) {
                            case SUPPORT -> assertTrue(logs.contains(at));
                            case CUT -> {
                                assertTrue(logs.remove(at));
                                if (feet != null) assertNotEquals(feet.below(), at);
                            }
                            case WALK -> {
                                if (feet != null) {
                                    assertEquals(2, at.distSqr(feet), 0);
                                    assertEquals(1, Math.abs(at.getY() - feet.getY()));
                                    if (at.getY() > feet.getY()) assertFalse(logs.contains(feet.above(2)));
                                }
                                assertTrue(at.getY() == base.getY() || logs.contains(at.below()));
                                assertFalse(logs.contains(at));
                                assertFalse(logs.contains(at.above()));
                                feet = at;
                                peak = Math.max(peak, at.getY());
                            }
                        }
                    }
                    assertTrue(logs.isEmpty());
                    assertEquals(base.getY(), feet.getY());
                    assertEquals(base.getY() + height - 2, peak);
                }
            }
        }
    }

    @Test public void accessibleLayerBeatsDeepShaft() {
        BlockPos start = new BlockPos(15, 80, -16);
        assertTrue(MineProcess.workCost(start, start.east(9)) < MineProcess.workCost(start, start.below(5)));
        assertTrue(MineProcess.workCost(start, start.east()) < MineProcess.workCost(start, start.west(10)));
        assertTrue(MineProcess.workCost(start, start.below()) < MineProcess.workCost(start, start.east(20)));
    }

    @Test public void prioritizesFrontOverCloserBlockBehind() {
        var center = BlockPos.ZERO;
        var row = Set.of(center, center.west(), center.east());
        assertEquals(3, MiningSession.runLength(center.west(), row));
        assertEquals(2, MiningSession.runLength(center, row));
        assertTrue(MiningSession.cost(4.5, 60, 30, false) < MiningSession.cost(1, 165, 0, true));
        assertTrue(MiningSession.cost(3, 10, 5, true) < MiningSession.cost(2, 0, 0, false));
    }

    @Test public void pushRepositionsBeforeContact() {
        Vec3 goal = new Vec3(0,0,10);
        var wrongSide = PushProcess.approach(new Vec3(0,0,1), Vec3.ZERO, goal, Vec3.ZERO, 0.8, 0);
        assertFalse(wrongSide.contact());
        assertTrue(wrongSide.move().x != 0);
        var behind = PushProcess.approach(new Vec3(0,0,-1), Vec3.ZERO, goal, Vec3.ZERO, 0.8, 0);
        assertTrue(behind.contact());
        assertTrue(behind.move().z > 0);
        assertEquals(0, behind.move().x, 0);
    }
}
