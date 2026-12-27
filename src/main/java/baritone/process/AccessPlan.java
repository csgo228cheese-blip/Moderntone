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
import baritone.api.process.*;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.path.LocalSteering;
import baritone.utils.PathingCommandContext;
import baritone.utils.ToolSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.*;

import java.util.*;

/** Execute a checked excursion, recording only supports actually placed by this job. */
final class AccessPlan {
    private record Material(Block block,int count,boolean silk,int cost) {}
    private final Baritone bot;
    private final IPlayerContext ctx;
    private final Deque<WorkSequence.Step> actions;
    private final Deque<BlockPos> owned=new ArrayDeque<>();
    private final Material material;
    private final int initial;
    private final WorkSequence.Plan plan;
    private int age, wait, placed, retrieved;
    private boolean pending, returning, failed;
    private PathingCommand route;

    private AccessPlan(Baritone bot,Material material,WorkSequence.Plan plan) {
        this.bot=bot;
        this.ctx=bot.getPlayerContext();
        this.plan=plan;
        this.material=material;
        actions=new ArrayDeque<>(plan.steps());
        initial=stock();
    }

    private int stock() {
        if (material==null) return 0;
        var inv=ctx.player().getInventory();
        int n=0;
        for (var stack:inv.getNonEquipmentItems()) if (stack.is(material.block.asItem())) n+=stack.getCount();
        if (ctx.player().getOffhandItem().is(material.block.asItem())) n+=ctx.player().getOffhandItem().getCount();
        return n;
    }

    private static int tool(IPlayerContext ctx,Material m,int reserve) {
        var tools=new ToolSet(ctx.player());
        var state=m.block.defaultBlockState();
        int best=-1;
        float speed=0;
        for (int i=0;i<9;i++) {
            var s=ctx.player().getInventory().getItem(i);
            if (m.silk && !tools.hasSilkTouch(s) || state.requiresCorrectToolForDrops() && !s.isCorrectToolForDrops(state)
                    || ToolSet.protectedTool(s) || s.isDamageableItem() && s.getMaxDamage()-s.getDamageValue()<=reserve) continue;
            if (s.getDestroySpeed(state)>speed) { best=i; speed=s.getDestroySpeed(state); }
        }
        return best;
    }

    private static boolean plain(ItemStack s,Block b) {
        return s.is(b.asItem()) && ItemStack.isSameItemSameComponents(s,b.asItem().getDefaultInstance());
    }

    private static List<Material> materials(IPlayerContext ctx,BlockOptionalMetaLookup filter) {
        var choices=new ArrayList<Material>();
        var inv=ctx.player().getInventory();
        for (int i=-1;i<9;i++) {
            var stack=i<0 ? ctx.player().getOffhandItem() : inv.getItem(i);
            if (!(stack.getItem() instanceof BlockItem item)) continue;
            Block b=item.getBlock();
            var state=b.defaultBlockState();
            boolean cheap=Baritone.settings().acceptableThrowawayItems.value.contains(item);
            if (!cheap && !filter.has(b) || !plain(stack,b) || b instanceof FallingBlock || state.hasBlockEntity()
                    || !state.isCollisionShapeFullBlock(ctx.world(),ctx.playerFeet()) || MovementHelper.avoidWalkingInto(state)
                    || state.getDestroySpeed(ctx.world(),ctx.playerFeet())<=0
                    || Baritone.settings().blocksToDisallowBreaking.value.contains(b)) continue;
            boolean silk=!new BlockOptionalMeta(b).matches(stack);
            int n=Math.min(6,stack.getCount());
            var m=new Material(b,n,silk,0);
            int slot=tool(ctx,m,1);
            if (slot<0) continue;
            var pick=inv.getItem(slot);
            double speed=ToolSet.calculateSpeedVsBlock(pick,state);
            if (!(speed>0) || speed<1.0/150 || !BlockOptionalMeta.recoversBlock(b,pick)) continue;
            if (choices.stream().noneMatch(x->x.block==b)) choices.add(new Material(b,n,silk,
                    (int)Math.ceil(1/speed)+(cheap ? 1 : 5)));
        }
        return choices;
    }

