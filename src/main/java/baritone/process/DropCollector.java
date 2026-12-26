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
    private int clock, since, nextDiscard;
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
        since = clock = nextDiscard = 0;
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
        pending.entrySet().removeIf(entry -> {
            boolean found = false;
            for (var item : ctx.world().getEntitiesOfClass(ItemEntity.class, new AABB(entry.getKey()).inflate(1.25))) {
                if (!item.isAlive() || item.tickCount > 20 || item.getItem().isEmpty()) continue;
                var stack = item.getItem();
                if (filter.has(stack)) found = true;
                if (fits(stack) || makeRoom(stack, filter)) drops.put(item.getUUID(), item);
            }
            return found || entry.getValue() <= clock;
        });
        drops.values().removeIf(item -> !item.isAlive() || !fits(item.getItem()));
        if (!busy()) {
            collecting = false;
            route = null;
        }
    }

    PathingCommand collect(boolean failed) {
        if (!busy()) return null;
        if (!collecting) {
            collecting = true;
            since = clock;
        }
        if (failed || clock - since > 140) {
            bot.getPathingBehavior().logDirect("Не удалось подобрать предметы. Проверьте свободные слоты и доступ к добыче.");
            reset();
            return null;
        }
        ItemEntity nearest = drops.values().stream().min(Comparator.comparingDouble(ctx.player()::distanceToSqr)).orElse(null);
        if (nearest == null || ctx.player().distanceToSqr(nearest) < 0.8) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        BlockPos at = nearest.blockPosition();
        if (route == null || !route.goal.isInGoal(at)) {
            bot.getPathingBehavior().cancelSegmentIfSafe();
            route = new PathingCommandContext(new GoalBlock(at), PathingCommandType.SET_GOAL_AND_PATH,
                    new CalculationContext(bot, true, true));
        }
        return route;
    }
}
