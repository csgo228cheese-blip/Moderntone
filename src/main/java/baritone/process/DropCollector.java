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
import static baritone.api.pathing.movement.ActionCosts.COST_INF;
import baritone.pathing.path.LocalSteering;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.pathing.movement.MovementHelper;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.PathingCommandContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Track the actual entities spawned at broken blocks, including drops different from the block item. */
final class DropCollector {
    private final Baritone bot;
    private final IPlayerContext ctx;
    private final Map<BlockPos, Integer> pending = new HashMap<>();
    private final Map<UUID, ItemEntity> drops = new LinkedHashMap<>();
    private final Map<UUID, Integer> deferred = new HashMap<>();
    private ItemEntity target;
    private BlockPos destination;
    private double bestDistance;
    private int clock, idle, nextDiscard;
    private boolean alternate;
    private int jumps, nextJump;
    private final Set<BlockPos> missedStances=new HashSet<>();
    private boolean collecting;
    private PathingCommand route;

    DropCollector(Baritone bot) {
        this.bot = bot;
        ctx = bot.getPlayerContext();
    }

    void reset() {
        pending.clear();
        drops.clear();
        collecting = false;
        route = null;
        deferred.clear();
        target = null;
        clock = nextDiscard = 0;
    }

    void broken(BlockPos pos) {
        if (!Baritone.settings().mineScanDroppedItems.value || ctx.player().isCreative()) return;
        int wait = (int) Math.clamp(Baritone.settings().mineDropLoiterDurationMSThanksLouca.value / 50, 12, 100);
        pending.put(pos, clock + wait);
    }

    boolean collecting() { return collecting; }

    boolean busy() { return !drops.isEmpty() || !pending.isEmpty(); }

    int expected(BlockOptionalMetaLookup filter) {
        int seen = drops.values().stream().map(ItemEntity::getItem).filter(filter::has)
                .mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
        return Math.max(pending.size(), seen);
    }

    boolean available(ItemEntity item) {
        return item.isAlive() && !deferred.containsKey(item.getUUID()) && fits(item.getItem());
    }

    boolean fits(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var inv = ctx.player().getInventory();
        return inv.getFreeSlot() >= 0 || inv.getSlotWithRemainingSpace(stack) >= 0;
    }

    private boolean makeRoom(ItemStack wanted, BlockOptionalMetaLookup filter) {
        var settings = Baritone.settings();
        var player = ctx.player();
        var menu = player.inventoryMenu;
        var trash = settings.mineTrash.value;
        if (!settings.autoDiscard.value || trash.isEmpty() || clock < nextDiscard
                || !filter.has(wanted) || trash.contains(wanted.getItem())
                || ctx.minecraft().screen != null || player.containerMenu != menu
                || !menu.getCarried().isEmpty() || player.isUsingItem()) return false;
        var stacks = player.getInventory().getNonEquipmentItems();
        int slot = -1;
        for (int i = 9; i < stacks.size(); i++) {
            var stack = stacks.get(i);
            if (!stack.isStackable() || filter.has(stack) || !trash.contains(stack.getItem())
                    || !ItemStack.isSameItemSameComponents(stack, stack.getItem().getDefaultInstance())) continue;
            if (slot < 0 || stack.getCount() < stacks.get(slot).getCount()) slot = i;
        }
        if (slot < 0) return false;
        nextDiscard = clock + 40;
        bot.getPathingBehavior().logDirect("Освобождаю слот для добычи, выбрасываю " + stacks.get(slot));
        ctx.playerController().windowClick(menu.containerId, slot, 1, ClickType.THROW, player);
        return fits(wanted);
    }

