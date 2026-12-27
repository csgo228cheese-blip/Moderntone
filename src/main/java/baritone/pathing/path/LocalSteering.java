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
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/** Choose a short keyboard pulse in the player's frame. Never write velocity or movement yaw. */
public final class LocalSteering {
    private LocalSteering() {}

    public record Step(int forward, int left, float turn, int ticks, Vec3 stop, double cost) {
        public void apply(Baritone bot, boolean sprint) {
            var input=bot.getInputOverrideHandler();
            input.setInputForceState(Input.MOVE_FORWARD,forward>0);
            input.setInputForceState(Input.MOVE_BACK,forward<0);
            input.setInputForceState(Input.MOVE_LEFT,left>0);
            input.setInputForceState(Input.MOVE_RIGHT,left<0);
            input.setInputForceState(Input.SPRINT,sprint && forward>0 && left==0);
            if (turn!=0) bot.getLookBehavior().adjustCourse(turn);
        }
    }

    static Vec3 axis(double yaw) {
        double radians=Math.toRadians(yaw);
        return new Vec3(-Math.sin(radians),0,Math.cos(radians));
    }

    // Ground drag is applied at the end of each tick. getDeltaMovement already includes it.
    public static Step choose(Vec3 delta, Vec3 velocity, float yaw, MotionForecast.Ground ground, Predicate<Vec3> safe) {
        Vec3 drift=velocity.multiply(1,0,1).scale(MotionForecast.coast(1,ground.drag()));
        Vec3 remaining=delta.subtract(drift);
        double desired=Math.toDegrees(Math.atan2(-remaining.x,remaining.z));
        double gain=ground.acceleration()*ground.speed()*MotionForecast.coast(1,ground.drag());
        Step best=safe.test(drift) ? new Step(0,0,0,0,drift,remaining.lengthSqr()) : null;
        for (int f=-1;f<=1;f++) for (int l=-1;l<=1;l++) {
            if (f==0 && l==0) continue;
            double angle=yaw-Math.toDegrees(Math.atan2(l,f));
            Vec3 dir=axis(angle);
            if (remaining.dot(dir)<0.01) continue;
            // Compare tap, short hold and longer hold followed by coast. Replan after a single tick.
            for (int ticks=1;ticks<=7;ticks++) {
                Vec3 stop=drift.add(dir.scale(gain*ticks));
                double miss=stop.distanceToSqr(delta);
                double side=delta.x*dir.z-delta.z*dir.x;
                double cost=miss+0.04*side*side+0.001*ticks;
                if (best!=null && cost>=best.cost) continue;
                Vec3 first=velocity.multiply(1,0,1).add(dir.scale(ground.acceleration()*ground.speed()));
                if (!safe.test(first) || !safe.test(stop)) continue;
                float error=Rotation.normalizeYaw((float)(desired-angle));
                float turn=ticks<3 || Math.abs(error)<6 ? 0 : Math.clamp(error*0.45f,-8,8);
                best=new Step(f,l,turn,ticks,stop,cost);
            }
        }
        return best;
    }

    public static Step near(Baritone bot, IPlayerContext ctx, Vec3 goal) {
        var player=ctx.player();
        var feet=ctx.playerFeet();
        if (!player.onGround() || player.isShiftKeyDown() || player.isUsingItem() || player.isInWater()
                || player.isPassenger() || !DirectWalk.safe(ctx,feet)) return null;
        Vec3 delta=goal.subtract(player.position()).multiply(1,0,1);
        if (delta.lengthSqr()>3.25*3.25) return null;
        var cells=new java.util.HashMap<BlockPos,Boolean>();
        return choose(delta,player.getDeltaMovement(),player.getYRot(),MotionForecast.surface(ctx,feet),offset -> {
            int count=Math.max(1,(int)Math.ceil(offset.horizontalDistance()/0.17));
            var box=player.getBoundingBox().inflate(0.025,0,0.025);
            for (int i=1;i<=count;i++) {
                var b=box.move(offset.scale(i/(double)count));
                for (int x=(int)Math.floor(b.minX);x<=b.maxX;x++) for (int z=(int)Math.floor(b.minZ);z<=b.maxZ;z++) {
                    if (!cells.computeIfAbsent(new BlockPos(x,feet.getY(),z),
                            p -> DirectWalk.safe(ctx,p) && !bot.expedition().unsafeShortcut(p))) return false;
                }
            }
            return true;
        });
    }

    // PushSimulation already priced the impulse and the coasting target. Resolve
    // that world vector to a legal key combination with the smallest camera turn.
    public static Step contact(Vec3 heading, float yaw, boolean advance, boolean precise) {
        double angle=Math.toDegrees(Math.atan2(-heading.x,heading.z));
        double delta=Rotation.normalizeYaw((float)(angle-yaw));
        int sector=(int)Math.round(delta/45);
        float error=(float)(delta-sector*45);
        boolean press=advance && Math.abs(error)<(precise ? 9 : 18);
        int forward=press ? (int)Math.round(Math.cos(Math.toRadians(sector*45))) : 0;
        int left=press ? -(int)Math.round(Math.sin(Math.toRadians(sector*45))) : 0;
        return new Step(forward,left,Math.abs(error)<(precise ? 0.6 : 3) ? 0 : error,press ? 1 : 0,Vec3.ZERO,0);
    }
}
