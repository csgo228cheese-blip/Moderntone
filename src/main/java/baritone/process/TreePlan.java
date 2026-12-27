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
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.path.LocalSteering;
import baritone.pathing.path.MotionForecast;
import baritone.utils.PathingCommandContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** A 2x2 trunk is both the resource and the staircase. Preserve every tread until the return trip. */
final class TreePlan {
    enum Kind { CUT, WALK, SUPPORT }
    record Step(Kind kind, BlockPos pos) {}
    private static final int[] X = {0, 1, 1, 0}, Z = {0, 0, 1, 1};
    private final Deque<Step> steps;
    private final Block wood;
    private final Baritone bot;
    private final IPlayerContext ctx;
    private int age, retries;
    private PathingCommand route;
    private boolean failed;
    private final BlockPos base;
    private final int top;
    private boolean descending;
    private double anchorX, anchorZ;
    private int lastFloor;

    private TreePlan(Baritone bot, Block wood, Deque<Step> steps, BlockPos base, int height) {
        this.base = base;
        this.top = base.getY() + height - 2;
        this.bot = bot;
        ctx = bot.getPlayerContext();
        this.wood = wood;
        this.steps = steps;
    }

    private static BlockPos at(BlockPos base, int corner, int level) {
        return base.offset(X[corner & 3], level, Z[corner & 3]);
    }

    static Deque<Step> spiral(BlockPos base, int height, int start, int direction) {
        Deque<Step> plan = new ArrayDeque<>();
        Set<BlockPos> cleared = new HashSet<>();
        for (int level = 0; level <= height - 2; level++) {
            BlockPos foot = at(base, start + direction * level, level);
            if (level != 0) plan.add(new Step(Kind.SUPPORT, foot.below()));
            for (int j = 0; j < 3 && level + j < height; j++) {
                BlockPos p = foot.above(j);
                if (cleared.add(p)) plan.add(new Step(Kind.CUT, p));
                if (j == 1) plan.add(new Step(Kind.WALK, foot));
            }
        }
        for (int level = height - 1; level >= 0; level--) {
            int corner = start + direction * Math.min(level, height - 2);
            if (level < height - 2) plan.add(new Step(Kind.WALK, at(base, corner, level)));
            for (int offset : new int[]{0, 1, -1, 2}) {
                BlockPos p = at(base, corner + offset, level);
                if (cleared.add(p)) plan.add(new Step(Kind.CUT, p));
            }
        }
        return plan;
    }

    static TreePlan discover(Baritone bot, BlockOptionalMetaLookup filter, List<BlockPos> candidates) {
        var ctx = bot.getPlayerContext();
        var world = ctx.world();
        BlockPos feet = ctx.playerFeet();
        Set<BlockPos> seen = new HashSet<>();
        double lowest = Double.POSITIVE_INFINITY;
        TreePlan best = null;
        for (BlockPos near : candidates) {
            if (near.getY() != feet.getY() || near.distSqr(feet) > 20 || !world.hasChunkAt(near)) continue;
            var state = world.getBlockState(near);
            if (!state.is(BlockTags.LOGS) || !filter.has(state)) continue;
            Block wood = state.getBlock();
            for (int corner = 0; corner < 4; corner++) {
                BlockPos base = near.offset(-X[corner], 0, -Z[corner]);
                if (!seen.add(base)) continue;
                int height = 0;
                for (; height < 64; height++) {
                    int logs = 0;
                    for (int j = 0; j < 4; j++) {
                        var block = world.getBlockState(at(base, j, height));
                        if (block.is(wood) && filter.has(block)) logs++;
                        else if (!block.isAir()) { logs = 0; break; }
                    }
                    if (logs < 3) break;
                }
                if (height < 5 || height == 64) continue;
                for (int start = 0; start < 4; start++) {
                    BlockPos entry = at(base, start, 0);
                    if (!MovementHelper.canWalkOn(ctx, entry.below()) || world.getBlockState(entry.below()).is(wood)) continue;
                    if (!world.isEmptyBlock(entry) && RotationUtils.reachable(ctx, entry).isEmpty()) continue;
                    if (!world.isEmptyBlock(entry.above()) && RotationUtils.reachable(ctx, entry.above()).isEmpty()) continue;
                    for (int direction : new int[]{1, -1}) {
                        var plan = spiral(base, height, start, direction);
                        long missing = plan.stream().filter(s -> s.kind == Kind.SUPPORT && world.isEmptyBlock(s.pos)).count();
                        if (missing > 0 && !Baritone.settings().allowPlace.value) continue;
                        double cost = entry.distSqr(feet) + missing * 30 + height * 0.1;
                        if (cost < lowest) {
                            lowest = cost;
                            best = new TreePlan(bot, wood, plan, base, height);
                        }
                    }
                }
            }
        }
        return best;
    }