    static AccessPlan find(Baritone bot,BlockOptionalMetaLookup filter,List<BlockPos> nearby,List<BlockPos> excluded,int quota) {
        var ctx=bot.getPlayerContext();
        var world=ctx.world();
        BlockPos start=ctx.playerFeet();
        if (ctx.player().isCreative() || ctx.player().isInWater() || !ctx.player().onGround()
                || ctx.player().getHealth()<14
                || !Baritone.settings().mineScanDroppedItems.value || ctx.player().getInventory().getFreeSlot()<0) return null;
        var targets=nearby.stream().filter(p->p.getY()>=start.getY()+5 && !excluded.contains(p)
                && filter.has(world.getBlockState(p)) && !MovementHelper.avoidBreaking(bot.bsi,p.getX(),p.getY(),p.getZ(),world.getBlockState(p)))
                .limit(12).toList();
        if (targets.isEmpty()) return null;
        var choices=Baritone.settings().allowPlace.value && Baritone.settings().temporarySupports.value
                ? materials(ctx,filter) : new ArrayList<Material>();

        var tools=new ToolSet(ctx.player());
        var costs=new HashMap<BlockPos,Integer>();
        WorkSequence.World model=new WorkSequence.World() {
            public boolean open(BlockPos p) {
                return world.hasChunkAt(p) && world.getWorldBorder().isWithinBounds(p) && world.isEmptyBlock(p)
                        && !bot.expedition().unsafeShortcut(p);
            }
            public boolean safe(BlockPos floor) {
                return world.hasChunkAt(floor) && world.getBlockState(floor).isCollisionShapeFullBlock(world,floor)
                        && !world.getBlockState(floor).hasBlockEntity() && MovementHelper.canWalkOn(ctx,floor)
                        && !MovementHelper.avoidWalkingInto(world.getBlockState(floor));
            }
            public int work(BlockPos p) {
                return costs.computeIfAbsent(p,k->{
                    var state=world.getBlockState(k);
                    int slot=tools.choose(state.getBlock(),false,9);
                    if (slot<0) return -1;
                    var held=ctx.player().getInventory().getItem(slot);
                    if (state.requiresCorrectToolForDrops() && !held.isCorrectToolForDrops(state)) return -1;
                    double speed=tools.getStrVsBlock(state);
                    return speed>0 ? (int)Math.ceil(1/speed) : -1;
                });
            }
            public boolean reachable(BlockPos feet,BlockPos target,Set<BlockPos> removed) {
                Vec3 eye=Vec3.atBottomCenterOf(feet).add(0,1.62,0);
                Vec3 end=Vec3.atCenterOf(target);
                Vec3 dir=end.subtract(eye).normalize();
                if (eye.distanceTo(end)>ctx.playerController().getBlockReachDistance()+0.42) return false;
                for (int i=0;i<55;i++) {
                    var hit=world.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,ctx.player()));
                    if (hit.getType()!=HitResult.Type.BLOCK) return false;
                    if (hit.getBlockPos().equals(target)) return true;
                    if (!removed.contains(hit.getBlockPos())) return false;
                    eye=hit.getLocation().add(dir.scale(0.12));
                }
                return false;
            }
        };
        var sites=new ArrayList<BlockPos>();
        sites.add(start);
        for (var side:Direction.Plane.HORIZONTAL) {
            var first=start.relative(side);
            if (!model.open(first) || !model.open(first.above()) || !model.safe(first.below())) continue;
            sites.add(first);
            sites.add(first.relative(side));
            sites.add(first.relative(side.getClockWise()));
        }
        var walk=WorkSequence.search(model,start,sites,targets,0,0,quota);
        AccessPlan best=walk!=null && walk.steps().getFirst().kind()==WorkSequence.Kind.WALK
                ? new AccessPlan(bot,null,walk) : null;
        for (var m:choices) {
            var plan=WorkSequence.search(model,start,sites,targets,m.count,m.cost,quota);
            if (plan==null) continue;
            if (plan.height()==0 || tool(ctx,m,plan.height()+plan.yield())<0) continue;
            if (best==null || best.plan.rate()<plan.rate()) best=new AccessPlan(bot,m,plan);
        }
        return best;
    }

    String description() {
        return "План "+(actions.isEmpty() ? "возврат" : actions.peek().kind())+", целей "+plan.yield()
                +", поставлено "+placed+", снято "+retrieved+", ожидается "+plan.ticks()+" тиков";
    }

    boolean failed() { return failed; }
    private PathingCommand pause() { return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE); }
    private PathingCommand abort(String reason) {
        failed=true;
        bot.getPathingBehavior().logDirect(reason+(owned.isEmpty() ? "" : " Остались опоры около "+owned.peek().toShortString()));
        return null;
    }
    private void next() {
        actions.remove();
        age=wait=0;
        route=null;
        pending=false;
    }
    private void retreat(MiningSession session) {
        session.release(true);
        returning=true;
        actions.removeIf(s->s.kind()!=WorkSequence.Kind.RETURN);
        for (var it=owned.descendingIterator();it.hasNext();)
            actions.addFirst(new WorkSequence.Step(WorkSequence.Kind.RECOVER,it.next()));
        route=null;
        pending=false;
        age=wait=0;
    }

    PathingCommand tick(MiningSession session,BlockOptionalMetaLookup filter,List<BlockPos> excluded,
                        boolean calcFailed,boolean safe,boolean stopMining) {
        if (!safe) return pause();
        var p=ctx.player();
        var world=ctx.world();
        var input=bot.getInputOverrideHandler();
        input.clearAllKeys();
        if (actions.isEmpty()) {
            if (!p.onGround()) return ++wait<40 ? pause() : abort("Нет опоры для возврата.");
            if (stock()<initial && ++wait<50) return pause();
            if (stock()<initial) return abort("Возврат материала не подтверждён.");
            bot.getPathingBehavior().logDirect("План завершён. Установлено "+placed+", снято "+retrieved+".");
            return null;
        }
        var action=actions.peek();
        var at=action.at();
        var state=world.getBlockState(at);
        if (!world.hasChunkAt(at)) return abort("Область выгружена.");
        if (++age>180 || calcFailed) {
            if (returning || action.kind()==WorkSequence.Kind.RECOVER || action.kind()==WorkSequence.Kind.RETURN)
                return abort("Не удалось завершить обратный путь.");
            retreat(session);
            return pause();
        }
        if (action.kind()==WorkSequence.Kind.RAISE && pending && state.is(material.block)) {
            if (stock()>initial-placed-1) {
                if (++wait<20) return pause();
                return abort("Не подтверждён расход материала.");
            }
            owned.push(at);
            placed++;
            next();
            return pause();
        }
        if (!returning && action.kind()!=WorkSequence.Kind.RECOVER && action.kind()!=WorkSequence.Kind.RETURN && (stopMining || p.getHealth()<12 || material!=null && (!Baritone.settings().allowPlace.value || !Baritone.settings().temporarySupports.value))) {
            retreat(session);
            return pause();
        }
        switch(action.kind()) {
            case WALK,RETURN -> {
                if (ctx.playerFeet().equals(at) && p.onGround()) { next(); return pause(); }
                if (route==null) route=new PathingCommandContext(new GoalBlock(at),PathingCommandType.SET_GOAL_AND_PATH,
                        new CalculationContext(bot,true,true));
                return route;
            }
            case RAISE -> {
                if (!state.isAir() || !world.isEmptyBlock(at.above()) || !world.isEmptyBlock(at.above(2))
                        || !world.isEmptyBlock(at.above(3)) || !MovementHelper.canPlaceAgainst(ctx,at.below())
                        || tool(ctx,material,plan.height()+plan.yield())<0 || bot.expedition().unsafeShortcut(at)) {
                    retreat(session);
                    return pause();
                }
                if (pending && ++wait<10) return pause();
                pending=false;
                if (p.onGround()) {
                    if (!ctx.playerFeet().equals(at)) { retreat(session); return pause(); }
                    var center=Vec3.atBottomCenterOf(at);
                    if (p.position().subtract(center).horizontalDistance()>0.18) {
                        var step=LocalSteering.near(bot,ctx,center);
                        if (step!=null) step.apply(bot,false);
                        return pause();
                    }
                    if (p.getDeltaMovement().horizontalDistance()>0.04) return pause();
                }
                if (!bot.getInventoryBehavior().throwaway(true,s->plain(s,material.block),false)) {
                    retreat(session);
                    return pause();
                }
                bot.getLookBehavior().updateTarget(ctx.playerRotations().withPitch(90),true);
                if (ctx.objectMouseOver() instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK
                        && hit.getBlockPos().equals(at.below()) && hit.getDirection()==Direction.UP) {
                    if (p.onGround()) input.setInputForceState(Input.JUMP,true);
                    if (p.getY()>at.getY()+1.01) {
                        input.setInputForceState(Input.CLICK_RIGHT,true);
                        pending=true;
                        wait=0;
                    }
                }
            }
            case MINE -> {
                if (!p.onGround()) return pause();
                if (!filter.has(state)) { next(); return pause(); }
                if (material!=null && !ctx.playerFeet().below().equals(owned.peek()) || !session.work(List.of(),filter,excluded,at)) {
                    retreat(session);
                }
            }
            case RECOVER -> {
                if (!at.equals(owned.peek())) return abort("Не подтверждена установка опоры.");
                if (pending && state.isAir()) {
                    owned.pop();
                    retrieved++;
                    next();
                    return pause();
                }
                if (!p.onGround()) return pause();
                var landing=at.below();
                if (!at.equals(ctx.playerFeet().below()) || !state.is(material.block)
                        || !world.getBlockState(landing).isCollisionShapeFullBlock(world,landing)
                        || !MovementHelper.canWalkOn(ctx,landing) || MovementHelper.avoidWalkingInto(world.getBlockState(landing))
                        || MovementHelper.avoidBreaking(bot.bsi,at.getX(),at.getY(),at.getZ(),state)
                        || !Baritone.settings().allowBreak.value) return abort("Небезопасно снимать временную опору.");
                int slot=tool(ctx,material,owned.size());
                if (slot<0 || !BlockOptionalMeta.recoversBlock(material.block,p.getInventory().getItem(slot)))
                    return abort("Нет инструмента для возврата материала.");
                p.getInventory().setSelectedSlot(slot);
                bot.getLookBehavior().updateTarget(ctx.playerRotations().withPitch(90),true);
                if (ctx.isLookingAt(at)) {
                    input.holdMining(at);
                    pending=true;
                }
            }
        }
        return pause();
    }
}
