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
import java.nio.file.*;
import java.util.Set;

/** One explicit, resumable job for this world and dimension. Never execute arbitrary saved commands. */
final class JobJournal {
    private static final Set<String> TYPES=Set.of("goto","mine","lumber","farm","escape");
    private final Path file;
    private String job;
    private boolean active;

    JobJournal(Path directory) throws IOException {
        file=directory==null ? null : directory.resolve("moderntone-job.txt");
        if (file!=null && Files.isRegularFile(file) && Files.size(file)<=4096) {
            String saved=Files.readString(file).strip();
            if (valid(saved)) job=saved;
        }
    }
    static boolean valid(String line) {
        if (line==null || line.length()>1024 || line.isBlank()) return false;
        String name=line.split(" ",2)[0];
        return TYPES.contains(name) && line.matches("[a-zA-Z0-9_: .+,=\\[\\]-]+");
    }
    String pending() { return job; }
    void set(String line) throws IOException {
        if (line!=null && !valid(line)) throw new IOException("Не удалось сохранить параметры задачи");
        active=line!=null;
        if (java.util.Objects.equals(job,line)) return;
        if (file!=null) {
            if (line==null) Files.deleteIfExists(file);
            else {
                Files.createDirectories(file.getParent());
                var tmp=Files.createTempFile(file.getParent(),"job-",".tmp");
                try {
                    Files.writeString(tmp,line);
                    try { Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
                    catch (AtomicMoveNotSupportedException ex) { Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING); }
                } finally { Files.deleteIfExists(tmp); }
            }
        }
        job=line;
    }
    boolean running(String type) { return active && job!=null && (job.equals(type)||job.startsWith(type+" ")); }
}
