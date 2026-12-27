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

package baritone.behavior;

import baritone.Baritone;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

/** Emergency fall response independent of which movement started the fall. */
final class FallRescue {
    private int previous = -1, slot = -1;

    void tick(Baritone bot, IPlayerContext ctx) {
        var player = ctx.player();
        var inv = player.getInventory();
        if (player.onGround() || player.isInWater() || !player.isAlive() || player.isFallFlying()
                || !Baritone.settings().allowWaterBucketFall.value || !Baritone.settings().allowPlace.value
                || player.isPassenger() || player.getAbilities().flying || player.isCreative()
                || ctx.world().dimension() == Level.NETHER || ctx.minecraft().screen != null
                || !bot.getPathingControlManager().hasOrdinaryTask()) {
            if (previous >= 0 && inv.getSelectedSlot() == slot) inv.setSelectedSlot(previous);
            previous = slot = -1;
            return;
        }
        var velocity = player.getDeltaMovement();
        if (velocity.y > -0.32 || player.isUsingItem()) return;
        int bucket = -1;
        for (int i = 0; i < 9; i++) if (inv.getItem(i).is(Items.WATER_BUCKET)) { bucket = i; break; }
        boolean offhand = player.getOffhandItem().is(Items.WATER_BUCKET);
        if (bucket < 0 && !offhand) return;
        var point = player.position();
        var delta = velocity;
        for (int i = 0; i < 16; i++) {
            Vec3 next = point.add(delta);
            var hit = ctx.world().clip(new ClipContext(point, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
            if (hit.getType() == HitResult.Type.BLOCK) {
                var floor = hit.getBlockPos();
                double drop = player.getY() - hit.getLocation().y;
                if (hit.getDirection() != Direction.UP || !ctx.world().getFluidState(floor).isEmpty()
                        || !ctx.world().getBlockState(floor.above()).canBeReplaced()
                        || player.fallDistance + drop <= 3 || drop > 13) return;
                var aim = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
                if (velocity.horizontalDistance() < 0.01) aim = ctx.playerRotations().withPitch(90);
                bot.getLookBehavior().updateTarget(aim, true);
                if (previous < 0) previous = inv.getSelectedSlot();
                if (offhand) bot.getInputOverrideHandler().preferOffhand();
                else inv.setSelectedSlot(slot = bucket);
                var input = bot.getInputOverrideHandler();
                input.setInputForceState(Input.CLICK_LEFT, false);
                input.setInputForceState(Input.CLICK_RIGHT, ctx.objectMouseOver() instanceof BlockHitResult trace
                        && trace.getType() == HitResult.Type.BLOCK && trace.getBlockPos().equals(floor)
                        && trace.getDirection() == Direction.UP && drop > 0);
                return;
            }
            point = next;
            delta = delta.add(0, -0.08, 0).multiply(0.91, 0.98, 0.91);
        }
    }
}
