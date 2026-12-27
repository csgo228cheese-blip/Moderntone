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

package baritone.utils.pathing;

import org.junit.Test;
import static org.junit.Assert.*;

public class StepMemoryTest {
    private final StepMemory memory = new StepMemory();

    @Test
    public void penaltyIsDirectionalAndDoesNotMutateRunningSearch() {
        memory.remember(1, 2, false);
        var first = memory.snapshot();
        memory.remember(1, 2, false);
        assertEquals(12, first.penalty(1, 2), 0);
        assertEquals(0, first.penalty(2, 1), 0);
        assertEquals(0, first.penalty(3, 2), 0);
        assertEquals(24, memory.snapshot().penalty(1, 2), 0);
        memory.passed(1, 2);
        assertTrue(memory.snapshot().isEmpty());
    }

    @Test
    public void repeatedFailureRefreshesExpiryAndCapsPenalty() {
        memory.remember(1, 2, false);
        memory.remember(1, 3, true);
        assertEquals(96, memory.snapshot().penalty(1, 3), 0);
        memory.advance();
        for (int i = 0; i < 10; i++) memory.remember(1, 2, false);
        for (int i = 0; i < 599; i++) memory.advance();
        assertEquals(1, memory.size());
        assertEquals(96, memory.snapshot().penalty(1, 2), 0);
        memory.advance();
        assertEquals(0, memory.size());
    }

    @Test
    public void repeatedCollisionsCloseOnlyTheFailedDirectionForTenSeconds() {
        for (int i=0;i<3;i++) memory.remember(4, 5, StepMemory.Cause.COLLISION);
        var frozen = memory.snapshot();
        assertTrue(Double.isInfinite(frozen.penalty(4,5)));
        assertEquals(0,frozen.penalty(5,4),0);
        for (int i=0;i<200;i++) memory.advance();
        assertEquals(96,memory.snapshot().penalty(4,5),0);
        assertTrue(Double.isInfinite(frozen.penalty(4,5)));
    }

    @Test
    public void boundedAndResettable() {
        for (int i = 0; i < 70; i++) memory.remember(i, i + 1, false);
        assertEquals(64, memory.size());
        assertEquals(0, memory.snapshot().penalty(0, 1), 0);
        memory.clear();
        assertEquals(0, memory.size());
    }
}
