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

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class IncidentHistoryTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();

    @Test public void boundedHistoryIncludesHitsAndSurvivesRestart() throws Exception {
        var dir=tmp.getRoot().toPath();
        var incident=new IncidentHistory(dir);
        assertFalse(incident.due(1,false,20));
        for (int i=2;i<=500;i++) if (incident.due(i,true,20)) incident.record(i,20,"mine");
        assertTrue(incident.due(501,false,7));
        incident.record(501,7,"retreat");
        incident.death(504,"test\nmessage");
        var lines=Files.readAllLines(dir.resolve("moderntone-last-death.txt"));
        assertEquals(42,lines.size());
        assertTrue(lines.get(1).startsWith("-394t"));
        assertTrue(lines.getLast().contains("13.0"));
        assertEquals(lines.getFirst(),new IncidentHistory(dir).summary());
        assertTrue(lines.getFirst().contains("test message"));
        incident.death(505,"duplicate");
        assertEquals(lines.getFirst(),incident.summary());
    }
    @Test public void noUnrelatedDeath() throws Exception {
        var incident=new IncidentHistory(tmp.getRoot().toPath());
        assertTrue(incident.due(2,true,20));
        incident.record(2,20,"task");
        incident.death(63,"ignore");
        assertEquals(0,tmp.getRoot().list().length);
    }
}
