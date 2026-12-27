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

import baritone.Baritone;
import baritone.api.utils.*;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** One uninterrupted reach and break, independent of the order of asynchronous scans. */
final class MiningSession {
    private final Baritone bot;
    private final IPlayerContext ctx;
    private BlockPos target, last, before;
    private int waitingForTool;
    private int age, misses, timeout;
    private boolean held, warned;
    private Rotation aim;

    MiningSession(Baritone bot) {
        this.bot = bot;
        ctx = bot.getPlayerContext();
    }

    boolean hasNeighbor(List<BlockPos> nearby, BlockOptionalMetaLookup filter, List<BlockPos> excluded) {
        return last != null && nearby.stream().anyMatch(p -> last.distSqr(p) <= 2
                && allowed(p, filter, excluded) && RotationUtils.reachable(ctx, p).isPresent());
    }

    boolean inStroke() { return held; }

    BlockPos target() { return target; }

    BlockPos completed(BlockOptionalMetaLookup filter) {
        if (target == null || !ctx.world().hasChunkAt(target) || filter.has(ctx.world().getBlockState(target))) return null;
        BlockPos finished = target;
        before = last;
        last = finished;
        release(false);
        return finished;
    }

    void release(boolean endStroke) {
        target = null;
        aim = null;
        waitingForTool = age = misses = 0;
        if (endStroke) held = false;
    }

    void reset() {
        release(true);
        last = before = null;
        warned = false;
    }

    static double cost(double distance, double yaw, double pitch, boolean adjacent) {
        double angle = Math.abs(Rotation.normalizeYaw((float) yaw));
        return distance + angle / 27 + Math.abs(pitch) / 55 + (angle > 95 ? 9 : 0) - (adjacent ? 2.6 : 0);
    }

    // Starting at the end of a run avoids sweeping left, then back across a gap.
    static int runLength(BlockPos start, Set<BlockPos> visible) {
        int longest = 1;
        for (Direction side : Direction.values()) {
            int n = 1;
            while (n < 5 && visible.contains(start.relative(side, n))) n++;
            longest = Math.max(longest, n);
        }
        return longest;
    }

    private boolean allowed(BlockPos p, BlockOptionalMetaLookup filter, List<BlockPos> excluded) {
        return allowed(p, filter, excluded, false);
    }

    private boolean allowed(BlockPos p, BlockOptionalMetaLookup filter, List<BlockPos> excluded, boolean supportedDescent) {
        if ((!supportedDescent && p.equals(ctx.playerFeet().below())) || !ctx.world().hasChunkAt(p) || excluded.contains(p)
                || p.distToCenterSqr(ctx.playerHead()) > 32) return false;
        BlockState state = ctx.world().getBlockState(p);
        return filter.has(state) && state.getDestroySpeed(ctx.world(), p) >= 0
                && !p.equals(bot.expedition().protectedSeal())
                && !MovementHelper.avoidBreaking(bot.bsi, p.getX(), p.getY(), p.getZ(), state);
    }

    private boolean hasOpenFace(BlockPos pos) {
        for (Direction side : Direction.values()) {
            var neighbor = pos.relative(side);
            if (!ctx.world().getBlockState(neighbor).isCollisionShapeFullBlock(ctx.world(), neighbor)) return true;
        }
        return false;
    }

