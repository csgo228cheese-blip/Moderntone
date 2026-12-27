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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.*;

import java.util.List;
import java.util.function.Predicate;

/** Owns temporary hand selection and immediate defensive actions while a job is active. */
final class Survival {
    private final Baritone bot;
    private final IPlayerContext ctx;
    private int original = -1, selected = -1, eating, coverTicks, cooldown;
    private boolean using, defending;
    private InteractionHand foodHand=InteractionHand.MAIN_HAND;
    private int defendUntil, resumeAt;
    private BlockPos cover;
    private int arrowTime;
    private Vec3 arrow;
    private boolean piercing;
    private double blast;
    private int nextStrike,aimSince;

    void clearSense() {
        blast=0;
        arrow=null;
        piercing=false;
    }

    void sense(List<Threats.Contact> contacts) {
        arrowTime=Integer.MAX_VALUE;
        arrow=null;
        piercing=false;
        var p=ctx.player();
        for (var shot:ctx.world().getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class,
                p.getBoundingBox().inflate(32))) {
            if (shot.getOwner()==p || shot.getDeltaMovement().lengthSqr()<0.01) continue;
            int t=DangerModel.impact(shot.position(),shot.getDeltaMovement(),p.getBoundingBox(),p.getDeltaMovement(),this::occluded);
            if (t<arrowTime) { arrowTime=t; arrow=shot.position(); piercing=shot.getPierceLevel()>0; }
        }
        blast=0;
        for (var c:contacts) if (c.explosive() && c.distance(p.position())<=12)
            blast+=DangerModel.estimate(ctx,c.now().add(0,0.08,0),c.power());
    }

    String assessment() {
        return "Взрыв ≈ "+Math.round(blast)+" HP"+(arrow==null ? "" : ", стрела через "+arrowTime+" т.");
    }

    boolean confined(Threats.Contact enemy) {
        var p=ctx.player();
        if (!p.onGround() || p.isInWater() || arrow!=null || blast>0 || enemy.explosive() || enemy.ranged()
                || Math.abs(enemy.now().y-p.getY())>0.85 || enemy.distance(p.position())>6.6) return false;
        var forward=enemy.now().subtract(p.position()).multiply(1,0,1).normalize();
        if (Math.max(Math.abs(forward.x),Math.abs(forward.z))<0.91) return false;
        var side=Math.abs(forward.z)>Math.abs(forward.x) ? Direction.EAST : Direction.NORTH;
        var at=ctx.playerFeet();
        var next=at.relative(side==Direction.EAST ? (forward.z>0 ? Direction.SOUTH : Direction.NORTH)
                : (forward.x>0 ? Direction.EAST : Direction.WEST));
        return !open(at.relative(side)) && !open(at.relative(side.getOpposite()))
                && !open(next.relative(side)) && !open(next.relative(side.getOpposite()));
    }

    boolean canDuel() {
        if (!Baritone.settings().defensiveCombat.value || ctx.player().getHealth()<14) return false;
        var inv=ctx.player().getInventory();
        for (int i=0;i<9;i++) {
            ItemStack stack=inv.getItem(i);
            if ((stack.is(net.minecraft.tags.ItemTags.SWORDS) || stack.is(net.minecraft.tags.ItemTags.AXES))
                    && !baritone.utils.ToolSet.protectedTool(stack)) return true;
        }
        return false;
    }

    boolean combat(List<Threats.Contact> threats,int tick) {
        var p=ctx.player();
        if (!Baritone.settings().defensiveCombat.value || threats.size()!=1 || arrow!=null || blast>0
                || p.getHealth()<14 || !p.onGround() || p.isUsingItem() || baritone.utils.GameAccess.screen(ctx)
                || p.containerMenu!=p.inventoryMenu || tick<nextStrike) return false;
        var contact=threats.getFirst();
        if (contact.explosive() || contact.ranged() || contact.now().distanceTo(p.position())>2.85) return false;
        var mob=ctx.world().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,p.getBoundingBox().inflate(3)).stream()
                .filter(m->m.isAlive() && m instanceof net.minecraft.world.entity.monster.Enemy
                        && m.position().distanceToSqr(contact.now())<0.05 && p.hasLineOfSight(m)).findFirst().orElse(null);
        if (mob==null) return false;
        boolean weapon=select(s -> s.is(net.minecraft.tags.ItemTags.SWORDS) && !baritone.utils.ToolSet.protectedTool(s));
        if (!weapon && !select(s -> s.is(net.minecraft.tags.ItemTags.AXES) && !baritone.utils.ToolSet.protectedTool(s))
                && !select(ItemStack::isEmpty)) return false;
        if (aimSince==0) aimSince=tick;
        if (tick-aimSince>9) {
            nextStrike=tick+12;
            aimSince=0;
            return false;
        }
        var aim=RotationUtils.calcRotationFromVec3d(ctx.playerHead(),mob.getBoundingBox().getCenter(),ctx.playerRotations());
        bot.getLookBehavior().updateTarget(aim,true);
        if (p.getAttackStrengthScale(0.5f)>0.95 && ctx.minecraft().hitResult instanceof EntityHitResult hit && hit.getEntity()==mob) {
            ctx.minecraft().gameMode.attack(p,mob);
            baritone.utils.GameAccess.swing(p);
            nextStrike=tick+12;
            aimSince=0;
        }
        return true;
    }

    boolean safeBackstep(Threats.Contact enemy) {
        var p=ctx.player();
        Vec3 retreat=p.position().subtract(enemy.now()).multiply(1,0,1).normalize();
        if (p.getLookAngle().dot(retreat)>-0.86) return false;
        var box=p.getBoundingBox().move(retreat.scale(0.9));
        for (var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.minY,box.maxZ))) if (!open(pos)) return false;
        return ctx.world().noCollision(p,box);
    }

    boolean incoming() { return arrow!=null; }
    boolean canEat(List<Threats.Contact> nearby) {
        return arrow==null && blast<1 && nearby.stream().allMatch(c -> !c.urgent() && c.distance(ctx.player().position())>6
                && occluded(c.now().add(0,1.4,0),ctx.playerHead()));
    }

    Survival(Baritone bot) {
        this.bot = bot;
        ctx = bot.getPlayerContext();
    }

    private boolean select(Predicate<ItemStack> match) {
        var inv = ctx.player().getInventory();
        var stacks = inv.getNonEquipmentItems();
        for (int i = 0; i < (Baritone.settings().allowInventory.value ? stacks.size() : 9); i++) {
            if (!match.test(stacks.get(i))) continue;
            if (i >= 9) {
                bot.getInventoryBehavior().attemptToPutOnHotbar(i, slot -> slot == inv.getSelectedSlot());
                return false;
            }
            if (original < 0) original = inv.getSelectedSlot();
            inv.setSelectedSlot(selected = i);
            return true;
        }
        return false;
    }

    void release() {
        if (using || defending) ctx.minecraft().options.keyUse.setDown(false);
        if (defending && ctx.player() != null && ctx.player().getUseItem().is(Items.SHIELD) && ctx.minecraft().gameMode != null)
            ctx.minecraft().gameMode.releaseUsingItem(ctx.player());
        defending = false;
        if (original >= 0 && ctx.player() != null && ctx.player().getInventory().getSelectedSlot() == selected)
            ctx.player().getInventory().setSelectedSlot(original);
        selected = original = -1;
        using = false;
        eating = 0;
    }

    void reset() {
        seal=null;
        release();
        cover = null;
        arrow=null; nextStrike=aimSince=0; blast=0;
        cooldown = coverTicks = defendUntil = resumeAt = 0;
    }

    static boolean needFood(float health, float maxHealth, int hunger) {
        return hunger < 20 && (hunger <= 16 || health < maxHealth);
    }

    static boolean safeFood(ItemStack stack) {
        return !stack.has(DataComponents.CUSTOM_NAME) && (Depot.food(stack) || stack.is(Items.APPLE)
                || stack.is(Items.CARROT) || stack.is(Items.COOKED_RABBIT) || stack.is(Items.COOKED_MUTTON)
                || stack.is(Items.COOKED_SALMON) || stack.is(Items.COOKED_COD) || stack.is(Items.PUMPKIN_PIE)
                || stack.is(Items.MELON_SLICE) || stack.is(Items.BEETROOT));
    }

    boolean eat() {
        var p = ctx.player();
        if (!Baritone.settings().autoEat.value || ctx.minecraft().screen != null || p.containerMenu != p.inventoryMenu
                || !needFood(p.getHealth(), p.getMaxHealth(), p.getFoodData().getFoodLevel())
                || p.isUsingItem() && !using || using && !safeFood(p.getItemInHand(foodHand))) {
            release();
            return false;
        }
        if (using) {
            if (++eating > 48 || !p.isUsingItem() && eating > 2) {
                release();
                return false;
            }
            return true;
        }
        foodHand=safeFood(p.getOffhandItem()) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (ctx.minecraft().options.keyUse.isDown() || foodHand==InteractionHand.MAIN_HAND && !select(Survival::safeFood)) return false;
        ctx.playerController().syncHeldItem();
        ctx.playerController().processRightClick(p, ctx.world(), foodHand);
        if (!p.isUsingItem()) {
            release();
            return false;
        }
        using = true;
        ctx.minecraft().options.keyUse.setDown(true);
        return true;
    }

    private boolean occluded(Vec3 from, Vec3 to) {
        return ctx.world().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                ctx.player())).getType() == HitResult.Type.BLOCK;
    }

    private boolean open(BlockPos pos) {
        return ctx.world().hasChunkAt(pos) && MovementHelper.canWalkOn(ctx, pos.below())
                && !MovementHelper.avoidWalkingInto(ctx.world().getBlockState(pos.below()))
                && ctx.world().isEmptyBlock(pos) && ctx.world().isEmptyBlock(pos.above());
    }

    BlockPos shelter(List<Threats.Contact> enemies) {
        var archer = enemies.stream().filter(Threats.Contact::ranged).findFirst().orElse(null);
        if (archer == null) return null;
        BlockPos best = null;
        double cost = Double.POSITIVE_INFINITY;
        var feet = ctx.playerFeet();
        for (var candidate : BlockPos.betweenClosed(feet.offset(-6, 0, -6), feet.offset(6, 0, 6))) {
            double length = candidate.distSqr(feet);
            if (length < 1 || length >= cost || !open(candidate)) continue;
            Vec3 at = Vec3.atBottomCenterOf(candidate);
            if (enemies.stream().anyMatch(c -> c.distance(at) < (c.explosive() ? 7 : 4))) continue;
            double score=length+DangerModel.risk(enemies,at)*0.6;
            if (score>=cost) continue;
            boolean hidden=enemies.stream().filter(Threats.Contact::ranged).allMatch(c -> {
                Vec3 bow=c.now().add(0,1.6,0);
                return occluded(bow,at.add(0,1.5,0)) && occluded(bow,at.add(0,0.6,0));
            });
            if (hidden) {
                cost = score;
                best = candidate.immutable();
            }
        }
        return best;
    }

    private boolean solid(ItemStack stack, BlockPos p) {
        if (!(stack.getItem() instanceof BlockItem item) || stack.has(DataComponents.CUSTOM_NAME)
                || item.getBlock() instanceof FallingBlock) return false;
        var block = item.getBlock();
        var state = block.defaultBlockState();
        return !state.hasBlockEntity() && state.isCollisionShapeFullBlock(ctx.world(), p)
                && !MovementHelper.avoidWalkingInto(state) && state.getFluidState().isEmpty();
    }

    boolean defend(List<Threats.Contact> enemies, int tick) {
        var p = ctx.player();
        if (!Baritone.settings().autoShield.value || ctx.minecraft().screen != null || p.containerMenu != p.inventoryMenu
                || !p.onGround() || p.isUsingItem() && !defending || tick < resumeAt && arrow==null && blast<p.getHealth()) return false;
        boolean off = p.getOffhandItem().is(Items.SHIELD);
        if (!off && p.getInventory().getNonEquipmentItems().stream().noneMatch(s -> s.is(Items.SHIELD))) return false;
        if (piercing) return false;
        Vec3 threat = arrow;
        if (threat == null) {
            var closest = enemies.stream().filter(c -> c.urgent() || c.distance(p.position()) <= (c.ranged() ? 16 : 3.6))
                    .filter(c -> !occluded(ctx.playerHead(), c.now().add(0, 1, 0)))
                    .min(java.util.Comparator.comparingDouble(c -> c.distance(p.position()) - (c.urgent() ? 10 : 0))).orElse(null);
            if (closest != null) threat = closest.now().add(0, 1, 0);
        }
        if (defending && tick >= defendUntil && arrow==null && enemies.stream().noneMatch(Threats.Contact::urgent)) {
            resumeAt = tick + 28;
            return false;
        }
        if (threat == null && (!defending || tick >= defendUntil)) return false;
        InteractionHand hand = off ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (!defending) {
            if (ctx.minecraft().options.keyUse.isDown() || !off && !select(s -> s.is(Items.SHIELD))) return false;
            ctx.playerController().syncHeldItem();
            ctx.playerController().processRightClick(p, ctx.world(), hand);
            if (!p.getUseItem().is(Items.SHIELD)) {
                release();
                return false;
            }
            defending = true;
            defendUntil = tick + 22;
        }
        if (!p.getUseItem().is(Items.SHIELD)) return false;
        ctx.minecraft().options.keyUse.setDown(true);
        if (threat != null) bot.getLookBehavior().updateTarget(
                RotationUtils.calcRotationFromVec3d(ctx.playerHead(), threat, ctx.playerRotations()), true);
        return true;
    }

    private BlockPos seal;
    private int sealUntil;

    BlockPos protectedSeal() {
        return seal!=null && ctx.player().tickCount<sealUntil ? seal : null;
    }

    boolean blockedBySeal(Threats.Contact contact) {
        var block=protectedSeal();
        if (block==null || contact.ranged() || contact.explosive() || !ctx.world().getBlockState(block)
                .isCollisionShapeFullBlock(ctx.world(),block)) return false;
        var from=ctx.player().position().add(0,0.45,0);
        return new AABB(block).clip(from,contact.now().add(0,0.45,0)).isPresent()
                && ctx.world().getBlockState(block.above(2)).isCollisionShapeFullBlock(ctx.world(),block.above(2));
    }

    boolean sealPassage(Threats.Contact contact,int tick) {
        if (!Baritone.settings().survivalGuard.value || !confined(contact)) return false;
        var feet=ctx.playerFeet();
        if (ctx.world().isEmptyBlock(feet.above(2))) return false;
        return cover(contact,tick,true);
    }

    boolean barrier(Threats.Contact creeper, int tick) {
        return cover(creeper,tick,false);
    }

    private boolean cover(Threats.Contact creeper,int tick,boolean tunnel) {
        var p = ctx.player();
        if (!tunnel && !Baritone.settings().creeperCover.value || !Baritone.settings().allowPlace.value
                || !p.onGround() || tick < cooldown || ctx.minecraft().screen != null || p.isUsingItem()) return false;
        Vec3 foot = p.position().add(0, 0.18, 0);
        Vec3 source = creeper.now().add(0, 0.35, 0);
        double distance = foot.distanceTo(source);
        if (distance > 5.2 || distance < 1.65 || occluded(foot, source)) return false;
        if (cover == null) {
            Vec3 line = source.subtract(foot).normalize();
            for (double d = 0.85; d < Math.min(3, distance - 0.45); d += 0.2) {
                BlockPos at = BlockPos.containing(foot.add(line.scale(d)));
                if (at.getY() != ctx.playerFeet().getY() || !ctx.world().isEmptyBlock(at)
                        || !ctx.world().getWorldBorder().isWithinBounds(at)
                        || !ctx.world().getBlockState(at.below()).isCollisionShapeFullBlock(ctx.world(), at.below())
                        || p.getBoundingBox().intersects(new AABB(at)) || !ctx.world().getEntities(p, new AABB(at)).isEmpty()) continue;
                cover = at;
                coverTicks = 0;
                break;
            }
        }
        if (cover == null || !ctx.world().isEmptyBlock(cover) || ++coverTicks > 10) {
            cover=null;
            cooldown = tick + 25;
            return false;
        }
        Predicate<ItemStack> preferred = s -> Baritone.settings().acceptableThrowawayItems.value.contains(s.getItem()) && solid(s, cover);
        if (tunnel && (!ctx.world().getBlockState(cover.above(2)).isCollisionShapeFullBlock(ctx.world(),cover.above(2))
                || !ctx.world().isEmptyBlock(cover.above()))) return false;
        if (tunnel ? preferred.test(p.getOffhandItem()) : solid(p.getOffhandItem(),cover)) bot.getInputOverrideHandler().preferOffhand();
        else if (!select(preferred) && (tunnel || !select(s -> solid(s, cover)))) return false;
        Vec3 top = Vec3.atBottomCenterOf(cover);
        Rotation aim = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), top, ctx.playerRotations());
        bot.getLookBehavior().updateTarget(aim, true);
        if (ctx.objectMouseOver() instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getDirection() == Direction.UP && hit.getBlockPos().equals(cover.below())) {
            bot.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
            if (tunnel) {
                seal=cover;
                sealUntil=p.tickCount+200;
            }
            cooldown = tick + 25;
        }
        return true;
    }

    void endCover() {
        cover = null;
        if (!using) release();
    }

    boolean eating() { return using; }
}