    boolean failed() { return failed; }

    private PathingCommand abort(String reason) {
        bot.getPathingBehavior().logDirect("Остановил рубку. " + reason);
        failed = true;
        return null;
    }

    PathingCommand tick(MiningSession session, BlockOptionalMetaLookup filter, List<BlockPos> excluded,
                        boolean calcFailed, boolean safe) {
        if (++age > 360) return abort("Ступень недоступна.");
        if (descending) return descend(session, filter, excluded, safe);
        if (calcFailed && route != null) {
            if (++retries > 2) return abort("Нет пути на ступень " + steps.getFirst().pos);
            route = null;
        }
        while (!steps.isEmpty()) {
            Step next = steps.getFirst();
            BlockPos p = next.pos;
            if (!ctx.world().hasChunkAt(p)) return abort("Ствол вне загруженного мира.");
            var state = ctx.world().getBlockState(p);
            if (next.kind == Kind.WALK) {
                if (p.getY() == top - 1 && ctx.playerFeet().getY() == top && safe && ctx.player().onGround()
                        && session.target() == null && continuousLanding()) {
                    // Keep all four top faces inside the footprint. Offset the eyes slightly
                    // from the seam so that switching quadrants needs only a small yaw change.
                    descending = true;
                    route = null;
                    bot.getPathingBehavior().cancelSegmentIfSafe();
                    var pos = ctx.player().position();
                    anchorX = base.getX() + 1 + Math.copySign(0.155, pos.x - base.getX() - 1);
                    anchorZ = base.getZ() + 1 + Math.copySign(0.155, pos.z - base.getZ() - 1);
                    lastFloor = top;
                    return pause();
                }
                if (!MovementHelper.canWalkOn(ctx, p.below())) return abort("Утрачена опора.");
                if (!ctx.playerFeet().equals(p) || !ctx.player().onGround() || !safe) {
                    if (route == null) {
                        // A locally broken log can reappear when the server confirms the step.
                        // Recheck the whole jump clearance before starting a walking-only search.
                        if (age < 3) return pause();
                        BlockPos feet = ctx.playerFeet();
                        List<BlockPos> clearance = p.getY() > feet.getY()
                                ? List.of(feet.above(2), p, p.above()) : List.of(p, p.above());
                        for (BlockPos cell : clearance) {
                            if (!ctx.world().getBlockState(cell).is(wood)) continue;
                            if (!safe || !ctx.player().onGround() || session.work(List.of(), filter, excluded, cell))
                                return pause();
                            return abort("Не удалось освободить проход " + cell);
                        }
                        bot.getPathingBehavior().cancelSegmentIfSafe();
                        route = new PathingCommandContext(new GoalBlock(p), PathingCommandType.SET_GOAL_AND_PATH,
                                new CalculationContext(bot, true, true));
                    }
                    return route;
                }
            } else if (next.kind == Kind.CUT && !state.isAir()) {
                if (!state.is(wood) || p.equals(ctx.playerFeet().below())) return abort("Ступень изменилась.");
                if (!safe || !ctx.player().onGround()) return pause();
                if (session.work(List.of(), filter, excluded, p)) return pause();
                return abort("Бревно недоступно с этой ступени.");
            } else if (next.kind == Kind.SUPPORT && !state.is(wood)) {
                if (!state.isAir() || !Baritone.settings().allowPlace.value || !repair(p))
                    return abort("Нет безопасной опоры или бревна для ступени.");
                return pause();
            }
            steps.removeFirst();
            age = retries = 0;
            route = null;
        }
        return null;
    }

    private boolean continuousLanding() {
        for (int y = top - 1; y >= base.getY() - 1; y--) {
            if (!landing(y)) return false;
        }
        for (int i = 0; i < 4; i++) {
            var p = at(base, i, top - base.getY());
            if (!ctx.world().isEmptyBlock(p) || !ctx.world().isEmptyBlock(p.above())) return false;
        }
        return true;
    }

    private boolean landing(int y) {
        boolean solid = false;
        for (int i = 0; i < 4; i++) {
            var p = at(base, i, y - base.getY());
            if (!ctx.world().hasChunkAt(p)) return false;
            var state = ctx.world().getBlockState(p);
            if (state.isAir()) continue;
            if (y >= base.getY() ? !state.is(wood) : state.is(wood) || !MovementHelper.canWalkOn(ctx, p)
                    || MovementHelper.avoidWalkingInto(state) || !state.isCollisionShapeFullBlock(ctx.world(), p)) return false;
            solid = true;
        }
        return solid;
    }

