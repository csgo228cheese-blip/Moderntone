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
import net.minecraft.world.phys.Vec3;

public class MotionForecastTest {
    @Test public void iceExtendsBrakingAndFlowIsCountered() {
        assertTrue(MotionForecast.coast(0.14,0.89)>3*MotionForecast.coast(0.14,0.546));
        var water=new MotionForecast.Ground(0.8,0.02,1,new Vec3(0.01,0,0));
        Vec3 dir=MotionForecast.compensateFlow(water,new Vec3(0,0,1));
        assertTrue(dir.x<0 && dir.z>0.8);
    }
}
