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

package baritone.pathing.path;

import baritone.Baritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.pathing.precompute.Ternary;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.BiPredicate;
import baritone.utils.pathing.StepMemory;

/** Visibility planner for contiguous stretches of ordinary ground. Every segment sweeps a full-width body. */
final class DirectWalk {
    private static final int HORIZON = 48;
    record Point(Vec3 pos, int index) {}
    private List<Point> plan = List.of();
    private int cursor, end = -1, until;
    private Vec3 destination, origin;
    private boolean flying, truncated;
    private final baritone.expedition.Expedition expedition;

    DirectWalk(baritone.expedition.Expedition expedition) {
        this.expedition=expedition;
    }
    private final SprintTravel jumps = new SprintTravel();

    void reset() {
        end = -1;
        cursor = 0;
        flying = false;
        plan = List.of();
        jumps.reset();
    }

    Vec3 destination() { return destination; }
    boolean finalLeg() { return cursor==plan.size()-1 && !truncated; }
    Vec3 steeringGoal(IPlayerContext ctx) {
        Vec3 pos = ctx.player().position();
        Vec3 start = cursor == 0 ? origin : plan.get(cursor-1).pos;
        Vec3 aim = pursuit(start, destination, pos);
        return aim == destination || clear(ctx, new Vec3(pos.x,start.y,pos.z), aim, null) ? aim : destination;
    }

    // Keep the lateral correction responsive even on a forty-block segment.
    static Vec3 pursuit(Vec3 start, Vec3 end, Vec3 pos) {
        Vec3 segment = end.subtract(start);
        double length = segment.length();
        if (length <= 4) return end;
        double along = Math.max(0, pos.subtract(start).dot(segment) / length);
        return along + 4 >= length ? end : start.add(segment.scale((along + 4) / length));
    }

    Vec3 lookAhead() {
        return plan.get(Math.min(cursor+1,plan.size()-1)).pos;
    }
    int until() { return until; }
    List<Vec3> preview() {
        if (plan.isEmpty()) return List.of();
        return plan.subList(cursor, plan.size()).stream().map(Point::pos).toList();
    }

    static List<Point> optimize(List<Point> points, BiPredicate<Vec3,Vec3> clear, double turnSize) {
        int last=points.size()-1;
        if (last<1) return List.of();
        if (clear.test(points.getFirst().pos,points.getLast().pos)) return List.of(points.getLast());
        double[] cost = new double[last+1];
        int[] next = new int[last+1];
        for (int i=last-1;i>=0;i--) {
            cost[i]=Double.POSITIVE_INFINITY;
            Vec3 a=points.get(i).pos;
            for (int j=last;j>i;j--) {
                Vec3 b=points.get(j).pos;
                double candidate=a.distanceTo(b)+cost[j]+(j==last ? 0 : 0.19);
                if (candidate+1e-6>=cost[i] || !clear.test(a,b)) continue;
                cost[i]=candidate;
                next[i]=j;
                if (j==last) break;
            }
        }
        if (!Double.isFinite(cost[0])) return List.of();
        var route = new ArrayList<Point>();
        for (int i=next[0]; i!=last; i=next[i]) {
            var corner=points.get(i);
            var a=route.isEmpty() ? points.getFirst().pos : route.getLast().pos;
            var b=corner.pos;
            var c=points.get(next[i]).pos;
            double radius=Math.min(turnSize,0.42*Math.min(a.distanceTo(b),b.distanceTo(c)));
            boolean rounded=false;
            // Cut only as much as the inside wall allows. Incoming and outgoing tangents need not match.
            for (;radius>0.16;radius*=0.60) {
                var enter=b.add(a.subtract(b).normalize().scale(radius));
                var exit=b.add(c.subtract(b).normalize().scale(radius*0.83));
                var bend=enter.lerp(b,0.5).lerp(b.lerp(exit,0.5),0.5);
                if (!clear.test(enter,bend) || !clear.test(bend,exit)) continue;
                route.add(new Point(enter,i>1 ? points.get(i-1).index : corner.index));
                route.add(new Point(bend,corner.index));
                route.add(new Point(exit,corner.index));
                rounded=true;
                break;
            }
            if (!rounded) route.add(corner);
        }
        route.add(points.getLast());
        return List.copyOf(route);
    }

