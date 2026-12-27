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

import java.nio.file.Files;
import net.minecraft.world.phys.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class DangerModelTest {
    @Test public void projectileTimeGravityAndOcclusion() {
        var body=new AABB(-0.3,0,-0.3,0.3,1.8,0.3);
        var arrow=new Vec3(0,2.4,10);
        var velocity=new Vec3(0,0,-1.2);
        assertEquals(9,DangerModel.impact(arrow,velocity,body,Vec3.ZERO,(a,b)->false));
        assertEquals(Integer.MAX_VALUE,DangerModel.impact(arrow,velocity,body,Vec3.ZERO,(a,b)->b.z<4));
        assertEquals(Integer.MAX_VALUE,DangerModel.impact(arrow,velocity,body,new Vec3(0.25,0,0),(a,b)->false));
    }
    @Test public void protectionCoverAndDistanceReduceBlast() {
        double raw=DangerModel.blast(3,3,1,0,0);
        assertEquals(16.75,raw,0.001);
        assertTrue(DangerModel.blast(3,3,1,18,8)<raw);
        assertTrue(DangerModel.blast(3,3,0.2,0,0)<raw);
        assertTrue(DangerModel.blast(3,6,1,0,0)>raw);
        assertEquals(0,DangerModel.blast(7,3,1,0,0),0);
    }
    @Test public void persistenceIsScopedAndDoesNotExecuteText() throws Exception {
        var dir=Files.createTempDirectory("job-journal");
        var journal=new JobJournal(dir);
        journal.set("mine stone 64 oak_log 48");
        assertEquals(journal.pending(),new JobJournal(dir).pending());
        assertNull(new JobJournal(dir.resolve("other")).pending());
        assertFalse(JobJournal.valid("push 0 0 1"));
        assertFalse(JobJournal.valid("mine stone\nstop"));
        assertFalse(JobJournal.valid("set allowBreak true"));
        journal.set(null);
        assertNull(new JobJournal(dir).pending());
        Files.delete(dir);
    }
}
