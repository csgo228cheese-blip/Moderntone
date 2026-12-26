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
import baritone.api.pathing.calc.IPath;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.pathing.precompute.Ternary;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Shorten a ground path only where the entire player footprint has safe support. */
final class DirectWalk {
    private static final int HORIZON = 48;
    private int end = -1;

    void reset() { end = -1; }

    int target(IPlayerContext ctx, IPath path, int from) {
        var player = ctx.player();
        if (!Baritone.settings().directWalking.value || !player.onGround() || player.horizontalCollision
                || player.isInWater() || player.onClimbable() || player.isUsingItem() || player.isShiftKeyDown()
                || Math.abs(player.getY() - path.positions().get(from).y) > 0.02) {
            reset();
            return -1;
        }
        // Keep the same bearing as intermediate grid positions fall behind.
        if (end > from && ctx.playerFeet().equals(path.positions().get(end))) return end;
        boolean valid = end > from && clear(ctx, path.positions().get(end));
        // Extend a clear run before braking distance. Keep the current segment if a corner
        // or mandatory action prevents extension, even when only one step remains.
        if (valid && (end == path.movements().size() || end - from > 5)) return end;
        int last = from;
        for (; last < Math.min(from + HORIZON, path.movements().size()); last++) {
            var step = path.movements().get(last);
            if (!(step instanceof MovementTraverse || step instanceof MovementDiagonal)
                    || step.getDest().y != step.getSrc().y || !safe(ctx, step.getDest())) break;
        }
        for (int i = last; i >= (valid ? end + 1 : from + 2); i--) {
            var goal = path.positions().get(i);
            if (straightEnough(path, from, i) && clear(ctx, goal)) return end = i;
        }
        if (valid) return end;
        reset();
        return -1;
    }

    private static boolean straightEnough(IPath path, int from, int to) {
        var start = path.positions().get(from);
        var delta = path.positions().get(to).subtract(start);
        double length = Math.hypot(delta.getX(), delta.getZ());
        if (length < 1.8) return false;
        for (int i = from; i < to; i++) {
            var step = path.movements().get(i).getDirection();
            if (step.getX() * delta.getX() + step.getZ() * delta.getZ() <= 0) return false;
        }
        return true;
    }

    static int reached(IPath path, int from, int end, Vec3 player) {
        var goal = path.positions().get(end);
        while (from + 1 < end) {
            var p = path.positions().get(from + 1);
            if ((player.x - p.x - 0.5) * (goal.x - p.x) + (player.z - p.z - 0.5) * (goal.z - p.z) < 0) break;
            from++;
        }
        return from;
    }

    // Swept axis-aligned player box against each grid cell. No gaps between samples.
    static boolean crosses(double x, double z, double dx, double dz, double radius, int bx, int bz) {
        double low = 0, high = 1;
        if (dx == 0) {
            if (x < bx - radius || x > bx + 1 + radius) return false;
        } else {
            double a = (bx - radius - x) / dx, b = (bx + 1 + radius - x) / dx;
            low = Math.max(low, Math.min(a, b));
            high = Math.min(high, Math.max(a, b));
        }
        if (dz == 0) return low <= high && z >= bz - radius && z <= bz + 1 + radius;
        double a = (bz - radius - z) / dz, b = (bz + 1 + radius - z) / dz;
        return Math.max(low, Math.min(a, b)) <= Math.min(high, Math.max(a, b));
    }

    private static boolean clear(IPlayerContext ctx, BlockPos goal) {
        var p = ctx.player().position();
        double tx = goal.getX() + 0.5, tz = goal.getZ() + 0.5;
        // The player can be teleported while this executor is still active.
        if (Math.abs(tx - p.x) > HORIZON + 2 || Math.abs(tz - p.z) > HORIZON + 2) return false;
        double r = ctx.player().getBbWidth() / 2 + 0.09;
        // Clip the segment to each expanded X slab before visiting Z cells. This
        // keeps the number of world reads linear even on a long diagonal.
        double dx = tx - p.x, dz = tz - p.z;
        for (int x = (int) Math.floor(Math.min(p.x, tx) - r); x <= Math.max(p.x, tx) + r; x++) {
            double a = dx == 0 ? 0 : (x - r - p.x) / dx;
            double b = dx == 0 ? 1 : (x + 1 + r - p.x) / dx;
            double near = p.z + dz * Math.max(0, Math.min(a, b));
            double far = p.z + dz * Math.min(1, Math.max(a, b));
            for (int z = (int) Math.floor(Math.min(near, far) - r); z <= Math.max(near, far) + r; z++) {
                if (crosses(p.x, p.z, tx - p.x, tz - p.z, r, x, z)
                        && !safe(ctx, new BlockPos(x, goal.getY(), z))) return false;
            }
        }
        return true;
    }

    private static boolean safe(IPlayerContext ctx, BlockPos foot) {
        var world = ctx.world();
        if (!world.hasChunkAt(foot) || !world.getWorldBorder().isWithinBounds(foot)
                || !world.isEmptyBlock(foot) || !world.isEmptyBlock(foot.above())) return false;
        var floor = foot.below();
        var state = world.getBlockState(floor);
        return state.isCollisionShapeFullBlock(world, floor) && MovementHelper.canWalkOnBlockState(state) == Ternary.YES
                && !MovementHelper.avoidWalkingInto(state) && state.getBlock().getFriction() <= 0.65f;
    }
}
