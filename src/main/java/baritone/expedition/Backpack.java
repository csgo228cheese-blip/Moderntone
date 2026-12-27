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
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.GameAccess;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.phys.*;
import java.util.*;
import net.minecraft.world.entity.item.ItemEntity;

/** Use the actual container component as the index. Refresh on stack replacement and after retrieval. */
final class Backpack {
    private final Baritone bot;
    private final IPlayerContext ctx;
    private enum Phase { PLACE, ACK, OPEN, WAIT, MOVE, VERIFY, BREAK, PICKUP, SETTLE }
    private Phase phase;
    private Item item;
    private ItemStack box;
    private int hotbar,original,elapsed,wait,slot,prior,cooldown,transferred,priorBoxes,opened;
    private ItemContainerContents expected;
    private boolean take;
    private int placementTick, placementAttempts;
    private BlockPos at;
    private ShulkerBoxMenu menu;
    private String result="";
    private final Map<Integer,List<ItemStack>> known=new LinkedHashMap<>();
    private final Map<Integer,ItemContainerContents> snapshots=new HashMap<>();

    Backpack(Baritone bot) { this.bot=bot; ctx=bot.getPlayerContext(); }
    private boolean shulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && b.getBlock() instanceof ShulkerBoxBlock;
    }
    void refresh() {
        var inv=ctx.player().getInventory();
        for(int i=0;i<36;i++) {
            var stack=inv.getItem(i);
            if (!shulker(stack)) { known.remove(i); snapshots.remove(i); continue; }
            var contents=stack.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY);
            if (snapshots.put(i,contents)!=contents) known.put(i,GameAccess.contents(contents).toList());
        }
    }
    boolean active() { return phase!=null; }
    boolean inMenu() { return menu!=null || phase==Phase.WAIT; }
    String status() { return active() ? "Шалкер "+phase+" "+at.toShortString() : result; }

    String command(String[] args) {
        refresh();
        if (args.length==1) return "Шалкеры по слотам "+known+". "+status();
        if (args.length!=3 || !Set.of("put","take").contains(args[1])) throw new IllegalArgumentException("#depot pack [put|take предмет]");
        var id=Identifier.tryParse(args[2]);
        var wanted=id==null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (wanted==null || wanted==Items.AIR || shulker(wanted.getDefaultInstance())) throw new IllegalArgumentException("Недопустимый предмет");
        if (!start(wanted,args[1].equals("take"))) throw new IllegalArgumentException("Проверьте шалкер, свободное место, разрешения на установку и добычу.");
        return status();
    }

    void auto(int tick) {
        if (active() || !Baritone.settings().useShulkerBackpacks.value || tick<cooldown
                || !bot.getMineProcess().isActive() || bot.getMineProcess().hasQuota()) return;
        cooldown=tick+30;
        refresh();
        var inv=ctx.player().getInventory();
        if (inv.getFreeSlot()<0) {
            for(int i=9;i<36;i++) {
                ItemStack stack=inv.getItem(i);
                if (stack.isStackable() && bot.getMineProcess().matches(stack) && start(stack.getItem(),false)) return;
            }
        }
    }
    private boolean accepts(ItemStack s) {
        return s.is(item) && !s.has(DataComponents.CUSTOM_NAME) && !shulker(s);
    }
    private boolean start(Item wanted,boolean withdraw) {
        var player=ctx.player();
        var inv=player.getInventory();
        if (active() || player.isCreative() || !player.onGround() || player.isUsingItem() || player.isInWater()
                || GameAccess.screen(ctx) || !Baritone.settings().allowPlace.value || !Baritone.settings().allowBreak.value
                || player.containerMenu!=player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()
                || withdraw && inv.getFreeSlot()<0 || !bot.getPathingBehavior().isSafeToCancel()) return false;
        item=wanted;
        take=withdraw;
        if (!take && inv.getNonEquipmentItems().subList(9,36).stream().noneMatch(this::accepts)) return false;
        for(var entry:known.entrySet()) {
            int index=entry.getKey();
            if (index>=9 && !Baritone.settings().allowInventory.value) continue;
            var list=entry.getValue();
            if (take ? list.stream().noneMatch(this::accepts) : list.size()>=27) continue;
            at=place();
            if (at==null) return false;
            original=inv.getSelectedSlot();
            hotbar=index<9 ? index : original;
            box=inv.getItem(index).copy();
            if (index>=9 && !bot.getInventoryBehavior().equipTool(index)) continue;
            if (!ItemStack.isSameItemSameComponents(inv.getItem(hotbar),box)) continue;
            elapsed=wait=transferred=opened=placementAttempts=0;
            result="";
            phase=Phase.PLACE;
            return true;
        }
        return false;
    }
    private BlockPos place() {
        for(var side:Direction.Plane.HORIZONTAL) {
            var p=ctx.playerFeet().relative(side);
            var world=ctx.world();
            if (world.hasChunkAt(p) && world.getWorldBorder().isWithinBounds(p)
                    && world.isEmptyBlock(p) && world.isEmptyBlock(p.above())
                    && world.getBlockState(p.below()).isCollisionShapeFullBlock(world,p.below())
                    && !world.getBlockState(p.below()).hasBlockEntity()
                    && !MovementHelper.avoidWalkingInto(world.getBlockState(p.below()))
                    && !ctx.player().getBoundingBox().intersects(new AABB(p))
                    && world.getEntities(ctx.player(),new AABB(p).expandTowards(0,1,0)).isEmpty()
                    && RotationUtils.reachableOffset(ctx,p.below(),Vec3.atBottomCenterOf(p),
                            ctx.playerController().getBlockReachDistance(),false).isPresent()) return p;
        }
        return null;
    }
    private void close() {
        if (menu!=null && ctx.player()!=null && ctx.player().containerMenu==menu) ctx.player().closeContainer();
        menu=null;
    }
    void interrupt() {
        if (active()) stop("Операция прервана на этапе "+phase+", проверьте позицию "+at.toShortString());
    }
    void reset() { interrupt(); known.clear(); snapshots.clear(); cooldown=0; }
    private void stop(String reason) {
        close();
        phase=null;
        result=reason;
        if (ctx.player()!=null) ctx.player().getInventory().setSelectedSlot(original);
        bot.getInputOverrideHandler().clearAllKeys();
        bot.getPathingBehavior().logDirect(reason);
    }
    private int freeSlots() {
        return (int)ctx.player().getInventory().getNonEquipmentItems().stream().filter(ItemStack::isEmpty).count();
    }
    private ItemContainerContents snapshot() {
        var stacks=new ArrayList<ItemStack>(27);
        for (int i=0;i<27;i++) stacks.add(menu.getSlot(i).getItem());
        return ItemContainerContents.fromItems(stacks);
    }
    void tick() {
        var player=ctx.player();
        var inv=player.getInventory();
        var input=bot.getInputOverrideHandler();
        input.clearAllKeys();
        if (++elapsed>280 || !ctx.world().hasChunkAt(at) || player.position().distanceToSqr(Vec3.atCenterOf(at))>14) {
            interrupt(); return;
        }
        if (wait>0) { wait--; return; }
        var state=ctx.world().getBlockState(at);
        boolean present=state.getBlock().asItem()==box.getItem();
        if (phase!=Phase.ACK && phase!=Phase.PLACE && phase!=Phase.PICKUP && phase!=Phase.SETTLE && phase!=Phase.BREAK && !present) {
            interrupt(); return;
        }
        if (menu!=null && (player.containerMenu!=menu || !menu.getCarried().isEmpty())) {interrupt();return;}
        switch (phase) {
            case PLACE -> {
                if (!state.isAir() || !ItemStack.isSameItemSameComponents(inv.getItem(hotbar),box)) { interrupt(); return; }
                inv.setSelectedSlot(hotbar);
                Vec3 hit=Vec3.atBottomCenterOf(at);
                bot.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(ctx.playerHead(),hit,ctx.playerRotations()),true);
                if (ctx.objectMouseOver() instanceof BlockHitResult b && b.getType()==HitResult.Type.BLOCK
                        && b.getBlockPos().equals(at.below()) && b.getDirection()==Direction.UP) {
                    // The crosshair may still refer to the previous camera frame. Use the same
                    // check as BlockPlaceHelper, after synchronising the newly selected slot.
                    var live=RayTraceUtils.rayTraceTowards(player,ctx.playerRotations(),ctx.playerController().getBlockReachDistance());
                    if (!(live instanceof BlockHitResult ray) || ray.getType()!=HitResult.Type.BLOCK
                            || !ray.getBlockPos().equals(at.below()) || ray.getDirection()!=Direction.UP) return;
                    ctx.playerController().syncHeldItem();
                    input.preferMainHand();
                    input.setInputForceState(Input.CLICK_RIGHT,true);
                    phase=Phase.ACK;
                    placementAttempts++;
                    placementTick=elapsed;
                    wait=4;
                }
            }
            case ACK -> {
                if (present && inv.getItem(hotbar).isEmpty()) phase=Phase.OPEN;
                else if (elapsed-placementTick>40) interrupt();
                else if (elapsed-placementTick>=10 && placementAttempts<3 && state.isAir()
                        && ItemStack.isSameItemSameComponents(inv.getItem(hotbar),box)) phase=Phase.PLACE;
            }
            case OPEN -> {
                if (player.containerMenu!=player.inventoryMenu || GameAccess.screen(ctx)) { interrupt(); return; }
                var rotation=RotationUtils.reachable(ctx,at);
                if (rotation.isEmpty()) {interrupt();return;}
                bot.getLookBehavior().updateTarget(rotation.get(),true);
                if (ctx.isLookingAt(at)) { input.setInputForceState(Input.CLICK_RIGHT,true); phase=Phase.WAIT; opened=elapsed; }
            }
            case WAIT -> {
                if (player.containerMenu instanceof ShulkerBoxMenu m) {menu=m; phase=Phase.MOVE; wait=5;}
                else if (player.containerMenu!=player.inventoryMenu || elapsed>180) interrupt();
                else if (elapsed-opened>20) phase=Phase.OPEN;
            }
            case MOVE -> {
                if (transferred==0 && !snapshot().equals(box.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY))) {
                    interrupt();
                    return;
                }
                int begin=take ? 0 : 27;
                for (int i=begin;i<begin+27;i++) {
                    var s=menu.getSlot(i).getItem();
                    if (!accepts(s)) continue;
                    if (take && freeSlots()<=1) break;
                    slot=i; prior=s.getCount();
                    GameAccess.transfer(ctx,i); phase=Phase.VERIFY; wait=4;
                    return;
                }
                recover();
            }
            case VERIFY -> {
                int delta=prior-menu.getSlot(slot).getItem().getCount();
                if (delta<=0) { recover(); return; }
                transferred+=delta; phase=Phase.MOVE;
            }
            case BREAK -> {
                if (state.isAir()) { phase=Phase.PICKUP; wait=6; return; }
                if (!present || !Baritone.settings().allowBreak.value || freeSlots()==0) {interrupt();return;}
                var rotation=RotationUtils.reachable(ctx,at);
                if (rotation.isEmpty()) {interrupt();return;}
                bot.getLookBehavior().updateTarget(rotation.get(),true);
                if (!MovementHelper.prepareTool(ctx,state)) return;
                if (ctx.isLookingAt(at)) input.holdMining(at);
            }
            case PICKUP -> {
                if (matchingBoxes()>priorBoxes) {
                    phase=Phase.SETTLE;
                    wait=5;
                    return;
                }
                for (var entity:ctx.world().getEntitiesOfClass(ItemEntity.class,new AABB(at).inflate(1.5))) {
                    if (!matches(entity.getItem())) continue;
                    Vec3 delta=entity.position().subtract(player.position()).multiply(1,0,1);
                    if (!player.onGround() || delta.lengthSqr()<0.16 || delta.lengthSqr()>4) return;
                    for (double d=0;d<=delta.length()+0.5;d+=0.2) {
                        var pos=BlockPos.containing(player.position().add(delta.normalize().scale(d)));
                        var floor=ctx.world().getBlockState(pos.below());
                        if (!floor.isCollisionShapeFullBlock(ctx.world(),pos.below())
                                || MovementHelper.avoidWalkingInto(floor)
                                || !ctx.world().isEmptyBlock(pos) || !ctx.world().isEmptyBlock(pos.above())) return;
                    }
                    var look=RotationUtils.calcRotationFromVec3d(ctx.playerHead(),ctx.playerHead().add(delta),ctx.playerRotations()).withPitch(40);
                    bot.getLookBehavior().updateTarget(look,false);
                    if (Math.cos(Math.toRadians(look.getYaw()-player.getYRot()))>0.95)
                        input.setInputForceState(Input.MOVE_FORWARD,true);
                    return;
                }
            }
            case SETTLE -> {
                refresh();
                if (matchingBoxes()>priorBoxes) stop("Шалкер возвращён. Перемещено "+transferred+" предметов.");
                else phase=Phase.PICKUP;
            }
        }
    }
    private boolean matches(ItemStack stack) {
        return stack.is(box.getItem())
                && expected.equals(stack.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY))
                && Objects.equals(box.get(DataComponents.CUSTOM_NAME),stack.get(DataComponents.CUSTOM_NAME));
    }
    private int matchingBoxes() {
        return (int) ctx.player().getInventory().getNonEquipmentItems().stream().filter(this::matches).count();
    }
    private void recover() {
        expected=snapshot();
        priorBoxes=matchingBoxes();
        close();
        phase=Phase.BREAK;
        wait=5;
    }
}