    // Bound the angular spread of adjacent faces when the eyes are almost above the seam.
    static double seamInset(double distance) {
        return Math.clamp(distance*0.09,0.009,0.034);
    }

    private PathingCommand descend(MiningSession session, BlockOptionalMetaLookup filter, List<BlockPos> excluded, boolean safe) {
        var player = ctx.player();
        if (!safe || !player.onGround()) return pause();
        int floor = ctx.playerFeet().getY() - 1;
        if (floor < base.getY()) return null;
        if (floor != lastFloor) {
            lastFloor = floor;
            age = 0;
        }
        if (!landing(floor - 1)) return abort("Под стволом пропала безопасная опора.");
        var pos = player.position();
        var velocity = player.getDeltaMovement();
        double cx = base.getX() + 1, cz = base.getZ() + 1;
        double margin = player.getBbWidth() / 2 - 0.055;
        double distance=Math.hypot(pos.x-cx,pos.z-cz);
        if (Math.abs(pos.x-cx)>margin || Math.abs(pos.z-cz)>margin || distance<0.10) {
            if (session.target()!=null || floor!=top-1) return abort("Игрок сместился с опоры.");
            // Account for coast before committing to a stance. A tiny eccentricity gives
            // a stable azimuth while the bounding box still overlaps all four quadrants.
            var delta=new Vec3(anchorX-pos.x,0,anchorZ-pos.z);
            if (distance<0.10 && velocity.horizontalDistance()<0.006) delta=delta.normalize().scale(0.22);
            var ground=MotionForecast.surface(ctx,ctx.playerFeet());
            var step=LocalSteering.choose(delta,velocity,player.getYRot(),ground,
                    d->Math.abs(pos.x+d.x-cx)<0.84 && Math.abs(pos.z+d.z-cz)<0.84);
            if ((step==null || step.ticks()==0) && velocity.horizontalDistance()<0.006 && distance>=0.10) {
                // A full tap may overshoot the preferred anchor. Approach the middle instead.
                step=LocalSteering.choose(new Vec3(cx-pos.x,0,cz-pos.z),velocity,player.getYRot(),ground,
                        d->Math.abs(pos.x+d.x-cx)<0.84 && Math.abs(pos.z+d.z-cz)<0.84);
            }
            if (step!=null && step.ticks()>0) step.apply(bot,false);
            return pause();
        }
        if (velocity.horizontalDistance() > 0.006) return pause();
        double inset=seamInset(distance);
        BlockPos best = null;
        Rotation aim = null;
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            var p = at(base, i, floor - base.getY());
            if (!ctx.world().getBlockState(p).is(wood)) continue;
            if (session.target() != null && !p.equals(session.target())) continue;
            Vec3 point = new Vec3(cx + (2 * X[i] - 1) * inset, floor + 1, cz + (2 * Z[i] - 1) * inset);
            var face = RotationUtils.reachableOffset(ctx, p, point, ctx.playerController().getBlockReachDistance(), false);
            if (face.isEmpty()) continue;
            double turn = Math.abs(Rotation.normalizeYaw(face.get().getYaw() - player.getYRot()));
            if (turn < least) {
                least = turn;
                best = p;
                aim = face.get();
            }
        }
        if (best == null) return pause(); // wait for gravity or a server block update
        if (!session.descend(filter, excluded, best, aim)) return abort("Недоступно бревно под ногами.");
        return pause();
    }

    private PathingCommand pause() { return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE); }

    // Only borrow wood for a missing tread already scheduled for removal on descent.
    private boolean repair(BlockPos p) {
        if (!bot.getInventoryBehavior().throwaway(true, s -> s.getItem() instanceof BlockItem item
                && item.getBlock() == wood && !s.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME))) return age < 20;
        if (!ctx.player().getMainHandItem().is(wood.asItem())) return age < 25;
        for (Direction side : Direction.values()) {
            BlockPos support = p.relative(side);
            if (!MovementHelper.canPlaceAgainst(ctx, support)) continue;
            Vec3 hit = Vec3.atCenterOf(p).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
            var rotation = RotationUtils.reachableOffset(ctx, support, hit, ctx.playerController().getBlockReachDistance(), false);
            if (rotation.isEmpty()) continue;
            bot.getLookBehavior().updateTarget(rotation.get(), true);
            if (ctx.objectMouseOver() instanceof BlockHitResult trace && trace.getType() == HitResult.Type.BLOCK
                    && trace.getBlockPos().relative(trace.getDirection()).equals(p)) {
                bot.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
            }
            return true;
        }
        return false;
    }
}
