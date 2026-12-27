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

import baritone.api.utils.IPlayerContext;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.InteractionHand;

public final class GameAccess {
    private GameAccess() {}
    public static boolean swinging(LivingEntity entity) { return entity.swinging; }
    public static boolean screen(IPlayerContext ctx) { return ctx.minecraft().screen != null; }
    public static void swing(LivingEntity entity) { entity.swing(InteractionHand.MAIN_HAND); }
    public static java.util.stream.Stream<ItemStack> contents(ItemContainerContents values) {
        return values.stream().filter(stack -> !stack.isEmpty());
    }
    public static void transfer(IPlayerContext ctx, int slot) {
        var player=ctx.player();
        ctx.playerController().windowClick(player.containerMenu.containerId,slot,0,ClickType.QUICK_MOVE,player);
    }
}
