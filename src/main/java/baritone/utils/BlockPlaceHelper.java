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

package baritone.utils;

import baritone.Baritone;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.RayTraceUtils;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public class BlockPlaceHelper {
    // base ticks between places caused by tick logic
    private static final int BASE_PLACE_DELAY = 1;

    private final IPlayerContext ctx;
    private int rightClickTimer;

    BlockPlaceHelper(IPlayerContext playerContext) {
        this.ctx = playerContext;
    }

    private static InteractionHand[] order(boolean offhand) {
        return offhand ? new InteractionHand[]{InteractionHand.OFF_HAND} : InteractionHand.values();
    }

    public void tick(boolean rightClickRequested, boolean offhand) {
        if (rightClickTimer > 0) {
            rightClickTimer--;
            return;
        }
        HitResult mouseOver = ctx.objectMouseOver();
        if (!rightClickRequested || ctx.player().isHandsBusy() || mouseOver == null || mouseOver.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockHitResult hit = (BlockHitResult) mouseOver;
        var support = ctx.world().getBlockState(hit.getBlockPos());
        if (support.isAir() || support.getShape(ctx.world(), hit.getBlockPos()).isEmpty()) return;
        var ray = RayTraceUtils.rayTraceTowards(ctx.player(), ctx.playerRotations(), ctx.playerController().getBlockReachDistance());
        if (!(ray instanceof BlockHitResult live) || live.getType() != HitResult.Type.BLOCK
                || !live.getBlockPos().equals(hit.getBlockPos()) || live.getDirection() != hit.getDirection()) return;
        rightClickTimer = Baritone.settings().rightClickSpeed.value - BASE_PLACE_DELAY;
        for (InteractionHand hand : order(offhand)) {
            if (ctx.playerController().processRightClickBlock(ctx.player(), ctx.world(), hand, live).consumesAction()) {
                ctx.player().swing(hand);
                return;
            }
            if (ctx.player().getItemInHand(hand).getItem() instanceof BlockItem) return;
            if (!ctx.player().getItemInHand(hand).isEmpty() && ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand) == InteractionResult.SUCCESS) {
                return;
            }
        }
    }
}
