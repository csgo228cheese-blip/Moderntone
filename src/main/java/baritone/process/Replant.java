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
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;
import java.util.*;

final class Replant {
    private final Map<BlockPos,Block> roots=new LinkedHashMap<>();
    private final Set<BlockPos> ready=new LinkedHashSet<>();
    private int age;
    void reset() { roots.clear(); ready.clear(); age=0; }

    void track(IPlayerContext ctx, BlockPos log) {
        var state=ctx.world().getBlockState(log);
        if (!state.is(BlockTags.LOGS) || ctx.world().getBlockState(log.below()).is(BlockTags.LOGS)) return;
        String name=BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        if (!name.endsWith("_log")) return;
        String sapling=name.equals("mangrove_log") ? "mangrove_propagule" : name.substring(0,name.length()-4)+"_sapling";
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).withPath(sapling);
        BuiltInRegistries.BLOCK.getOptional(id)
                .filter(b -> b.defaultBlockState().canSurvive(ctx.world(),log))
                .ifPresent(b -> roots.put(log.immutable(),b));
    }
    void broken(BlockPos log) { if (roots.containsKey(log)) ready.add(log); }
    boolean pending() { return !ready.isEmpty(); }
    boolean plant(Baritone bot, IPlayerContext ctx) {
        if (!Baritone.settings().allowPlace.value || !Baritone.settings().replantCrops.value) return false;
        while (!ready.isEmpty()) {
            var p=ready.iterator().next();
            var plant=roots.get(p);
            var ground=p.below();
            var hit=Vec3.atBottomCenterOf(p);
            if (++age<45 && ctx.world().hasChunkAt(p) && ctx.world().isEmptyBlock(p)
                    && plant.defaultBlockState().canSurvive(ctx.world(),p)
                    && hit.distanceTo(ctx.playerHead())<ctx.playerController().getBlockReachDistance()
                    && bot.getInventoryBehavior().throwaway(true,stack->stack.is(plant.asItem()))) {
                var aim=RotationUtils.reachableOffset(ctx,ground,hit,ctx.playerController().getBlockReachDistance(),false);
                if (aim.isPresent()) {
                    var input=bot.getInputOverrideHandler();
                    input.clearAllKeys();
                    bot.getLookBehavior().updateTarget(aim.get(),true);
                    if (ctx.objectMouseOver() instanceof BlockHitResult b && b.getType()==HitResult.Type.BLOCK
                            && b.getDirection()==Direction.UP && b.getBlockPos().equals(ground))
                        input.setInputForceState(Input.CLICK_RIGHT,true);
                    return true;
                }
            }
            age=0;
            ready.remove(p);
            roots.remove(p);
        }
        return false;
    }
}
