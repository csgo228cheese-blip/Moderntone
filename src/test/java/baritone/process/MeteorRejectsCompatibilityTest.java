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

import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.pathing.movement.CalculationContext;
import net.minecraft.core.BlockPos;
import org.junit.Test;

import java.lang.reflect.Modifier;
import java.util.List;

import static org.junit.Assert.*;

public class MeteorRejectsCompatibilityTest {

    @Test
    public void oreSimTargetsMatchTheReleaseDescriptors() throws ReflectiveOperationException {
        Class<MineProcess> type = MineProcess.class;
        var ores = type.getDeclaredField("a");
        assertEquals(List.class, ores.getType());
        assertFalse(Modifier.isStatic(ores.getModifiers()));
        var rescan = type.getDeclaredMethod("a", List.class, CalculationContext.class);
        assertEquals(void.class, rescan.getReturnType());
        assertFalse(Modifier.isStatic(rescan.getModifiers()));
        var prune = type.getDeclaredMethod("a", CalculationContext.class, BlockOptionalMetaLookup.class,
                List.class, BlockPos.class);
        assertEquals(boolean.class, prune.getReturnType());
        assertTrue(Modifier.isStatic(prune.getModifiers()));
    }
}
