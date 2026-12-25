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

import baritone.api.pathing.movement.IMovement;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.LinkedHashMap;

/** Main-thread, per-world memory. A search only receives a copy of the active costs. */
public final class StepMemory {
    private record Edge(long from, long to) {}
    private record Failure(long until, double cost) {}

    private final LinkedHashMap<Edge, Failure> failures = new LinkedHashMap<>();
    private long tick;

    public void advance() {
        tick++;
        while (!failures.isEmpty() && failures.firstEntry().getValue().until <= tick) {
            failures.pollFirstEntry();
        }
    }

    public void remember(IMovement move, boolean manual) {
        remember(move.getSrc().asLong(), move.getDest().asLong(), manual);
    }

    void remember(long from, long to, boolean manual) {
        Edge edge = new Edge(from, to);
        Failure previous = failures.remove(edge);
        double cost = manual ? 96 : previous == null ? 12 : Math.min(96, previous.cost * 2);
        failures.put(edge, new Failure(tick + 600, cost));
        if (failures.size() > 64) failures.pollFirstEntry();
    }

    public void passed(IMovement move) {
        if (!failures.isEmpty()) passed(move.getSrc().asLong(), move.getDest().asLong());
    }

    void passed(long from, long to) {
        failures.remove(new Edge(from, to));
    }

    public int size() {
        return failures.size();
    }

    public void clear() {
        failures.clear();
    }

    public Snapshot snapshot() {
        Snapshot copy = new Snapshot();
        failures.forEach((edge, failure) -> copy.bySource
                .computeIfAbsent(edge.from, ignored -> new Long2DoubleOpenHashMap())
                .put(edge.to, failure.cost));
        return copy;
    }

    public static final class Snapshot {
        private final Long2ObjectOpenHashMap<Long2DoubleOpenHashMap> bySource = new Long2ObjectOpenHashMap<>();

        public boolean isEmpty() {
            return bySource.isEmpty();
        }

        public double penalty(long from, long to) {
            var exits = bySource.get(from);
            return exits == null ? 0 : exits.get(to);
        }
    }
}
