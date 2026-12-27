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

import static org.junit.Assert.*;
import org.junit.Test;

public class ToolSetPolicyTest {
    @Test public void conserveScarceFortuneOnOrdinaryRock() {
        double normal=ToolSet.rank(0.5,0,false,false,false,1500,true);
        assertTrue(ToolSet.rank(0.1,3,false,false,true,4,true)>normal);
        assertTrue(ToolSet.rank(0.9,3,false,false,false,4,true)<normal);
        assertTrue(ToolSet.rank(0.9,3,false,false,true,4,false)<normal);
        assertTrue(ToolSet.rank(0.1,0,true,true,false,10,true)>ToolSet.rank(0.5,3,false,true,true,4,true));
    }
}
