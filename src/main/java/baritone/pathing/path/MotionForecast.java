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

import baritone.api.utils.IPlayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** A finite horizon in blocks/tick. The first input is applied and the rest re-evaluated next tick. */
public final class MotionForecast {
    private MotionForecast() {}
    public record Ground(double drag, double acceleration, double speed, Vec3 flow) {}
    public record Action(Vec3 heading, boolean forward, boolean sprint, double stopDistance) {}
    public static Ground surface(IPlayerContext ctx, BlockPos feet) {
        var world=ctx.world();
        var floor=world.getBlockState(feet.below());
        var body=world.getBlockState(feet);
        double friction=floor.getBlock().getFriction();
        if (body.is(Blocks.COBWEB)) return new Ground(0,0.1,0.25,Vec3.ZERO);
        if (!body.getFluidState().isEmpty()) return new Ground(0.8,0.02,1,body.getFluidState().getFlow(world,feet).scale(0.014));
        double scale = floor.is(Blocks.SOUL_SAND) || floor.is(Blocks.HONEY_BLOCK) ? 0.4 : 1;
        return new Ground(0.91*friction,0.098*0.216/(friction*friction*friction),scale,Vec3.ZERO);
    }
    static double coast(double speed,double drag) {
        return speed*(1-Math.pow(drag,24))/(1-drag);
    }

    static Action ground(IPlayerContext ctx, Vec3 goal, Vec3 aim, boolean canSprint) {
        var player=ctx.player();
        var pos=player.position();
        var delta=goal.subtract(pos).multiply(1,0,1);
        var steering=aim.subtract(pos).multiply(1,0,1);
        var dir=steering.normalize();
        var v=player.getDeltaMovement().multiply(1,0,1);
        Ground ground=surface(ctx,ctx.playerFeet());
        double stop=coast(Math.max(0,v.dot(dir)),ground.drag);
        // Cancel lateral carry without changing the endpoint or introducing a fixed corner curve.
        Vec3 side=v.subtract(dir.scale(v.dot(dir)));
        var heading=steering.subtract(side.scale(Math.min(4,1/(1-ground.drag)))).normalize();
        if (heading.dot(dir)<0.96) heading=dir;
        if (!player.onGround()) {
            return new Action(dir,delta.length()>stop,canSprint && delta.length()>stop+0.6,stop);
        }
        var box=player.getBoundingBox();
        Vec3 ahead=Vec3.ZERO;
        boolean blocked=false;
        double limit=delta.length();
        for (int i=0;i<24;i++) {
            v=v.add(heading.scale(ground.acceleration*(canSprint ? 1.3 : 1))).add(ground.flow).scale(ground.speed);
            ahead=ahead.add(v);
            if (ahead.dot(dir)>limit+0.15) break;
            var projected=box.move(ahead);
            if (!ctx.world().noCollision(player,projected) || ctx.world().noCollision(player,projected.move(0,-0.12,0))) {
                blocked=true;
                limit=ahead.horizontalDistance();
                break;
            }
            v=v.scale(ground.drag);
        }
        return new Action(heading,limit>stop+0.09,canSprint && limit>stop+(blocked ? 1.5 : 0.57),stop);
    }

    public static boolean landing(IPlayerContext ctx, BlockPos goal, boolean sprint) {
        var player=ctx.player();
        var pos=player.position();
        Vec3 heading=Vec3.atBottomCenterOf(goal).subtract(pos).multiply(1,0,1).normalize();
        Vec3 speed=player.getDeltaMovement().multiply(1,0,1).add(heading.scale(sprint ? 0.2 : 0)).add(0,0.42,0);
        Vec3 offset=Vec3.ZERO;
        for (int t=0;t<24;t++) {
            speed=speed.add(heading.scale(sprint ? 0.026 : 0.02));
            offset=offset.add(speed);
            var box=player.getBoundingBox().move(offset);
            if (speed.y<0 && box.minY<=goal.getY()+0.02) {
                return box.maxX>goal.getX()+0.03 && box.minX<goal.getX()+0.97
                        && box.maxZ>goal.getZ()+0.03 && box.minZ<goal.getZ()+0.97
                        && ctx.world().noCollision(player,box.move(0,goal.getY()-box.minY,0));
            }
            if (!ctx.world().noCollision(player,box)) return false;
            speed=speed.add(0,-0.08,0).multiply(0.91,0.98,0.91);
        }
        return false;
    }

    public static Vec3 compensateFlow(Ground surface,Vec3 heading) {
        var drift=surface.flow.multiply(1,0,1).scale(1/Math.max(0.02,surface.acceleration));
        return heading.subtract(drift).normalize();
    }
}
