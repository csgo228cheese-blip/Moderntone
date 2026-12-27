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

package baritone.expedition;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class EscapePlanTest {
    private static Threats.Contact enemy(int x,int z) {
        var p=Vec3.atBottomCenterOf(new BlockPos(x,0,z));
        return new Threats.Contact(p,p,6,false);
    }

    @Test public void rejectDeadEndAndFindExitAfterTurn() {
        var leg=EscapePlan.search(BlockPos.ZERO,List.of(enemy(0,3),enemy(1,3)),Vec3.ZERO,
                p->p.getX()==0 && p.getZ()>=-2 && p.getZ()<=0
                        || p.getX()<=0 && p.getZ()==0 || p.getX()==-3 && p.getZ()<0);
        assertNotNull(leg);
        assertTrue(leg.getX()<0);
        assertEquals(0,leg.getZ());
    }
    @Test public void noDiagonalThroughSolidCorners() {
        assertNull(EscapePlan.search(BlockPos.ZERO,List.of(enemy(0,1)),Vec3.ZERO,p->p.getX()*p.getZ()!=0));
    }
    @Test public void retreatBetweenAttackers() {
        var leg=EscapePlan.search(BlockPos.ZERO,List.of(enemy(2,0),enemy(-2,0)),new Vec3(0,0,1),p->true);
        assertTrue(leg.getZ()>0);
        assertEquals(0,leg.getX());
    }
}