    private void build(IPlayerContext ctx, IPath path, int from, StepMemory memory) {
        var points = new ArrayList<Point>();
        var start = ctx.player().position();
        int y = path.positions().get(from).y;
        origin = new Vec3(start.x,y,start.z);
        points.add(new Point(origin,from));
        for (int i=from;i<Math.min(from+HORIZON,path.movements().size());i++) {
            var step=path.movements().get(i);
            if (!(step instanceof MovementTraverse || step instanceof MovementDiagonal)
                    || step.getDest().y!=y || memory.blocked(step) || !safe(ctx,step.getDest())) break;
            points.add(new Point(Vec3.atBottomCenterOf(step.getDest()),i+1));
        }
        truncated=points.size()==HORIZON+1 && points.getLast().index<path.movements().size();
        if (points.size()<2) {
            if (plan.isEmpty()) reset();
            return;
        }
        var cells = new HashMap<BlockPos,Boolean>();
        double size = Baritone.settings().anticipateTurns.value
                ? java.util.concurrent.ThreadLocalRandom.current().nextDouble(1.05,1.55) : 0;
        plan=optimize(points,(a,b)->clear(ctx,a,b,cells),size);
        if (plan.size()==1 && points.size()>=24 && SprintTravel.available(ctx)) {
            plan=fastestLane(ctx,points.getFirst(),plan.getFirst(),cells);
        }
        until=points.getLast().index;
        cursor=0;
    }

    // Evaluate adjacent low passages in the same continuous space as the straight route.
    // Preserve both ends, price approach and exit, and require the full footprint to fit.
    private List<Point> fastestLane(IPlayerContext ctx,Point start,Point finish,Map<BlockPos,Boolean> cells) {
        Vec3 delta=finish.pos.subtract(start.pos);
        double length=delta.length();
        if (length<22) return plan;
        Vec3 forward=delta.normalize(), side=new Vec3(-forward.z,0,forward.x);
        double best=SprintTravel.travelTicks(length,0);
        var result=plan;
        for (int offset:new int[]{0,-1,1,-2,2,-3,3}) {
            double ramp=Math.max(4,Math.abs(offset)*3.0);
            Vec3 shift=side.scale(offset);
            Vec3 a=start.pos.add(forward.scale(ramp)).add(shift);
            Vec3 b=finish.pos.subtract(forward.scale(ramp)).add(shift);
            if (a.distanceTo(b)<12 || !covered(ctx,a,b)) continue;
            if (offset==0) return plan;
            double distance=a.distanceTo(start.pos)+a.distanceTo(b)+b.distanceTo(finish.pos);
            double ticks=SprintTravel.travelTicks(distance,a.distanceTo(b))+2.0+0.6*Math.abs(offset);
            if (ticks+1>=best || !clear(ctx,start.pos,a,cells) || !clear(ctx,a,b,cells) || !clear(ctx,b,finish.pos,cells)) continue;
            best=ticks;
            int entry=(int)Math.round((finish.index-start.index)*ramp/length);
            result=List.of(new Point(a,start.index+entry), new Point(b,finish.index-entry), finish);
        }
        return result;
    }

    private boolean covered(IPlayerContext ctx,Vec3 a,Vec3 b) {
        int samples=(int)Math.ceil(a.distanceTo(b)*2);
        for (int i=0;i<=samples;i++) {
            var pos=BlockPos.containing(a.lerp(b,i/(double)samples));
            if (!ctx.world().hasChunkAt(pos)
                    || !ctx.world().getBlockState(pos.above(2)).isCollisionShapeFullBlock(ctx.world(),pos.above(2))
                    || ctx.world().getBlockState(pos.below()).getBlock().getFriction()!=0.6f) return false;
        }
        return true;
    }

    int target(IPlayerContext ctx, IPath path, int from, StepMemory memory) {
        var player = ctx.player();
        if (player.onGround()) flying=false;
        if (!Baritone.settings().directWalking.value || !player.onGround() && !flying || player.horizontalCollision
                || player.isInWater() || player.onClimbable() || player.isUsingItem() || player.isShiftKeyDown()
                || !flying && Math.abs(player.getY() - path.positions().get(from).y) > 0.02) {
            reset();
            return -1;
        }
        if (plan.isEmpty() || from>=until || truncated && from+6>=until && !flying && cursor==plan.size()-1) {
            if (!flying) build(ctx,path,from,memory);
        }
        if (plan.isEmpty()) return -1;
        var actual = player.position();
        var pos = new Vec3(actual.x,path.positions().get(from).y,actual.z);
        while (cursor+1<plan.size()) {
            var point=plan.get(cursor);
            var next=plan.get(cursor+1);
            if (point.pos.distanceTo(pos)>0.54 || !clear(ctx,pos,next.pos,null)) break;
            cursor++;
        }
        destination=plan.get(cursor).pos;
        end=plan.get(cursor).index;
        if (end<=from || !clear(ctx,pos,destination,null)) {
            reset();
            return -1;
        }
        return end;
    }

