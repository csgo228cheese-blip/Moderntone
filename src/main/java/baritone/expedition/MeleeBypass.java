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

import baritone.api.pathing.goals.Goal;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Preserve a direction of progress while opening a gap. A pursuer behind the route is not a roadblock. */
final class MeleeBypass {
    static Vec3 direction(Goal goal, BlockPos at) {
        if (goal==null) return Vec3.ZERO;
        double x=goal.heuristic(at.offset(-2,0,0))-goal.heuristic(at.offset(2,0,0));
        double z=goal.heuristic(at.offset(0,0,-2))-goal.heuristic(at.offset(0,0,2));
        return Double.isFinite(x+z) ? new Vec3(x,0,z).normalize() : Vec3.ZERO;
    }

    static double clearance(Vec3 from,Vec3 to,Vec3 point) {
        var delta=to.subtract(from).multiply(1,0,1);
        double projection=point.subtract(from).dot(delta)/Math.max(0.0001,delta.lengthSqr());
        return point.subtract(from.add(delta.scale(Math.clamp(projection,0,1)))).horizontalDistance();
    }

    static boolean escaping(Threats.Contact contact, Vec3 at, Vec3 velocity, Vec3 waypoint) {
        Vec3 away = at.subtract(contact.now()).multiply(1,0,1);
        if (away.length() < 1.8 || away.dot(velocity) <= 0.03) return false;
        return clearance(at,waypoint,contact.now()) >= away.length() - 0.05
                && contact.distance(waypoint)>3.6;
    }

    static boolean threatens(Threats.Contact c,Vec3 at,Vec3 heading) {
        if (c.explosive() || c.ranged() || c.urgent() || heading.lengthSqr()<0.1) return true;
        if (c.distance(at)<=3.15) return true;
        Vec3 end=at.add(heading.scale(8));
        return Math.min(clearance(at,end,c.predicted()),clearance(at,end,c.now()))<3.5;
    }

    static BlockPos choose(IPlayerContext ctx,List<Threats.Contact> contacts,Vec3 heading) {
        var origin=ctx.player().position();
        var feet=ctx.playerFeet();
        double best=Double.NEGATIVE_INFINITY;
        BlockPos target=null;
        for (int i=0;i<24;i++) {
            double angle=i*Math.PI/12;
            var dir=new Vec3(Math.cos(angle),0,Math.sin(angle));
            var tile=feet.offset((int)Math.round(dir.x*7),0,(int)Math.round(dir.z*7));
            var end=Vec3.atBottomCenterOf(tile);
            double margin=12;
            boolean blocked=false;
            for (var c:contacts) {
                double safe=Math.min(3.8,c.distance(origin)-0.05);
                if (clearance(origin,end,c.now())<safe || clearance(origin,end,c.predicted())<safe
                        || c.distance(end)<5.5) { blocked=true; break; }
                margin=Math.min(margin,c.distance(end));
            }
            if (blocked) continue;
            double advance=heading.dot(dir);
            double score=advance*5+Math.min(9,margin)-DangerModel.risk(contacts,end);
            if (score<=best || !ctx.world().getWorldBorder().isWithinBounds(tile)) continue;
            boolean open=true;
            for (int j=1;j<=16;j++) {
                var p=BlockPos.containing(origin.lerp(end,j/16.0));
                if (!ctx.world().hasChunkAt(p) || !ctx.world().isEmptyBlock(p) || !ctx.world().isEmptyBlock(p.above())
                        || !MovementHelper.canWalkOn(ctx,p.below()) || MovementHelper.avoidWalkingInto(ctx.world().getBlockState(p.below()))) {
                    open=false;
                    break;
                }
            }
            if (open) { best=score; target=tile; }
        }
        return target;
    }
}
