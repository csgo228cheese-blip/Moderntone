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

import baritone.api.pathing.goals.*;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Search loaded surface columns only. A* chooses a reachable exit among the shortlist. */
final class ExitSearch {
    static Goal choose(IPlayerContext ctx,List<Threats.Contact> contacts) {
        var world=ctx.world();
        var feet=ctx.playerFeet();
        List<BlockPos> exits=new ArrayList<>();
        if (world.dimensionType().hasSkyLight()) {
            for (int dx=-32;dx<=32;dx+=2) for (int dz=-32;dz<=32;dz+=2) {
                var column=feet.offset(dx,0,dz);
                if (!world.hasChunkAt(column)) continue;
                var pos=world.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column);
                if (pos.getY()<feet.getY()-2 || !world.getWorldBorder().isWithinBounds(pos)
                        || !world.isEmptyBlock(pos) || !world.isEmptyBlock(pos.above())
                        || !world.canSeeSky(pos) || !MovementHelper.canWalkOn(ctx,pos.below())
                        || MovementHelper.avoidWalkingInto(world.getBlockState(pos.below()))
                        || !world.getFluidState(pos.below()).isEmpty()) continue;
                Vec3 at=Vec3.atBottomCenterOf(pos);
                if (contacts.stream().noneMatch(c -> c.distance(at)<c.radius()+2)) exits.add(pos);
            }
        }
        if (!exits.isEmpty()) return new GoalComposite(exits.stream().sorted(Comparator.comparingDouble(feet::distSqr))
                .limit(32).map(GoalBlock::new).toArray(Goal[]::new));
        if (!contacts.isEmpty()) return new GoalRunAway(20,contacts.stream().map(c->BlockPos.containing(c.now())).toArray(BlockPos[]::new));
        throw new IllegalArgumentException("Не найден безопасный выход к небу в загруженной области.");
    }
}
