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
import baritone.pathing.path.LocalSteering;
import baritone.utils.GameAccess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Use ordinary walking collisions. Re-evaluate approach, contact and braking every tick. */
public final class PushProcess extends BaritoneProcessHelper {
    private UUID id;
    private Entity entity;
    private Vec3 goal, previous;
    private Vec3 lastPlayer, lastVelocity;
    private PushSimulation simulation;
    private int age, stale, settled, nextTouch;
    static boolean settled(Vec3 velocity,double distance,double height) {
        return distance<0.24 && height<0.75 && velocity.horizontalDistanceSqr()<0.000016;
    }
    private double best;
    private int side;
    private Deque<Vec3> route, access;
    private Vec3 stage;
    private int independent, lastContact;
    private float view, pitch;
    private boolean swinging, using;
    private final Map<BlockPos,Boolean> ground = new HashMap<>();
    private final Map<BlockPos,Boolean> space = new HashMap<>();

    private boolean free(Vec3 at, boolean actor) {
        Entity body = actor ? ctx.player() : entity;
        double w = body.getBbWidth()/2.0 + 0.015;
        int y = (int)Math.floor(at.y);
        for (int x=(int)Math.floor(at.x-w); x<=at.x+w; x++)
            for (int z=(int)Math.floor(at.z-w); z<=at.z+w; z++) {
                BlockPos foot = new BlockPos(x,y,z);
                if (!ground.computeIfAbsent(foot, p -> ctx.world().hasChunkAt(p)
                        && ctx.world().getWorldBorder().isWithinBounds(p)
                        && MovementHelper.canWalkOn(ctx,p.below())
                        && !MovementHelper.avoidWalkingInto(ctx.world().getBlockState(p.below())))) return false;
                for (int h=0; h<body.getBbHeight(); h++)
                    if (!space.computeIfAbsent(foot.above(h), p -> {
                        var state = ctx.world().getBlockState(p);
                        return state.getCollisionShape(ctx.world(),p).isEmpty() && !MovementHelper.avoidWalkingInto(state);
                    })) return false;
            }
        return true;
    }

    static boolean activeMotion(Vec3 velocity, Vec3 prior, Vec3 away, boolean touching) {
        Vec3 residual = velocity.subtract(prior.scale(0.546));
        if (velocity.horizontalDistance() < 0.045) return false;
        if (!touching) return residual.horizontalDistance() > 0.032;
        return residual.dot(away) < -0.045 || Math.abs(residual.x*away.z - residual.z*away.x) > 0.065;
    }

    private boolean activity(Vec3 now, Vec3 player, Vec3 velocity, double radius) {
        Vec3 gap = now.subtract(player).multiply(1,0,1);
        if (Math.max(Math.abs(gap.x), Math.abs(gap.z)) <= radius + 0.16) lastContact = age;
        boolean motion = activeMotion(velocity,lastVelocity,gap.normalize(),age-lastContact < 9);
        independent = motion ? independent+1 : Math.max(0,independent-1);
        boolean input = entity instanceof Player && (Math.abs(Rotation.normalizeYaw(entity.getYRot()-view)) > 3
                || Math.abs(entity.getXRot()-pitch)>2);
        if (entity instanceof LivingEntity living) {
            input |= (!swinging && GameAccess.swinging(living)) || (!using && living.isUsingItem());
            swinging=GameAccess.swinging(living);
            using=living.isUsingItem();
        }
        return input || independent>=3 || entity.getY()-previous.y > 0.24;
    }

    public String progress() { return "До цели осталось отрезков: " + (route==null ? 0 : route.size()); }

    public PushProcess(Baritone bot) { super(bot); }

    public void start(Entity selected, BlockPos destination) {
        entity = selected;
        id = selected.getUUID();
        goal = Vec3.atBottomCenterOf(destination);
        previous = entity.position();
        lastPlayer = ctx.player().position();
        lastVelocity = Vec3.ZERO;
        simulation = new PushSimulation();
        age = stale = settled = nextTouch = 0;
        best = Double.POSITIVE_INFINITY;
        side = independent = 0;
        lastContact = -10;
        view=entity.getYRot();
        pitch=entity.getXRot();
        swinging=entity instanceof LivingEntity l && GameAccess.swinging(l);
        using=entity instanceof LivingEntity l && l.isUsingItem();
        route = null;
        access = new ArrayDeque<>();
        stage = null;
    }

