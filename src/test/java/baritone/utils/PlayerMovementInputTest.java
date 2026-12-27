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

package baritone.utils;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class PlayerMovementInputTest {
    @Test public void keyboardDirectionForEveryKeyCombination() {
        for (int bits=0;bits<16;bits++) {
            boolean up=(bits&1)!=0, down=(bits&2)!=0, left=(bits&4)!=0, right=(bits&8)!=0;
            var direction=PlayerMovementInput.direction(up,down,left,right);
            double x=Boolean.compare(left,right), y=Boolean.compare(up,down);
            double scale=Math.max(1, Math.hypot(x,y));
            assertEquals(x/scale,direction.x,1e-6);
            assertEquals(y/scale,direction.y,1e-6);
        }
    }
}
