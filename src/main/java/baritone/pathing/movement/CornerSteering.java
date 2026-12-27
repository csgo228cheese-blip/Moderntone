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

package baritone.pathing.movement;

import baritone.Baritone;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.pathing.precompute.Ternary;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Look one step ahead only when the entire turn has solid footing and clear headroom. */
public final class CornerSteering {
    private CornerSteering() {}

    public static void walk(Movement move, MovementState state) {
        MovementHelper.moveTowards(move.ctx, state, move.dest);
        if (!Baritone.settings().anticipateTurns.value || !move.ctx.player().onGround()
                || move.ctx.player().horizontalCollision || move.src.y != move.dest.y) return;

        var executor = move.baritone.getPathingBehavior().getCurrent();
        if (executor == null) return;
        var steps = executor.getPath().movements();
        int i = executor.getPosition();
        if (i + 1 >= steps.size() || steps.get(i) != move) return;
        var next = steps.get(i + 1);
        if (!(next instanceof MovementTraverse || next instanceof MovementDiagonal)
                || next.getDest().y != move.dest.y) return;

        BlockPos a = move.getDirection();
        BlockPos b = next.getDirection();
        Vec3 pos = move.ctx.player().position();
        Vec3 center = Vec3.atCenterOf(move.dest);
        double distance = Math.hypot(pos.x - center.x, pos.z - center.z);
        double lead = lead(a.getX(), a.getZ(), b.getX(), b.getZ(), distance);
        if (lead <= 0) return;
        if (a.getX() * b.getX() + a.getZ() * b.getZ() <= 0) state.setInput(Input.SPRINT, false);
        if (!clear(move, next.getDest())) return;

        if (Baritone.settings().smoothLook.value) {
            double speed = move.ctx.player().getDeltaMovement().horizontalDistance();
            lead = state.turn().adjust(lead, distance, speed);
        }
        Vec3 aim = center.add(b.getX() * lead, 0, b.getZ() * lead);
        Rotation current = move.ctx.playerRotations();
        Rotation target = RotationUtils.calcRotationFromVec3d(move.ctx.playerHead(), aim, current);
        state.setTarget(new MovementState.MovementTarget(target.withPitch(current.getPitch()), false));
    }

    // Sample once for each committed turn. The approach remains inside the checked footprint.
    record Turn(double onset, double gain, double pause) {
        static Turn sample() {
            var rng = java.util.concurrent.ThreadLocalRandom.current();
            return new Turn(rng.nextDouble(-0.08, 0.08), rng.nextDouble(0.84, 1.06), rng.nextDouble(0.28, 0.72));
        }
        double adjust(double lead, double distance, double speed) {
            double t = Math.clamp(1.5 - distance, 0, 1);
            double hesitation = Math.max(0, 1 - Math.abs(t-pause)*4);
            double factor = gain + onset*(1-t) + Math.clamp(speed-0.12, -0.08, 0.10) - 0.07*hesitation;
            return lead * Math.clamp(factor, 0.65, 1.08);
        }
    }

    static double lead(int ax, int az, int bx, int bz, double distance) {
        int dot = ax * bx + az * bz;
        if (dot < 0 || ax * bz == az * bx) return 0;
        double t = Math.clamp(1.5 - distance, 0, 1);
        return 0.36 * t / Math.hypot(bx, bz);
    }

    private static boolean clear(Movement move, BlockPos end) {
        var world = move.ctx.world();
        int minX = Math.min(move.src.x, Math.min(move.dest.x, end.getX()));
        int maxX = Math.max(move.src.x, Math.max(move.dest.x, end.getX()));
        int minZ = Math.min(move.src.z, Math.min(move.dest.z, end.getZ()));
        int maxZ = Math.max(move.src.z, Math.max(move.dest.z, end.getZ()));
        for (BlockPos pos : BlockPos.betweenClosed(minX, move.src.y, minZ, maxX, move.src.y, maxZ)) {
            if (!world.hasChunkAt(pos) || !world.isEmptyBlock(pos) || !world.isEmptyBlock(pos.above())) return false;
            BlockPos floor = pos.below();
            var state = world.getBlockState(floor);
            if (!state.isCollisionShapeFullBlock(world, floor) || MovementHelper.canWalkOnBlockState(state) != Ternary.YES
                    || MovementHelper.avoidWalkingInto(state)) return false;
        }
        return true;
    }
}
