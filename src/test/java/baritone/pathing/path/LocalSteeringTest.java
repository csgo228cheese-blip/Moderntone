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
import org.junit.Test;
import static org.junit.Assert.*;

public class LocalSteeringTest {
    private final MotionForecast.Ground floor = new MotionForecast.Ground(0.546,0.098,1,Vec3.ZERO);

    @Test public void reachBehindSideAndDiagonalWithoutTurning() {
        for (int yaw=-180;yaw<=180;yaw+=15) for(int i=-4;i<4;i++) {
            Vec3 delta=LocalSteering.axis(yaw+i*45).scale(0.7);
            var step=LocalSteering.choose(delta,Vec3.ZERO,yaw,floor,v->true);
            assertTrue(step.stop().distanceTo(delta)<0.12);
            assertEquals(0,step.turn(),0.001);
            var contact=LocalSteering.contact(delta,yaw,true,true);
            assertEquals(step.forward(),contact.forward());
            assertEquals(step.left(),contact.left());
        }
    }
    @Test public void coastingAndCountersteeringAreDifferentDecisions() {
        var speed=new Vec3(0,0,0.15);
        var coast=LocalSteering.choose(new Vec3(0,0,0.33),speed,0,floor,v->true);
        assertEquals(0,coast.ticks());
        var stop=LocalSteering.choose(Vec3.ZERO,speed,0,floor,v->true);
        assertEquals(-1,stop.forward());
        assertTrue(stop.stop().length()<0.12);
    }
    @Test public void noActionTowardsAnUnsafeEdge() {
        var stay=LocalSteering.choose(new Vec3(0.6,0,0),Vec3.ZERO,0,floor,v->v.x<=0);
        assertEquals(0,stay.ticks());
    }
}