    boolean arrived(IPlayerContext ctx, IPath path) {
        return cursor==plan.size()-1 && ctx.player().onGround() && ctx.playerFeet().equals(path.positions().get(end));
    }

    boolean jump(IPlayerContext ctx, boolean sprint) {
        if (jumps.launch(ctx,destination,sprint)) {
            flying=true;
            return true;
        }
        return false;
    }

    static int reached(IPath path, int from, int end, Vec3 player) {
        var goal = path.positions().get(end);
        while (from + 1 < end) {
            var p = path.positions().get(from + 1);
            if ((player.x - p.x - 0.5) * (goal.x - p.x) + (player.z - p.z - 0.5) * (goal.z - p.z) < 0) break;
            from++;
        }
        return from;
    }

    // Swept axis-aligned player box against each grid cell. No gaps between samples.
    static boolean crosses(double x, double z, double dx, double dz, double radius, int bx, int bz) {
        double low = 0, high = 1;
        if (dx == 0) {
            if (x < bx - radius || x > bx + 1 + radius) return false;
        } else {
            double a = (bx - radius - x) / dx, b = (bx + 1 + radius - x) / dx;
            low = Math.max(low, Math.min(a, b));
            high = Math.min(high, Math.max(a, b));
        }
        if (dz == 0) return low <= high && z >= bz - radius && z <= bz + 1 + radius;
        double a = (bz - radius - z) / dz, b = (bz + 1 + radius - z) / dz;
        return Math.max(low, Math.min(a, b)) <= Math.min(high, Math.max(a, b));
    }

    private boolean clear(IPlayerContext ctx, Vec3 p, Vec3 goal, Map<BlockPos,Boolean> cells) {
        double tx = goal.x, tz = goal.z;
        // The player can be teleported while this executor is still active.
        if (Math.abs(tx - p.x) > HORIZON + 2 || Math.abs(tz - p.z) > HORIZON + 2) return false;
        double r = ctx.player().getBbWidth() / 2 + 0.09;
        // Clip the segment to each expanded X slab before visiting Z cells. This
        // keeps the number of world reads linear even on a long diagonal.
        double dx = tx - p.x, dz = tz - p.z;
        for (int x = (int) Math.floor(Math.min(p.x, tx) - r); x <= Math.max(p.x, tx) + r; x++) {
            double a = dx == 0 ? 0 : (x - r - p.x) / dx;
            double b = dx == 0 ? 1 : (x + 1 + r - p.x) / dx;
            double near = p.z + dz * Math.max(0, Math.min(a, b));
            double far = p.z + dz * Math.min(1, Math.max(a, b));
            for (int z = (int) Math.floor(Math.min(near, far) - r); z <= Math.max(near, far) + r; z++) {
                if (!crosses(p.x,p.z,dx,dz,r,x,z)) continue;
                var foot=new BlockPos(x,(int)Math.floor(goal.y),z);
                if (!(cells==null ? traversable(ctx,foot) : cells.computeIfAbsent(foot,k->traversable(ctx,k)))) return false;
            }
        }
        return true;
    }

    private boolean traversable(IPlayerContext ctx,BlockPos pos) {
        return safe(ctx,pos) && !expedition.unsafeShortcut(pos);
    }

    static boolean safe(IPlayerContext ctx, BlockPos foot) {
        var world = ctx.world();
        if (!world.hasChunkAt(foot) || !world.getWorldBorder().isWithinBounds(foot)
                || !world.isEmptyBlock(foot) || !world.isEmptyBlock(foot.above())) return false;
        var floor = foot.below();
        var state = world.getBlockState(floor);
        return state.isCollisionShapeFullBlock(world, floor) && MovementHelper.canWalkOnBlockState(state) == Ternary.YES
                && !MovementHelper.avoidWalkingInto(state) && state.getBlock().getFriction() <= 0.65f;
    }
}
