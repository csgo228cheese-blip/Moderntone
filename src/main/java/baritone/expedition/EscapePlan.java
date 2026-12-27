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

import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Predicate;

/** Evaluate escape corridors, including the squares beyond the first turn. */
final class EscapePlan {
    private record State(BlockPos at,BlockPos waypoint,double cost,int dx,int dz) {}
    private static final int HORIZON=8;
    private static final int[][] MOVES={{1,0},{-1,0},{0,1},{0,-1},{1,1},{-1,-1},{-1,1},{1,-1}};

    static BlockPos choose(IPlayerContext ctx,List<Threats.Contact> enemies,Vec3 heading) {
        var world=ctx.world();
        return search(ctx.playerFeet(),enemies,heading,p->world.hasChunkAt(p)
                && world.getWorldBorder().isWithinBounds(p) && world.isEmptyBlock(p) && world.isEmptyBlock(p.above())
                && world.getBlockState(p.below()).isCollisionShapeFullBlock(world,p.below())
                && MovementHelper.canWalkOn(ctx,p.below()) && !MovementHelper.avoidWalkingInto(world.getBlockState(p.below())));
    }

    static BlockPos search(BlockPos start,List<Threats.Contact> enemies,Vec3 heading,Predicate<BlockPos> walkable) {
        Vec3 origin=Vec3.atBottomCenterOf(start);
        double initial=DangerModel.risk(enemies,origin);
        var open=new HashMap<BlockPos,Boolean>();
        var layer=new LinkedHashMap<BlockPos,State>();
        layer.put(start,new State(start,null,0,0,0));
        double best=Double.NEGATIVE_INFINITY;
        BlockPos waypoint=null;
        var risk=new HashMap<BlockPos,Double>();
        for (int depth=1;depth<=HORIZON && !layer.isEmpty();depth++) {
            var next=new LinkedHashMap<BlockPos,State>();
            for (var state:layer.values()) for (var move:MOVES) {
                int dx=move[0],dz=move[1];
                BlockPos pos=state.at.offset(dx,0,dz);
                if (pos.equals(start) || !open.computeIfAbsent(pos,walkable::test)) continue;
                boolean diagonal=dx*dz!=0;
                if (diagonal && (!open.computeIfAbsent(state.at.offset(dx,0,0),walkable::test)
                        || !open.computeIfAbsent(state.at.offset(0,0,dz),walkable::test))) continue;
                double danger=risk.computeIfAbsent(pos,p->{
                    Vec3 v=Vec3.atBottomCenterOf(p);
                    for (var enemy:enemies) {
                        // A distant clear endpoint is no use if getting there crosses melee range.
                        if (enemy.distance(v)<Math.min(3.4,enemy.distance(origin)-0.1)) return Double.POSITIVE_INFINITY;
                    }
                    return DangerModel.risk(enemies,v);
                });
                if (!Double.isFinite(danger)) continue;
                boolean turn=depth>1 && (state.dx!=dx || state.dz!=dz);
                double cost=state.cost+(diagonal ? 1.414 : 1)*(0.25+danger)+(turn?0.45:0);
                var old=next.get(pos);
                if (old!=null && old.cost<=cost) continue;
                // Commit only the first straight leg. Subsequent legs are re-evaluated as enemies move.
                BlockPos leg=depth==1 || (!turn && depth<=4 && state.at.equals(state.waypoint)) ? pos : state.waypoint;
                next.put(pos,new State(pos,leg,cost,dx,dz));
                if (depth<3 || danger>initial) continue;
                Vec3 end=Vec3.atBottomCenterOf(pos);
                double clearance=12;
                for (var c:enemies) clearance=Math.min(clearance,c.distance(end));
                double progress=heading.dot(end.subtract(origin));
                double score=2*Math.min(8,clearance)+1.2*progress-cost-4*danger;
                if (score>best) { best=score; waypoint=leg; }
            }
            layer=next;
        }
        return waypoint;
    }
}
