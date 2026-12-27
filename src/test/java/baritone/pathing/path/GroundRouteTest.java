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

import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.BiPredicate;
import org.junit.Test;
import static org.junit.Assert.*;

public class GroundRouteTest {
    static final BiPredicate<Vec3,Vec3> S_CURVE=(a,b)->{
        for (int x=-7;x<=7;x++) {
            int z=x<0 ? 6 : 13;
            if (DirectWalk.crosses(a.x,a.z,b.x-a.x,b.z-a.z,0.39,x,z)) return false;
        }
        return true;
    };

    @Test public void pursuitCorrectsDriftWithoutOvershootingTheTurn() {
        Vec3 end = new Vec3(0,0,40);
        Vec3 aim = DirectWalk.pursuit(Vec3.ZERO,end,new Vec3(0.25,0,8));
        assertEquals(0,aim.x,1e-8);
        assertEquals(12,aim.z,1e-8);
        assertSame(end,DirectWalk.pursuit(Vec3.ZERO,end,new Vec3(0,0,39)));
        assertSame(end,DirectWalk.pursuit(end,end,end));
    }

    @Test public void onlyLongLowPassagesPayForTheirApproach() {
        double straight=SprintTravel.travelTicks(40,0);
        assertTrue(SprintTravel.travelTicks(40.3,32)+3<straight);
        assertTrue(SprintTravel.travelTicks(40.3,9)+3>straight);
        assertTrue(SprintTravel.travelTicks(52,40)>straight);
    }

    @Test public void plansBothBendsInAdvanceWithoutClippingWalls() {
        var cells=new ArrayList<DirectWalk.Point>();
        for (int z=0;z<=21;z++) {
            double x=z<6 ? 2.5 : z<8 ? 2.5 : z<12 ? 2.5-(z-7) : -1.5;
            if (z==0 || z==21) x=0.5;
            cells.add(new DirectWalk.Point(new Vec3(x,0,z+0.5),z));
        }
        for (double radius:new double[]{0,1.05,1.3,1.55}) {
            var points=DirectWalk.optimize(cells,S_CURVE,radius);
            assertTrue(points.size()>=3 && points.size()<cells.size());
            Vec3 prev=cells.getFirst().pos();
            double length=0;
            for(var p:points) {
                assertTrue(S_CURVE.test(prev,p.pos()));
                length+=prev.distanceTo(p.pos());
                prev=p.pos();
            }
            assertEquals(cells.getLast().pos(),prev);
            assertTrue(length<23.8);
        }
        assertEquals(List.of(cells.getLast()),DirectWalk.optimize(cells,(a,b)->true,1.3));
        assertTrue(DirectWalk.optimize(cells,(a,b)->false,1.3).isEmpty());
    }
}
