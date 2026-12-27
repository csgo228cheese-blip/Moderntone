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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayDeque;

/** Sample the last 20 seconds of an active job. No chat or raw packets are stored. */
final class IncidentHistory {
    private record Sample(int tick,String details) {}
    private final ArrayDeque<Sample> history=new ArrayDeque<>();
    private final Path file;
    private int activeUntil=-1;
    private float hp;
    private String report;

    IncidentHistory(Path directory) {
        file=directory==null ? null : directory.resolve("moderntone-last-death.txt");
    }

    boolean due(int tick,boolean active,float health) {
        if (active) activeUntil=tick+60;
        if (tick>activeUntil) {
            history.clear();
            hp=0;
            return false;
        }
        return health<hp || tick%10==0 || history.isEmpty();
    }

    void record(int tick,float health,String state) {
        while (!history.isEmpty() && (history.size()>=100 || tick-history.getFirst().tick>400)) history.removeFirst();
        String delta=health<hp ? " потеря="+(hp-health) : "";
        history.add(new Sample(tick,"HP="+health+delta+" "+state));
        hp=health;
    }

    void death(int tick,String message) throws IOException {
        if (tick>activeUntil || history.isEmpty()) return;
        String clean=message.replaceAll("[\\p{Cntrl}§]"," ").strip();
        report=Instant.now()+" "+clean.substring(0,Math.min(256,clean.length()))+" | "+history.getLast().details;
        var lines=new java.util.ArrayList<String>();
        lines.add(report);
        for (var sample:history) if (tick-sample.tick<=400) lines.add((sample.tick-tick)+"t "+sample.details);
        history.clear();
        activeUntil=-1;
        hp=0;
        if (file==null) return;
        Files.createDirectories(file.getParent());
        Path pending=Files.createTempFile(file.getParent(),"incident-",".tmp");
        try {
            Files.write(pending,lines);
            Files.move(pending,file,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(pending); }
    }

    String summary() {
        if (report==null && file!=null && Files.isRegularFile(file)) {
            try (var reader=Files.newBufferedReader(file)) { report=reader.readLine(); }
            catch (IOException ex) { return "Ошибка чтения истории смерти."; }
        }
        return report==null ? "Смертей во время задания пока не записано." : report;
    }
}
