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
    public enum Cause { COLLISION, TIMEOUT, UNLOADED, BLOCKED, MANUAL }
    private record Failure(long until, double cost, int attempts, Cause cause) {}
    private String reason="Нет ошибок перехода";
    public String reason() { return reason; }
    public boolean blocked(IMovement move) {
        var f=failures.get(new Edge(move.getSrc().asLong(),move.getDest().asLong()));
        return f!=null && f.attempts>=3;
    }
    public void remember(IMovement move, Cause cause) {
        remember(move.getSrc().asLong(),move.getDest().asLong(),cause);
    }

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
        remember(from,to,manual ? Cause.MANUAL : Cause.BLOCKED);
    }
    void remember(long from, long to, Cause cause) {
        boolean manual = cause==Cause.MANUAL;
        Edge edge = new Edge(from, to);
        Failure previous = failures.remove(edge);
        double cost = manual ? 96 : previous == null ? 12 : Math.min(96, previous.cost * 2);
        int attempts=previous==null ? 1 : previous.attempts+1;
        if (attempts>=3) cost=96;
        reason=cause+" → "+net.minecraft.core.BlockPos.of(to).toShortString()+", попыток "+attempts+", штраф "+cost;
        failures.put(edge,new Failure(tick+600,cost,attempts,cause));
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
        reason="Нет ошибок перехода";
    }

    public Snapshot snapshot() {
        Snapshot copy = new Snapshot();
        failures.forEach((edge, failure) -> copy.bySource
                .computeIfAbsent(edge.from, ignored -> new Long2DoubleOpenHashMap())
                .put(edge.to, failure.attempts >= 3 && failure.until-tick>400
                        ? Double.POSITIVE_INFINITY : failure.cost));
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