    private BlockPos choose(List<BlockPos> candidates, BlockOptionalMetaLookup filter, List<BlockPos> excluded) {
        Rotation view = ctx.playerRotations();
        double lowest = Double.POSITIVE_INFINITY;
        BlockPos best = null;
        Map<BlockPos, Rotation> visible = new LinkedHashMap<>();
        int checked = 0;
        for (BlockPos p : candidates) {
            boolean adjacent = last != null && last.distSqr(p) == 1;
            if (checked >= 48 && !adjacent) continue;
            if (!allowed(p, filter, excluded)) continue;
            if (candidates.size() >= 32 && !hasOpenFace(p)) continue;
            checked++;
            RotationUtils.reachable(ctx, p).ifPresent(angle -> visible.put(p, angle));
        }
        boolean dense = candidates.size() >= 32;
        for (var entry : visible.entrySet()) {
            BlockPos p = entry.getKey();
            Rotation angle = entry.getValue();
            boolean adjacent = last != null && last.distSqr(p) == 1;
            double score = cost(Math.sqrt(p.distToCenterSqr(ctx.playerHead())), angle.getYaw() - view.getYaw(),
                    angle.getPitch() - view.getPitch(), adjacent);
            // Leave supports on the return route for last. The player can step
            // off this stance before taking the final exposed supports.
            if (bot.getMineProcess().reservedSupport(p)) score+=100;
            if (dense) {
                int depth = Math.max(0, ctx.playerFeet().getY() - p.getY());
                score += 6 * depth * depth;
                for (Direction side : Direction.values()) {
                    if (visible.containsKey(p.relative(side))) score -= 0.35;
                }
            }
            if (!adjacent) score -= 1.15 * (runLength(p, visible.keySet()) - 1);
            if (adjacent && before != null && p.subtract(last).equals(last.subtract(before))) score -= 1.25;
            if (score < lowest) {
                best = p;
                lowest = score;
            }
        }
        return best;
    }

    boolean work(List<BlockPos> candidates, BlockOptionalMetaLookup filter, List<BlockPos> excluded, BlockPos required) {
        return work(candidates, filter, excluded, required, null);
    }

    // TreePlan checks overlap and the landing below before every call.
    boolean descend(BlockOptionalMetaLookup filter, List<BlockPos> excluded, BlockPos floor, Rotation face) {
        if (target != null && !floor.equals(target)) return false;
        return work(List.of(), filter, excluded, floor, Objects.requireNonNull(face));
    }

    private boolean work(List<BlockPos> candidates, BlockOptionalMetaLookup filter, List<BlockPos> excluded,
                         BlockPos required, Rotation face) {
        if (target == null) {
            BlockPos next = required != null ? required : choose(candidates, filter, excluded);
            if (next == null || !allowed(next, filter, excluded, face != null)) {
                held = false;
                return false;
            }
            held &= last != null && last.distSqr(next) <= 2;
            target = next.immutable();
            bot.getMineProcess().trackRoot(target);
        }
        if (!allowed(target, filter, excluded, face != null)) {
            release(true);
            return false;
        }
        BlockState state = ctx.world().getBlockState(target);
        // Keep the hand and the selected face stable for the whole break.
        if (age == 0) {
            if (!MovementHelper.prepareTool(ctx,state)) {
                if (++waitingForTool < 60 + Math.max(0,Baritone.settings().ticksBetweenInventoryMoves.value)) return true;
                bot.getPathingBehavior().logDirect("Не удалось перенести инструмент на панель.");
                excluded.add(target);
                release(true);
                return false;
            }
            if (!ctx.player().isCreative() && state.requiresCorrectToolForDrops()
                    && !Baritone.settings().assumeExternalAutoTool.value
                    && !ctx.player().getMainHandItem().isCorrectToolForDrops(state)) {
                if (!warned) bot.getPathingBehavior().logDirect("Для добычи нужен подходящий инструмент на панели.");
                warned = true;
                excluded.add(target);
                release(true);
                return false;
            }
            warned = false;
            double speed = state.getDestroyProgress(ctx.player(), ctx.world(), target);
            timeout = 100 + (int) Math.clamp(2 / Math.max(speed, 0.0001), 0, 1200);
        }
        if (++age > timeout) {
            excluded.add(target);
            bot.getPathingBehavior().logDirect("Нет прогресса добычи, пропускаю " + target);
            release(true);
            return false;
        }
        boolean onTarget = ctx.isLookingAt(target);
        if (face != null) aim = face;
        else if (!onTarget && (aim == null || age % 4 == 0)) {
            aim = RotationUtils.reachable(ctx, target).orElse(null);
        }
        if (!onTarget && aim == null) {
            if (++misses <= 5) {
                if (held) bot.getInputOverrideHandler().holdMining(target);
                return true;
            }
            release(true);
            return false;
        }
        misses = 0;
        // Continue through the face toward its centre instead of snapping to a stop on the edge.
        if (onTarget) {
            held = true;
            if (aim == null) aim = ctx.playerRotations();
        }
        bot.getLookBehavior().updateTarget(bot.getLookBehavior().miningAim(target, aim), true);
        if (held) bot.getInputOverrideHandler().holdMining(target);
        return true;
    }
}
