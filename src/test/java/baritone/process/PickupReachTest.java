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

import net.minecraft.world.phys.AABB;
import org.junit.Test;
import static org.junit.Assert.*;

public class PickupReachTest {
    @Test public void jumpRequiresVerticalGainAndHorizontalOverlap() {
        var body=new AABB(-0.3,0,-0.3,0.3,1.8,0.3);
        var shelf=new AABB(0.875,3,-0.125,1.125,3.25,0.125);
        assertTrue(DropCollector.jumpIntersects(body,shelf,1.24));
        assertFalse(DropCollector.jumpIntersects(body,shelf.move(0,0.6,0),1.24));
        assertFalse(DropCollector.jumpIntersects(body,shelf.move(0.5,0,0),1.24));
        assertFalse(DropCollector.jumpIntersects(body,shelf.move(0,-2,0),1.24));
        assertFalse(DropCollector.jumpIntersects(body,shelf.move(0,-5,0),1.24));
    }
}