    @Override public boolean isActive() { return id != null; }
    @Override public String displayName0() { return "Push " + goal; }
    @Override public void onLostControl() {
        if (id != null) baritone.getInputOverrideHandler().clearAllKeys();
        id = null;
        entity = null;
        route = access = null;
        space.clear();
        ground.clear();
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
        Vec3 player = ctx.player().position();
        double radius = (entity.getBbWidth() + ctx.player().getBbWidth()) / 2;
        if (!Baritone.settings().pushContinueOnActivity.value && activity(now,player,velocity,radius))
            return end("Цель начала действовать самостоятельно. Толкание отменено.");
        previous = now;
        ground.clear();
        space.clear();
        Vec3 ownVelocity = player.subtract(lastPlayer).multiply(1, 0, 1);
        lastPlayer = player;
        if (goal.y > now.y + 0.2 || Math.abs(now.y - player.y) > 1.6)
            return end("Нет безопасного прохода на этой высоте.");
        double distance = goal.subtract(now).horizontalDistance();
        double height = Math.abs(goal.y - now.y);
        if (++age>2400) return end("Ошибка #push: превышено время манёвра.");
        Vec3 gap=now.subtract(player).multiply(1,0,1);
        if (distance<1.35 && height<0.75 && gap.dot(goal.subtract(now))>=0
                && PushSimulation.terminal(gap,ownVelocity,radius)==PushSimulation.Thrust.RELEASE
                && walkable(gap.scale(-1))) {
            nextTouch=age+6;
            lastVelocity=velocity;
            LocalSteering.contact(gap.scale(-1),ctx.player().getYRot(),true,false).apply(baritone,false);
            return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
        }
        if (age<nextTouch) {
            lastVelocity=velocity;
            return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
        }
        boolean still=settled(velocity,distance,height);
        settled=still ? settled+1 : 0;
        if (settled>=10) return end("Цель в указанном блоке.");
        double coastError=goal.subtract(now.add(velocity.scale(1.2))).horizontalDistance();
        if (height<0.75 && (distance<0.24 || distance<0.65 && coastError<0.20)) {
            lastVelocity=velocity;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (route != null && route.size()>1 && now.subtract(route.peek()).horizontalDistance()<0.28) {
            route.removeFirst();
            stage = null;
        }
        if (route == null || stale == 50 || !PushRoute.sweep(this::free,now,route.peek(),false)) {
            route = new ArrayDeque<>(PushRoute.find(this::free,player,now,goal,radius));
            if (route.isEmpty()) return end("Ошибка #push: нет прохода с доступной позицией для толчка.");
            stage = null;
        }
        Vec3 waypoint = route.peek();
        Vec3 axis = waypoint.subtract(now).multiply(1,0,1).normalize();
        simulation.observe(velocity.dot(axis),lastVelocity.dot(axis));
        lastVelocity=velocity;
        if (stage==null) {
            if (age==1 || stale<50) { best=Double.POSITIVE_INFINITY; stale=0; }
            stage=waypoint;
            side=0;
            access.clear();
        }
        double remaining=now.distanceTo(waypoint);
        if (remaining<best-0.045) { stale=0; best=remaining; }
        if (++stale>100) return end("Ошибка #push: нет продвижения, цель зажата или столкновения отключены.");
        Approach plan = approach(player,now,waypoint,velocity,radius,side);
        side=plan.side();
        Vec3 move=plan.move();
        if (!plan.contact()) {
            if (access.isEmpty()) {
                var arc=PushRoute.around(this::free,now,player,axis.scale(-1),radius);
                if (arc==null) return end("Ошибка #push: некуда встать за целью.");
                access.addAll(arc);
            }
            while (!access.isEmpty() && player.distanceTo(access.peek())<0.22) access.removeFirst();
            if (!access.isEmpty()) move=access.peek().subtract(player).multiply(1,0,1);
        } else access.clear();
        boolean advance = true;
        boolean sprint = false;
        if (plan.contact() && route.size()==1 && remaining<1.35) {
            advance=PushSimulation.terminal(gap,ownVelocity,radius)==PushSimulation.Thrust.APPROACH;
        } else if (plan.contact()) {
            var bestMove = simulation.choose(player, now, ownVelocity, velocity, waypoint, move, radius,
                    Baritone.settings().allowSprint.value && ctx.player().getFoodData().getFoodLevel() > 6);
            move = bestMove.heading();
            advance = bestMove.advance();
            sprint = bestMove.sprint();
        }
        Vec3 predicted = now.add(velocity.scale(1.4)).add(axis.scale(Math.min(0.32,remaining)));
        if (!PushRoute.sweep(this::free,now,predicted,false)) {
            // Stop adding impulse and replan from the settled position. A blocked
            // continuation does not imply that the entity is trapped.
            if (velocity.horizontalDistance() < 0.01)
                return end("Ошибка #push: нет безопасного продолжения толчка.");
            route = null;
            return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
        }
        if (advance && !walkable(move)) {
            if (plan.contact() || side == 0) return end("Перед игроком препятствие или край.");
            side *= -1;
            move = approach(ctx.player().position(), now, goal, velocity, radius, side).move();
            if (!walkable(move)) return end("Не удалось обойти цель.");
        }
        var step=LocalSteering.contact(move,ctx.player().getYRot(),advance,plan.contact());
        step.apply(baritone,sprint);
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }
}
