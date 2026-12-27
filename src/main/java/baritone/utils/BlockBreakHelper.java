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

import baritone.api.BaritoneAPI;
import baritone.api.utils.IPlayerContext;
import baritone.utils.accessor.IPlayerControllerMP;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * @author Brady
 * @since 8/25/2018
 */
public final class BlockBreakHelper {
    // base ticks between block breaks caused by tick logic
    private static final int BASE_BREAK_DELAY = 1;

    private final IPlayerContext ctx;
    private boolean wasHitting;
    private boolean held;
    private BlockPos breaking;
    private int breakDelayTimer = 0;

    BlockBreakHelper(IPlayerContext ctx) {
        this.ctx = ctx;
    }

    public void stopBreakingBlock() {
        // The player controller will never be null, but the player can be
        if (ctx.player() != null && ctx.minecraft().gameMode != null && wasHitting) {
            ctx.playerController().setHittingBlock(true);
            ctx.playerController().resetBlockRemoving();
        }
        reset();
    }

    void reset() {
        wasHitting = held = false;
        breaking = null;
        breakDelayTimer = 0;
    }

    public void tick(boolean isLeftClick, BlockPos expected) {
        if (isLeftClick && !ctx.player().isCreative() && ToolSet.protectedTool(ctx.player().getMainHandItem())) {
            if (wasHitting) stopBreakingBlock();
            return;
        }
        if (!isLeftClick) {
            if (wasHitting) stopBreakingBlock();
            held = false;
            if (breakDelayTimer > 0) breakDelayTimer--;
            return;
        }
        // Aim time counts towards the normal post-break delay.
        if (breakDelayTimer > 0) {
            breakDelayTimer--;
            return;
        }
        // Keep the stroke down across adjacent faces, without hitting unrelated blocks in between.
        if (expected != null && !ctx.isLookingAt(expected)) return;
        if (wasHitting && expected != null && !expected.equals(breaking)) stopBreakingBlock();
        HitResult trace = ctx.objectMouseOver();
        boolean isBlockTrace = trace != null && trace.getType() == HitResult.Type.BLOCK;

        if (isBlockTrace) {
            var hit=((BlockHitResult)trace).getBlockPos();
            if (ctx.world().getBlockState(hit).getBlock() instanceof net.minecraft.world.level.block.InfestedBlock) {
                if (wasHitting) stopBreakingBlock();
                return;
            }
            boolean continuing = wasHitting;
            ctx.playerController().setHittingBlock(wasHitting);
            if (!wasHitting && (!held || expected == null)) {
                ctx.playerController().syncHeldItem();
                ctx.playerController().clickBlock(((BlockHitResult) trace).getBlockPos(), ((BlockHitResult) trace).getDirection());
                ctx.player().swing(InteractionHand.MAIN_HAND);
            } else {
                if (ctx.playerController().onPlayerDamageBlock(((BlockHitResult) trace).getBlockPos(), ((BlockHitResult) trace).getDirection())) {
                    ctx.player().swing(InteractionHand.MAIN_HAND);
                }
                if (continuing && ctx.playerController().hasBrokenBlock()) { // no delay for a one-tick break
                    // break delay timer only applies for multi-tick block breaks like vanilla
                    int configured = Math.max(0, BaritoneAPI.getSettings().blockBreakSpeed.value - BASE_BREAK_DELAY);
                    var controller = (IPlayerControllerMP) ctx.minecraft().gameMode;
                    // Respect a shorter cooldown supplied by a compatible mining mod.
                    breakDelayTimer = configured == 5 ? Math.clamp(controller.getDestroyDelay(), 0, configured) : configured;
                    // must reset controller's destroy delay to prevent the client from delaying itself unnecessarily
                    ((IPlayerControllerMP) ctx.minecraft().gameMode).setDestroyDelay(0);
                }
            }
            // if true, we're breaking a block. if false, we broke the block this tick
            wasHitting = !ctx.playerController().hasBrokenBlock();
            held = expected != null;
            breaking = wasHitting ? ((BlockHitResult) trace).getBlockPos() : null;
            // this value will be reset by the MC client handling mouse keys
            // since we're not spoofing the click keybind to the client, the client will stop the break if isDestroyingBlock is true
            // we store and restore this value on the next tick to determine if we're breaking a block
            ctx.playerController().setHittingBlock(false);
        } else if (wasHitting) {
            stopBreakingBlock();
        }
    }
}
