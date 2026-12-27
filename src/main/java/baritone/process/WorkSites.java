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

import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.ToolSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Compare nearby exposed clusters by expected output per tick, including travel and the way back. */
final class WorkSites {
    record Site(BlockPos feet,int count,double rate,List<BlockPos> wayBack) {}
    private static final net.minecraft.core.Direction[] SIDES = {
        net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH,
        net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.EAST
    };

    // Round-robin representatives prevent a large nearby deposit from consuming
    // the entire stance budget before a separate exposed cluster is considered.
    static List<BlockPos> representatives(List<BlockPos> targets) {
        var unseen=new LinkedHashSet<>(targets.subList(0,Math.min(64,targets.size())));
        var groups=new ArrayList<ArrayDeque<BlockPos>>();
        var open=new ArrayDeque<BlockPos>();
        while (!unseen.isEmpty()) {
            var group=new ArrayDeque<BlockPos>();
            open.add(unseen.removeFirst());
            while (!open.isEmpty()) {
                var at=open.remove();
                group.add(at);
                for (var d:net.minecraft.core.Direction.values()) {
                    var neighbor=at.relative(d);
                    if (unseen.remove(neighbor)) open.add(neighbor);
                }
            }
            groups.add(group);
        }
        List<BlockPos> samples=new ArrayList<>();
        while (!groups.isEmpty()) {
            for (var group:groups) {
                samples.add(group.remove());
                if (samples.size()==12) return samples;
            }
            groups.removeIf(Deque::isEmpty);
        }
        return samples;
    }

    // Reversible walking edges only. Never assume we can dig or pillar on the way out.
    static Map<BlockPos,BlockPos> approaches(BlockPos start,java.util.function.Predicate<BlockPos> stand,
                                             java.util.function.Predicate<BlockPos> headroom) {
        var parent=new HashMap<BlockPos,BlockPos>();
        var todo=new ArrayDeque<BlockPos>();
        todo.add(start);
        parent.put(start,start);
        while (!todo.isEmpty() && parent.size()<384) {
            var at=todo.remove();
            for (var side:SIDES) {
                BlockPos p=at.relative(side);
                if (parent.containsKey(p)) continue;
                if (!stand.test(p)) {
                    if (headroom.test(at.above(2)) && stand.test(p.above())) p=p.above();
                    else if (headroom.test(p.above()) && stand.test(p.below())) p=p.below();
                    else continue;
                }
                if (parent.putIfAbsent(p,at)==null) todo.add(p);
            }
        }
        return parent;
    }

    boolean reserved(BlockPos p) {
        return last!=null && last.wayBack.contains(p.above());
    }
    private Site last;
    private int next;
    private final Map<BlockPos,Integer> rejected=new HashMap<>();
    void reset() { last=null; next=0; rejected.clear(); }
    boolean failed(int tick) {
        if (last == null) return false;
        rejected.put(last.feet,tick+160);
        last=null;
        next=0;
        return true;
    }
    static double rate(int count,double work,double approach,double returnCost,int depth) {
        return 1200.0*count/Math.max(1,work+approach+returnCost+8*depth*depth+4);
    }
    Site choose(IPlayerContext ctx,List<BlockPos> targets,int tick) {
        if (tick<next) return last;
        next=tick+15;
        last=null;
        rejected.values().removeIf(expiry -> expiry<tick);
        if (targets.size()<3) return null;
        var start=ctx.playerFeet();
        var world=ctx.world();
        var tools=new ToolSet(ctx.player());
        var seen=new HashSet<BlockPos>();
        int attempts=0;
        Map<BlockPos,BlockPos> paths=null;
        var canStand=new HashMap<BlockPos,Boolean>();
        for (var target:representatives(targets)) {
            if (target.distSqr(start)>24*24 || !world.hasChunkAt(target)) continue;
            for (var face:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var at=target.relative(face,2);
                if (!seen.add(at) || rejected.containsKey(at) || at.equals(start) || !world.hasChunkAt(at)
                        || !world.isEmptyBlock(at) || !world.isEmptyBlock(at.above())
                        || !MovementHelper.canWalkOn(ctx,at.below()) || MovementHelper.avoidWalkingInto(world.getBlockState(at.below()))) continue;
                if (paths==null) paths=approaches(start, p -> canStand.computeIfAbsent(p, k ->
                        world.hasChunkAt(k) && world.getWorldBorder().isWithinBounds(k)
                        && world.isEmptyBlock(k) && world.isEmptyBlock(k.above())
                        && world.getBlockState(k.below()).isCollisionShapeFullBlock(world,k.below())
                        && MovementHelper.canWalkOn(ctx,k.below())
                        && !MovementHelper.avoidWalkingInto(world.getBlockState(k.below()))),
                        p -> world.hasChunkAt(p) && world.isEmptyBlock(p));
                if (!paths.containsKey(at)) continue;
                var back=new ArrayList<BlockPos>();
                int up=0,down=0;
                for (var p=at;!p.equals(start);p=paths.get(p)) {
                    back.add(p);
                    int diff=p.getY()-paths.get(p).getY();
                    if (diff>0) up++;
                    if (diff<0) down++;
                }
                back.add(start);
                Vec3 eye=Vec3.atBottomCenterOf(at).add(0,1.62,0);
                int count=0;
                double work=0;
                for (var p:targets.subList(0,Math.min(32,targets.size()))) {
                    if (p.getY()<at.getY() || back.contains(p.above()) || !world.hasChunkAt(p)
                            || p.distToCenterSqr(eye)>Math.pow(ctx.playerController().getBlockReachDistance(),2)) continue;
                    var hit=world.clip(new ClipContext(eye,Vec3.atCenterOf(p),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,ctx.player()));
                    if (!hit.getBlockPos().equals(p) || world.isEmptyBlock(p)) continue;
                    double speed=tools.getStrVsBlock(world.getBlockState(p));
                    if (!(speed>0)) continue;
                    count++;
                    work+=Math.ceil(1/speed)+3;
                }
                double travel=4.5*(back.size()-1);
                double rate=rate(count,work,travel+5*up,travel+5*down,Math.max(0,start.y-at.getY()));
                if (count>=2 && (last==null || rate>last.rate)) last=new Site(at,count,rate,List.copyOf(back));
                if (++attempts>=10) return last;
            }
        }
        return last;
    }
}
