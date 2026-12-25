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

package baritone.expedition;

import baritone.Baritone;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.RotationUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

import java.util.LinkedHashSet;
import java.util.Set;

final class Depot {
    private final Baritone baritone;
    private final IPlayerContext ctx;
    private BlockPos chest;
    private Block block;
    private final Set<Item> unload = new LinkedHashSet<>();
    private boolean automatic;
    private boolean active;
    private int waiting;
    private int elapsed;
    private int cooldown;
    private int delay;
    private ChestMenu opened;
    private int lastSlot = -1;
    private int previousCount;
    private int moved;
    private String receipt = "";
    private boolean tookFood;
    private boolean tookTool;
    private int equippedSlot = -1;
    private boolean completed;
    private String failure;

    Depot(Baritone baritone) {
        this.baritone = baritone;
        ctx = baritone.getPlayerContext();
    }

    boolean inMenu() { return waiting > 0; }

    String receipt() { return receipt; }
    boolean completed() { return completed; }
    boolean active() { return active; }
    String failure() { return failure; }

    String command(String[] args) {
        if (args.length == 0 || args.length == 1 && args[0].equals("status")) {
            return "Склад " + (chest == null ? "не задан" : "привязан") + ", авто " + automatic
                    + ", разгрузка " + unload + (failure == null ? "" : ", " + failure);
        }
        if (args.length == 1 && args[0].equals("off")) {
            stop();
            automatic = false;
            return "Автосервис выключен.";
        }
        if (active) throw new IllegalArgumentException("Сначала завершите рейс или выполните #depot off.");
        if (args.length == 1 && args[0].equals("bind")) {
            BlockPos pos = ctx.getSelectedBlock().orElseThrow(() -> new IllegalArgumentException("Наведитесь на сундук или бочку."));
            Block selected = ctx.world().getBlockState(pos).getBlock();
            if (selected != Blocks.CHEST && selected != Blocks.BARREL) throw new IllegalArgumentException("Подходит обычный сундук или бочка.");
            reset();
            chest = pos.immutable();
            block = selected;
            return "Склад привязан до смены мира. Настройте #depot store и #depot auto.";
        }
        if (chest == null) throw new IllegalArgumentException("Сначала выполните #depot bind.");
        if (args[0].equals("store")) {
            Set<Item> items = new LinkedHashSet<>();
            for (int i = 1; i < args.length; i++) {
                Identifier id = Identifier.tryParse(args[i]);
                Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
                if (item == null || item == Items.AIR || item.getDefaultInstance().isDamageableItem()
                        || food(item.getDefaultInstance())) throw new IllegalArgumentException("Нельзя разгрузить " + args[i]);
                items.add(item);
            }
            unload.clear();
            unload.addAll(items);
            return "Разгружать только " + unload;
        }
        if (args.length == 1 && args[0].equals("auto")) {
            automatic = true;
            failure = null;
            cooldown = 0;
            return "Автосервис во время добычи включён.";
        }
        if (args.length == 1 && args[0].equals("run")) {
            start();
            return "Рейс на склад запрошен.";
        }
        throw new IllegalArgumentException("#depot bind | store [предметы] | auto | run | off | status");
    }

    void reset() {
        stop();
        automatic = false;
        chest = null;
        unload.clear();
    }

    void stop() {
        if (opened != null && ctx.player() != null && ctx.player().containerMenu == opened) ctx.player().closeContainer();
        active = false;
        opened = null;
        failure = null;
        moved = waiting = elapsed = delay = 0;
        lastSlot = equippedSlot = -1;
        completed = false;
        tookFood = tookTool = false;
        cooldown = 200;
    }

    void fail(String reason) {
        stop();
        failure = reason + " Проверьте склад, затем #depot run или #depot off.";
    }

    private void start() {
        if (ctx.player().containerMenu != ctx.player().inventoryMenu) throw new IllegalArgumentException("Сначала закройте контейнер.");
        stop();
        active = true;
    }

    static boolean food(ItemStack stack) {
        return stack.is(Items.BREAD) || stack.is(Items.COOKED_BEEF) || stack.is(Items.COOKED_PORKCHOP)
                || stack.is(Items.BAKED_POTATO) || stack.is(Items.GOLDEN_CARROT) || stack.is(Items.COOKED_CHICKEN);
    }

    private boolean usable(ItemStack stack) {
        int reserve = Baritone.settings().itemSaver.value ? Math.max(12, Baritone.settings().itemSaverThreshold.value) : 12;
        return stack.is(ItemTags.PICKAXES) && stack.getMaxDamage() - stack.getDamageValue() > reserve
                && baritone.getMineProcess().canHarvestTargets(stack);
    }

    boolean needsPick() {
        return ctx.player().getInventory().getNonEquipmentItems().stream().noneMatch(this::usable);
    }

    private boolean needsFood() {
        return ctx.player().getInventory().getNonEquipmentItems().stream().noneMatch(Depot::food);
    }

