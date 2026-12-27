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

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Each search label includes the side from which the pusher arrives. */
final class PushRoute {
    interface Space {
        boolean clear(Vec3 at, boolean actor);
    }
    private record State(BlockPos pos, int direction) {}
    private record Node(State state, Node parent, double cost, double rank) {}
    private static final int[] X = {1,0,-1,0,1,-1,-1,1}, Z = {0,1,0,-1,1,1,-1,-1};
    private static Vec3 unit(int i) { return new Vec3(X[i],0,Z[i]).normalize(); }

    static boolean sweep(Space space, Vec3 a, Vec3 b, boolean actor) {
        int steps = Math.max(1, (int)Math.ceil(a.distanceTo(b) * 5));
        for (int i = 1; i <= steps; i++) if (!space.clear(a.lerp(b, i/(double)steps), actor)) return false;
        return true;
    }

    // A collision impulse can carry a body past a turn. Prefer a lane with space
    // to correct on both sides, while retaining narrow passages as a fallback.
    static boolean hasMargin(Space space, Vec3 from, Vec3 to) {
        Vec3 unit = to.subtract(from).normalize();
        Vec3 offset = new Vec3(-unit.z,0,unit.x).scale(0.28);
        return sweep(space,from.add(offset),to.add(offset),false)
                && sweep(space,from.subtract(offset),to.subtract(offset),false);
    }

    // Check both ways around a stationary target without crossing its hitbox.
    static List<Vec3> around(Space space, Vec3 center, Vec3 start, Vec3 behind, double radius) {
        double r = radius + 0.31;
        Vec3 delta = start.subtract(center).multiply(1,0,1);
        if (delta.horizontalDistance() < 0.01) return null;
        Vec3 radial = delta.normalize();
        Vec3 entry = center.add(radial.scale(r));
        if (!sweep(space,start,entry,true)) return null;
        double angle = Math.atan2(radial.x * behind.z - radial.z * behind.x, radial.dot(behind));
        for (double turn : new double[]{angle, angle - Math.copySign(Math.PI * 2, angle)}) {
            var points = new ArrayList<Vec3>();
            if (delta.length() < radius || Math.abs(angle) > 0.55) points.add(entry);
            int steps = Math.max(1,(int)Math.ceil(Math.abs(turn) / (Math.PI / 6)));
            Vec3 prev = entry;
            for (int j=1; j<=steps; j++) {
                Vec3 next = center.add(radial.yRot((float)(-turn*j/steps)).scale(r));
                if (!sweep(space,prev,next,true)) break;
                points.add(next);
                prev = next;
                if (j == steps) return points;
            }
        }
        return null;
    }

    static List<Vec3> find(Space space, Vec3 actor, Vec3 start, Vec3 goal, double radius) {
        if (!space.clear(goal,false) || Math.abs(start.y-goal.y) > 0.1) return List.of();
        Vec3 dir = goal.subtract(start).normalize();
        if (sweep(space,start,goal,false) && hasMargin(space,start,goal) && sweep(space,start.subtract(dir.scale(radius+0.31)),goal.subtract(dir.scale(radius)),true)
                && around(space,start,actor,dir.scale(-1),radius)!=null) return List.of(goal);
        var queue = new PriorityQueue<Node>(Comparator.comparingDouble(Node::rank));
        var seen = new HashMap<State,Double>();
        var initial = new State(BlockPos.containing(start),-1);
        queue.add(new Node(initial,null,0,0));
        var dest = BlockPos.containing(goal);
        int budget = 2400;
        while (!queue.isEmpty() && budget-- > 0) {
            var node = queue.poll();
            var key = node.state;
            if (node.cost > seen.getOrDefault(key,Double.POSITIVE_INFINITY)) continue;
            if (dest.equals(key.pos)) {
                var path = new ArrayDeque<Vec3>();
                int last = -1;
                for (Node n=node; n.parent!=null; n=n.parent) {
                    if (last!=n.state.direction) path.addFirst(Vec3.atBottomCenterOf(n.state.pos));
                    last=n.state.direction;
                }
                return List.copyOf(path);
            }
            Vec3 here = node.parent==null ? start : Vec3.atBottomCenterOf(key.pos);
            for (int i=0; i<8; i++) {
                var next = new State(key.pos.offset(X[i],0,Z[i]),i);
                if (next.pos.equals(initial.pos)) continue;
                boolean turn = key.direction != i;
                double cost = node.cost + (i<4 ? 1 : Math.sqrt(2)) + (turn ? 2.7 : 0);
                if (cost >= seen.getOrDefault(next,Double.POSITIVE_INFINITY)) continue;
                Vec3 to = Vec3.atBottomCenterOf(next.pos);
                Vec3 line = to.subtract(here).normalize();
                if (!sweep(space,here,to,false) || !sweep(space,here.subtract(line.scale(radius+0.31)),to.subtract(line.scale(radius)),true)) continue;
                if (!hasMargin(space,here,to)) cost += 2.5;
                if (cost >= seen.getOrDefault(next,Double.POSITIVE_INFINITY)) continue;
                if (turn) {
                    Vec3 from = node.parent==null ? actor : here.subtract(unit(key.direction).scale(radius));
                    if (around(space,here,from,line.scale(-1),radius)==null) continue;
                }
                seen.put(next,cost);
                queue.add(new Node(next,node,cost,cost+to.distanceTo(goal)));
            }
        }
        return List.of();
    }
}
