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
import baritone.expedition.Expedition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

/** Decide when to tap the normal jump input. Never change the player's cooldown or velocity. */
final class SprintTravel {
    private int grounded;
    private int delay;
    void reset() { grounded=delay=0; }

    static boolean available(IPlayerContext ctx) {
        var player=ctx.player();
        return Baritone.settings().sprintJumps.value && Baritone.settings().allowSprint.value
                && !player.hasEffect(net.minecraft.world.effect.MobEffects.JUMP_BOOST)
                && !player.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING)
                && !player.hasEffect(net.minecraft.world.effect.MobEffects.SPEED)
                && !player.hasEffect(net.minecraft.world.effect.MobEffects.SLOWNESS)
                && Expedition.foodReserve(player);
    }

    static double travelTicks(double length, double covered) {
        // Conservative rates from paired 40-block runs, allowing room for takeoff and braking.
        double sprint=Math.min(length,5);
        double low=Math.clamp(covered-4,0,length-sprint);
        return sprint*3.57+(length-sprint-low)*3.06+low*2.72;
    }

    boolean launch(IPlayerContext ctx,Vec3 goal,boolean sprint) {
        var player=ctx.player();
        if (!player.onGround()) { grounded=0; return false; }
        if (!sprint || !player.isSprinting() || !available(ctx)) return false;
        var delta=goal.subtract(player.position()).multiply(1,0,1);
        if (delta.length()<4 || ++grounded<=delay) return false;
        Vec3 dir=delta.normalize();
        var velocity=player.getDeltaMovement().multiply(1,0,1);
        if (velocity.dot(dir)<0.11 || Math.abs(dir.x*velocity.z-dir.z*velocity.x)>0.025) return false;
        var world=ctx.world();
        var feet=ctx.playerFeet();
        var ceiling=world.getBlockState(feet.above(2));
        boolean low=ceiling.isCollisionShapeFullBlock(world,feet.above(2));
        double runout=low ? 3.6 : 6.5;
        if (delta.length()<runout+0.7) return false;
        var swept=player.getBoundingBox().inflate(0.045,0,0.045);
        for (double d=0;d<=runout;d+=0.2) {
            var box=swept.move(dir.scale(d));
            if (!low && !world.noCollision(player,box.expandTowards(0,1.35,0))) return false;
            for(int x=(int)Math.floor(box.minX);x<=box.maxX;x++) for(int z=(int)Math.floor(box.minZ);z<=box.maxZ;z++) {
                var foot=new BlockPos(x,feet.getY(),z);
                var top=foot.above(2);
                if (!world.hasChunkAt(foot) || !DirectWalk.safe(ctx,foot)
                        || low && !world.getBlockState(top).isCollisionShapeFullBlock(world,top)
                        || !low && !world.isEmptyBlock(top)
                        || world.getBlockState(foot.below()).getBlock().getFriction()!=0.6f) return false;
            }
        }
        delay=ThreadLocalRandom.current().nextInt(low ? 1 : 0,low ? 4 : 3);
        grounded=0;
        return true;
    }
}