    private int hotbarTarget() {
        int target = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = ctx.player().getInventory().getItem(i);
            if (usable(stack)) return -2;
            if (stack.is(ItemTags.PICKAXES) || stack.isEmpty() && target < 0) target = i;
        }
        return target;
    }

    private boolean wantsTool() {
        return !baritone.getMineProcess().isActive() || baritone.getMineProcess().needsPickaxe();
    }

    boolean checkAuto() {
        if (cooldown > 0) cooldown--;
        if (!automatic || active || failure != null || !baritone.getMineProcess().isActive()
                || ctx.player().containerMenu != ctx.player().inventoryMenu || ctx.minecraft().screen != null
                || baritone.getMineProcess().hasQuota()) return false;
        var player = ctx.player();
        int target = hotbarTarget();
        if (wantsTool() && !needsPick() && target != -2) {
            if (target < 0) {
                fail("Освободите ячейку на панели для кирки.");
                return false;
            }
            if (!player.inventoryMenu.getCarried().isEmpty()) return false;
            for (int i = 9; i < 36; i++) {
                if (usable(player.getInventory().getItem(i))) {
                    ctx.playerController().windowClick(player.inventoryMenu.containerId, i, target, ClickType.SWAP, player);
                    return true;
                }
            }
        }
        if (cooldown <= 0 && (wantsTool() && needsPick() || player.getInventory().getFreeSlot() < 0
                || player.getFoodData().getFoodLevel() <= 10 && needsFood())) start();
        return false;
    }

    GoalGetToBlock goal() { return new GoalGetToBlock(chest); }

    // Only accept a new vanilla chest menu immediately following our own interaction.
    void service() {
        var player = ctx.player();
        if (++elapsed > 240 || !ctx.world().getBlockState(chest).is(block)
                || player.distanceToSqr(chest.getX() + 0.5, chest.getY() + 0.5, chest.getZ() + 0.5) > 25) {
            fail("Склад недоступен.");
            return;
        }
        if (waiting == 0) {
            if (player.containerMenu != player.inventoryMenu || ctx.minecraft().screen != null || player.isShiftKeyDown()) return;
            var rotation = RotationUtils.reachable(ctx, chest);
            if (rotation.isEmpty()) return;
            baritone.getLookBehavior().updateTarget(rotation.get(), true);
            if (ctx.objectMouseOver() instanceof BlockHitResult hit && ctx.isLookingAt(chest)) {
                ctx.playerController().processRightClickBlock(player, ctx.world(), InteractionHand.MAIN_HAND, hit);
                waiting = 1;
            }
            return;
        }
        if (opened == null) {
            if (++waiting > 40) {
                fail("Склад не открылся.");
                return;
            }
            if (player.containerMenu == player.inventoryMenu) return;
            if (!(player.containerMenu instanceof ChestMenu menu) || (menu.getRowCount() != 3 && menu.getRowCount() != 6)) {
                fail("Неожиданное меню.");
                return;
            }
            opened = menu;
            delay = 5;
        }
        if (player.containerMenu != opened || !opened.getCarried().isEmpty()) {
            opened = null;
            fail("Обмен прерван.");
            return;
        }
        if (delay-- > 0) return;
        if (lastSlot >= 0 && opened.getSlot(lastSlot).getItem().getCount() >= previousCount) {
            fail("Предмет не переместился.");
            return;
        }
        if (lastSlot >= 0) {
            moved += previousCount - opened.getSlot(lastSlot).getItem().getCount();
            lastSlot = -1;
        }
        int slots = opened.getRowCount() * 9;
        // Only the main 27 inventory slots. Keep hotbar, named items and current mining drops.
        for (int i = slots; i < slots + 27; i++) {
            ItemStack stack = opened.getSlot(i).getItem();
            if (!stack.isEmpty() && unload.contains(stack.getItem())
                    && ItemStack.isSameItemSameComponents(stack, stack.getItem().getDefaultInstance())
                    && !baritone.getMineProcess().matches(stack)) {
                transfer(i);
                return;
            }
        }
        if (equippedSlot >= 0 && !usable(player.getInventory().getItem(equippedSlot))) {
            fail("Не удалось переместить кирку.");
            return;
        }
        if (player.getInventory().getFreeSlot() < 0 && automatic && baritone.getMineProcess().isActive()) {
            fail("Нет свободного места для пополнения.");
            return;
        }
        boolean missingTool = wantsTool() && !tookTool && needsPick();
        boolean missingFood = !tookFood && needsFood();
        for (int i = 0; i < slots; i++) {
            ItemStack stack = opened.getSlot(i).getItem();
            if (missingTool && usable(stack)) {
                tookTool = true;
                transfer(i);
                return;
            }
        }
        for (int i = 0; i < slots; i++) {
            if (missingFood && food(opened.getSlot(i).getItem())) {
                tookFood = true;
                transfer(i);
                return;
            }
        }
        if (automatic && baritone.getMineProcess().isActive() && (wantsTool() && needsPick()
                || player.getFoodData().getFoodLevel() <= 10 && needsFood())) {
            fail("Не хватает запасов.");
            return;
        }
        if (tookTool || automatic && baritone.getMineProcess().isActive()) {
            int target = hotbarTarget();
            if (wantsTool() && target != -2 && !needsPick()) {
                if (target < 0) {
                    fail("Освободите ячейку на панели для кирки.");
                    return;
                }
                for (int i = slots; i < slots + 27; i++) {
                    if (usable(opened.getSlot(i).getItem())) {
                        ctx.playerController().windowClick(opened.containerId, i, target, ClickType.SWAP, player);
                        equippedSlot = target;
                        lastSlot = -1;
                        delay = 4;
                        return;
                    }
                }
            }
        }
        receipt = "Обслуживание завершено. Перемещено предметов " + moved
                + (needsPick() ? ". Запасной кирки нет" : "") + (needsFood() ? ". Нет подходящей еды" : "");
        stop();
        completed = true;
    }

    private void transfer(int slot) {
        lastSlot = slot;
        previousCount = opened.getSlot(slot).getItem().getCount();
        ctx.playerController().windowClick(opened.containerId, slot, 0, ClickType.QUICK_MOVE, ctx.player());
        delay = 4;
    }
}
