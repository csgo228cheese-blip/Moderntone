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
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class WorkSequenceTest {
    private static final BlockPos HOME=BlockPos.ZERO;
    private static final BlockPos FRONT=new BlockPos(1,7,0), BACK=new BlockPos(2,7,0);
    private static class World implements WorkSequence.World {
        int ceiling=12;
        public boolean safe(BlockPos p) { return p.getY()==-1; }
        public boolean open(BlockPos p) { return p.getY()<ceiling; }
        public int work(BlockPos p) { return 5; }
        public boolean reachable(BlockPos feet,BlockPos p,Set<BlockPos> removed) {
            return p.distManhattan(feet)<=6 && (!p.equals(BACK) || removed.contains(FRONT));
        }
    }
    @Test public void onlySpendSupportsWithACompleteReturn() {
        var world=new World();
        var targets=List.of(BACK,FRONT);
        for (int ceiling=3;ceiling<=10;ceiling++) for (int stock=0;stock<=6;stock++)
            for (int quota=1;quota<=6;quota++) {
                world.ceiling=ceiling;
                var plan=WorkSequence.search(world,HOME,List.of(HOME),targets,stock,4,quota);
                if (stock<2 || ceiling<5) { assertNull(plan); continue; }
                assertNotNull(plan);
                int balance=stock;
                var owned=new ArrayDeque<BlockPos>();
                var outputs=new ArrayList<BlockPos>();
                for (var action:plan.steps()) switch(action.kind()) {
                    case RAISE -> { assertTrue(--balance>=0); owned.push(action.at()); }
                    case MINE -> outputs.add(action.at());
                    case RECOVER -> { assertEquals(owned.pop(),action.at()); balance++; }
                    default -> fail();
                }
                assertEquals(stock,balance);
                assertTrue(owned.isEmpty());
                assertEquals(FRONT,outputs.getFirst());
                assertEquals(stock>=3 && ceiling>=6 && quota>=2?2:1,outputs.size());
                assertEquals(plan.yield(),outputs.size());
            }
    }
    @Test public void walkInsteadOfBuilding() {
        var plan=WorkSequence.search(new World(),HOME,List.of(HOME,HOME.east()),List.of(FRONT.below()),2,10,2);
        assertEquals(0,plan.height());
        assertEquals(WorkSequence.Kind.WALK,plan.steps().getFirst().kind());
        assertEquals(WorkSequence.Kind.RETURN,plan.steps().getLast().kind());
    }
}
