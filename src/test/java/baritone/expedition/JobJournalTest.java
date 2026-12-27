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

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import static org.junit.Assert.*;

public class JobJournalTest {
    @Rule public TemporaryFolder folder=new TemporaryFolder();

    @Test public void restoreOnlyInSameWorldAndRequireExplicitResume() throws Exception {
        var home=folder.newFolder().toPath();
        String task="mine stone 64 grass_block 128 oak_log 48";
        var live=new JobJournal(home);
        live.set(task);
        assertTrue(live.running("mine"));
        assertNull(new JobJournal(folder.newFolder().toPath()).pending());
        var restored=new JobJournal(home);
        assertEquals(task,restored.pending());
        assertFalse(restored.running("mine"));
        restored.set(task);
        assertTrue(restored.running("mine"));
        restored.set(null);
        assertNull(new JobJournal(home).pending());
    }

    @Test public void rejectCommandsOutsideTheAllowlist() throws Exception {
        var home=folder.newFolder().toPath();
        for (String line:new String[]{"push 1 2 3", "goto 0 64 1\n#cancel", "mine "+"a".repeat(4096), "farm;cancel"}) {
            Files.writeString(home.resolve("moderntone-job.txt"),line);
            assertNull(new JobJournal(home).pending());
        }
    }
}
