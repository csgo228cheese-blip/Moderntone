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
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Use ordinary walking collisions. Re-evaluate approach, contact and braking every tick. */
public final class PushProcess extends BaritoneProcessHelper {
    private UUID id;
    private Entity entity;
    private Vec3 goal, previous;
    private Vec3 lastPlayer, lastVelocity;
    private PushSimulation simulation;
    private int age, stale, settled;
    private double best;
    private int side;

    public PushProcess(Baritone bot) { super(bot); }

    public void start(Entity selected, BlockPos destination) {
        entity = selected;
        id = selected.getUUID();
        goal = Vec3.atBottomCenterOf(destination);
        previous = entity.position();
        lastPlayer = ctx.player().position();
        lastVelocity = Vec3.ZERO;
        simulation = new PushSimulation();
        age = stale = settled = 0;
        best = Double.POSITIVE_INFINITY;
        side = 0;
    }

    @Override public boolean isActive() { return id != null; }
    @Override public String displayName0() { return "Push " + goal; }
    @Override public void onLostControl() {
        if (id != null) baritone.getInputOverrideHandler().clearAllKeys();
        id = null;
        entity = null;
    }

    private PathingCommand end(String message) {
        logDirect(message);
        onLostControl();
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    record Approach(Vec3 move, int side, boolean contact) {}

    static Approach approach(Vec3 player, Vec3 point, Vec3 destination, Vec3 velocity, double radius, int side) {
        Vec3 line = destination.subtract(point).multiply(1, 0, 1);
        Vec3 axis = line.subtract(velocity.scale(1.8)).normalize();
        Vec3 normal = new Vec3(-axis.z, 0, axis.x);
        Vec3 delta = player.subtract(point).multiply(1, 0, 1);
        double behind = -delta.dot(axis);
        double cross = delta.dot(normal);
        if (behind > 0.18 * radius && Math.abs(cross) < 0.16) {
            return new Approach(axis.scale(Math.max(0.25, behind - radius + 0.35)).add(normal.scale(-cross)), 0, true);
        }
        if (behind < radius * 0.6 && Math.abs(cross) < radius + 0.48) {
            if (side == 0) side = cross >= 0 ? 1 : -1;
            return new Approach(normal.scale(side * (radius + 0.65) - cross), side, false);
        }
        double correction = behind < radius ? 0 : -cross;
        return new Approach(axis.scale(behind - radius - 0.28).add(normal.scale(correction)), side, false);
    }

    private boolean walkable(Vec3 movement) {
        Vec3 ahead = movement.normalize().scale(0.42);
        BlockPos at = BlockPos.containing(ctx.player().position().add(ahead));
        return ctx.world().hasChunkAt(at) && MovementHelper.canWalkOn(ctx, at.below())
                && !MovementHelper.avoidWalkingInto(ctx.world().getBlockState(at))
                && !MovementHelper.avoidWalkingInto(ctx.world().getBlockState(at.below()))
                && ctx.world().noCollision(ctx.player(), ctx.player().getBoundingBox().move(ahead));
    }

    @Override public PathingCommand onTick(boolean failed, boolean safe) {
        if (entity.isRemoved() || !entity.isAlive() || entity.level() != ctx.world() || !id.equals(entity.getUUID())
                || entity.isPassenger() || !entity.isPushable() || entity.distanceToSqr(ctx.player()) > 144)
            return end("Цель недоступна или отключены столкновения.");
        if (!safe) return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        var input = baritone.getInputOverrideHandler();
        input.clearAllKeys();
        Vec3 now = entity.position();
        Vec3 velocity = now.subtract(previous).multiply(1, 0, 1);
        previous = now;
        Vec3 player = ctx.player().position();
        Vec3 ownVelocity = player.subtract(lastPlayer).multiply(1, 0, 1);
        lastPlayer = player;
        Vec3 axis = goal.subtract(now).multiply(1, 0, 1).normalize();
        simulation.observe(velocity.dot(axis), lastVelocity.dot(axis));
        lastVelocity = velocity;
        double distance = goal.subtract(now).horizontalDistance();
        double height = Math.abs(goal.y - now.y);
        if (distance < 0.25 && height < 0.75) {
            if (++settled >= 6) return end("Цель в указанном блоке.");
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        settled = 0;
        if (distance < best - 0.06) { stale = 0; best = distance; }
        if (++age > 2400 || ++stale > 130) return end("Нет продвижения. Проверьте проход и столкновения.");
        if (goal.y > now.y + 1.1 || Math.abs(now.y - ctx.player().getY()) > 1.6)
            return end("Нельзя вытолкнуть цель на эту высоту.");
        double radius = (entity.getBbWidth() + ctx.player().getBbWidth()) / 2;
        Approach plan = approach(ctx.player().position(), now, goal, velocity, radius, side);
        side = plan.side();
        Vec3 move = plan.move();
        boolean advance = true;
        boolean sprint = false;
        if (plan.contact()) {
            var bestMove = simulation.choose(player, now, ownVelocity, velocity, goal, move, radius,
                    Baritone.settings().allowSprint.value && ctx.player().getFoodData().getFoodLevel() > 6);
            move = bestMove.heading();
            advance = bestMove.advance();
            sprint = bestMove.sprint();
        }
        if (!walkable(move)) {
            if (plan.contact() || side == 0) return end("Перед игроком препятствие или край.");
            side *= -1;
            move = approach(ctx.player().position(), now, goal, velocity, radius, side).move();
            if (!walkable(move)) return end("Не удалось обойти цель.");
        }
        Rotation aim = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), ctx.playerHead().add(move), ctx.playerRotations());
        baritone.getLookBehavior().updateTarget(aim.withPitch(12), false);
        input.setInputForceState(Input.MOVE_FORWARD, advance);
        input.setInputForceState(Input.SPRINT, sprint);
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }
}
