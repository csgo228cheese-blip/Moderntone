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

import baritone.api.utils.BetterBlockPos;
import baritone.utils.pathing.Favoring;
import net.minecraft.core.BlockPos;

import java.io.*;
import java.nio.file.*;
import java.util.LinkedHashMap;

/** Bounded, per-dimension journal. Reads happen on world entry, never in the A* loop. */
public final class TerrainMemory {
    private static final long DAY = 86_400_000L;
    private final LinkedHashMap<Long, Long> roads = new LinkedHashMap<>();
    private final LinkedHashMap<Long, Long> danger = new LinkedHashMap<>();
    private final LinkedHashMap<String, Long> places = new LinkedHashMap<>();
    private final Path file;
    private boolean dirty;

    private TerrainMemory() { file = null; }

    public static TerrainMemory transientMemory() { return new TerrainMemory(); }

    public TerrainMemory(Path directory) throws IOException {
        file = directory == null ? null : directory.resolve("moderntone-v1.txt");
        if (file == null || !Files.exists(file)) return;
        try (BufferedReader in = Files.newBufferedReader(file)) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] parts = line.split(" ");
                if (parts.length != 3) continue;
                try {
                    long pos = Long.parseLong(parts[1]);
                    long time = Long.parseLong(parts[2]);
                    if (parts[0].equals("R")) put(roads, pos, time, 4096);
                    else if (parts[0].equals("D")) put(danger, pos, time, 128);
                    else if (parts[0].matches("p:[a-z0-9_-]{1,24}")) put(places, parts[0].substring(2), pos, 64);
                } catch (NumberFormatException ignored) {}
            }
        }
        prune(System.currentTimeMillis());
    }

    private static <K> void put(LinkedHashMap<K, Long> map, K key, long value, int capacity) {
        map.remove(key);
        map.put(key, value);
        if (map.size() > capacity) map.pollFirstEntry();
    }

    void prune(long now) {
        dirty |= roads.values().removeIf(t -> t > now || now - t > 14 * DAY);
        dirty |= danger.values().removeIf(t -> t > now || now - t > 30 * 60_000L);
    }

    public void road(long pos, long now) {
        put(roads, pos, now, 4096);
        dirty = true;
    }

    boolean dangerous(BlockPos pos) {
        for (long packed:danger.keySet()) if (pos.distSqr(BlockPos.of(packed))<=4) return true;
        return false;
    }

    public void danger(long pos, long now) {
        put(danger, pos, now, 128);
        dirty = true;
    }

    public void mark(String name, long pos) {
        if (!name.matches("[a-z0-9_-]{1,24}")) throw new IllegalArgumentException("Имя — 1–24 символа a–z, 0–9, _ или -");
        put(places, name, pos, 64);
        dirty = true;
    }

    public void forget(String name) {
        dirty |= places.remove(name) != null;
    }

    public Long place(String name) {
        return places.get(name);
    }

    public String summary() {
        return "Проверено точек " + roads.size() + ", опасных " + danger.size() + ", метки " + places.keySet();
    }

    public void clearTerrain() {
        roads.clear();
        danger.clear();
        dirty = true;
    }

    public void apply(Favoring costs) {
        for (long packed : roads.keySet()) {
            BlockPos p = BlockPos.of(packed);
            costs.prefer(BetterBlockPos.longHash(p.getX(), p.getY(), p.getZ()), 0.96);
        }
        for (long packed : danger.keySet()) {
            BlockPos center = BlockPos.of(packed);
            for (BlockPos p : BlockPos.withinManhattan(center, 2, 1, 2)) {
                if (p.distSqr(center) <= 4) costs.discourage(BetterBlockPos.longHash(p.getX(), p.getY(), p.getZ()), 2.5);
            }
        }
    }

    public void save() throws IOException {
        if (!dirty || file == null) return;
        Path temp = Files.createTempFile(file.getParent(), "moderntone-", ".tmp");
        try {
            try (BufferedWriter out = Files.newBufferedWriter(temp)) {
                for (var entry : roads.entrySet()) out.write("R " + entry.getKey() + " " + entry.getValue() + "\n");
                for (var entry : danger.entrySet()) out.write("D " + entry.getKey() + " " + entry.getValue() + "\n");
                for (var entry : places.entrySet()) out.write("p:" + entry.getKey() + " " + entry.getValue() + " 0\n");
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