    void observe(BlockOptionalMetaLookup filter) {
        clock++;
        if (!Baritone.settings().mineScanDroppedItems.value) {
            reset();
            return;
        }
        deferred.values().removeIf(until -> until <= clock);
        pending.entrySet().removeIf(entry -> {
            boolean found = false;
            for (var item : ctx.world().getEntitiesOfClass(ItemEntity.class, new AABB(entry.getKey()).inflate(1.25))) {
                if (!item.isAlive() || deferred.containsKey(item.getUUID())) continue;
                var stack = item.getItem();
                // Merging with an older entity does not reset its age.
                if (!filter.has(stack)) continue;
                found = true;
                if (fits(stack) || makeRoom(stack, filter)) drops.put(item.getUUID(), item);
            }
            return found || entry.getValue() <= clock;
        });
        // A delayed spawn, merged stack or a drop from a path-clearing break can
        // appear after the original block's observation window has closed.
        if (clock % 5 == 1 && !ctx.player().isCreative()) {
            for (var item : ctx.world().getEntitiesOfClass(ItemEntity.class,ctx.player().getBoundingBox().inflate(3))) {
                if (filter.has(item.getItem()) && available(item)) drops.put(item.getUUID(),item);
            }
        }
        drops.values().removeIf(item -> !item.isAlive() || !fits(item.getItem()));
        if (target != null && drops.get(target.getUUID()) != target) {
            target = null;
            route = null;
        }
        if (!busy()) {
            collecting = false;
            route = null;
        }
    }

    static boolean jumpIntersects(AABB body,AABB item,double rise) {
        var reach=body.inflate(1,0.5,1);
        return !reach.intersects(item) && item.minY>=reach.maxY && reach.move(0,rise,0).intersects(item);
    }

    private boolean jumpForDrop() {
        var player=ctx.player();
        if (jumps>=2 || clock<nextJump || !player.onGround() || player.isInWater()
                || player.isPassenger() || player.getDeltaMovement().horizontalDistance()>0.065) return false;
        var box=player.getBoundingBox();
        if (!jumpIntersects(box,target.getBoundingBox(),1.24)
                || !ctx.world().noCollision(player,box.expandTowards(0,1.26,0))
                || bot.expedition().unsafeShortcut(ctx.playerFeet())) return false;
        bot.getPathingBehavior().cancelSegmentIfSafe();
        bot.getInputOverrideHandler().clearAllKeys();
        bot.getInputOverrideHandler().setInputForceState(baritone.api.utils.input.Input.JUMP,true);
        route=null;
        nextJump=clock+16;
        jumps++;
        return true;
    }

    private PathingCommand approach(BlockPos at) {
        // Use the same pickup volume as Player.aiStep, projected onto walkable feet positions.
        List<GoalBlock> goals = new ArrayList<>();
        boolean clear=alternate && Baritone.settings().allowBreak.value;
        var seal=bot.expedition().protectedSeal();
        var context=new CalculationContext(bot,true,true) {
            @Override public double breakCostMultiplierAt(int x,int y,int z,net.minecraft.world.level.block.state.BlockState state) {
                // Allow local access cuts only. Never bridge, excavate the floor or cut containers.
                if (!clear || seal!=null && seal.equals(new BlockPos(x,y,z)) || state.hasBlockEntity() || y<Math.min(at.getY()-1,originY)
                        || Math.abs(x-at.getX())>2 || Math.abs(z-at.getZ())>2 || y>at.getY()+2
                        || isPossiblyProtected(x,y,z)) return COST_INF;
                return 3;
            }
            private final int originY=ctx.playerFeet().getY();
        };
        {
            var volume = ctx.player().getBoundingBox().inflate(1, 0.5, 1).move(ctx.player().position().scale(-1));
            for (var cursor : BlockPos.betweenClosed(at.offset(-1,-3,-1), at.offset(1,1,1))) {
                BlockPos p = cursor.immutable();
                if (p.equals(ctx.playerFeet()) || missedStances.contains(p) || !ctx.world().hasChunkAt(p)) continue;
                var reach=volume.move(p.getX()+0.5,p.getY(),p.getZ()+0.5);
                var item=target.getBoundingBox();
                if (!reach.intersects(item) && !(item.minY>=reach.maxY && reach.move(0,1.24,0).intersects(item)
                        && ctx.world().isEmptyBlock(p.above(2)) && ctx.world().isEmptyBlock(p.above(3)))) continue;
                if (!clear && (!ctx.world().isEmptyBlock(p) || !ctx.world().isEmptyBlock(p.above()))
                        || !MovementHelper.canWalkOn(ctx,p.below())
                        || MovementHelper.avoidWalkingInto(ctx.world().getBlockState(p.below()))) continue;
                goals.add(new GoalBlock(p));
            }
        }
        destination = at;
        bot.getPathingBehavior().cancelSegmentIfSafe();
        return new PathingCommandContext(goals.isEmpty() ? new GoalBlock(at)
                : new GoalComposite(goals.toArray(GoalBlock[]::new)), PathingCommandType.SET_GOAL_AND_PATH,
                context);
    }

    PathingCommand collect(boolean failed) {
        if (!busy()) return null;
        collecting = true;
        if (target == null) {
            target = drops.values().stream().min(Comparator.comparingDouble(ctx.player()::distanceToSqr)).orElse(null);
            if (target == null) return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            alternate = false;
            jumps=nextJump=0;
            missedStances.clear();
            bestDistance = Double.POSITIVE_INFINITY;
            idle = 0;
        }
        double distance = ctx.player().distanceTo(target);
        if (distance < bestDistance - 0.1) {
            bestDistance = distance;
            idle = 0;
        }
        boolean touching = ctx.player().getBoundingBox().inflate(1,0.5,1).intersects(target.getBoundingBox());
        // The transition out of path execution may consume the first jump input.
        // Retry based on ground contact instead of waiting through an imaginary flight.
        if (nextJump>clock && nextJump-clock<=13 && ctx.player().onGround()) nextJump=clock;
        if (!touching && (jumpForDrop() || clock<nextJump))
            return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
        boolean sameRoute = route != null && target.blockPosition().equals(destination);
        boolean missed = sameRoute && !touching && route.goal.isInGoal(ctx.playerFeet());
        if (missed) {
            route=null;
            if (missedStances.size()<5 && missedStances.add(ctx.playerFeet().immutable())) return approach(target.blockPosition());
        }
        if (++idle > 100 || (sameRoute && failed && !touching) || missed) {
            route = null;
            if (alternate || touching) {
                bot.getPathingBehavior().logDirect((touching ? "Нет подтверждения подбора " : "Нет пути к предмету ")
                        + target.getItem() + " в " + target.blockPosition().toShortString());
                deferred.put(target.getUUID(), clock + 40);
                drops.remove(target.getUUID());
                target = null;
                collecting = busy();
                return collecting ? new PathingCommand(null, PathingCommandType.REQUEST_PAUSE) : null;
            }
            alternate = true;
            idle = 0;
        }
        if (touching) {
            route = null;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (!alternate && idle<20 && distance<3.15) {
            var box=ctx.player().getBoundingBox().inflate(1,0.5,1);
            var item=target.getBoundingBox();
            if (box.maxY>item.minY && box.minY<item.maxY) {
                // Aim for the nearest point inside the pickup volume, not the item centre.
                double dx=target.getX()-ctx.player().getX(), dz=target.getZ()-ctx.player().getZ();
                double reach=ctx.player().getBbWidth()/2.0+0.85;
                var goal=ctx.player().position().add(dx-Math.clamp(dx,-reach,reach),0,dz-Math.clamp(dz,-reach,reach));
                var step=LocalSteering.near(bot,ctx,goal);
                if (step!=null && (step.ticks()>0 || ctx.player().getDeltaMovement().horizontalDistance()>0.03)) {
                    if (route!=null) bot.getPathingBehavior().cancelSegmentIfSafe();
                    route=null;
                    step.apply(bot,false);
                    return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
                }
            }
        }
        if (route == null || !sameRoute) route = approach(target.blockPosition());
        return route;
    }
}
