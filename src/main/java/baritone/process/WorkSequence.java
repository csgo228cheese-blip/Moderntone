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

import net.minecraft.core.BlockPos;
import java.util.*;

/** Compare complete excursions. No plan may count its own access blocks as output. */
final class WorkSequence {
    enum Kind { WALK, RAISE, MINE, RECOVER, RETURN }
    record Step(Kind kind,BlockPos at) {}
    record Plan(List<Step> steps,int height,int yield,int ticks) {
        double rate() { return 1200.0*this.yield/ticks; }
    }
    interface World {
        boolean open(BlockPos p);
        boolean safe(BlockPos p);
        int work(BlockPos p);
        boolean reachable(BlockPos feet,BlockPos target,Set<BlockPos> removed);
    }

    static Plan search(World world,BlockPos origin,List<BlockPos> sites,List<BlockPos> targets,
                       int available,int recoveryTicks,int quota) {
        Plan best=null;
        for (BlockPos base:sites) {
            if (!world.safe(base.below()) || !world.open(base) || !world.open(base.above())) continue;
            int distance=base.distManhattan(origin);
            if (distance>0 && !world.safe(origin.below())) continue;
            for (int height=0; height<=Math.min(available,6); height++) {
                BlockPos feet=base.above(height);
                if (height>0 && (!world.open(feet.above()) || !world.open(feet.above(2)))) break;
                int ticks=distance*10+height*(18+recoveryTicks)+4;
                var actions=new ArrayList<Step>();
                if (distance>0) actions.add(new Step(Kind.WALK,base));
                for (int i=0;i<height;i++) actions.add(new Step(Kind.RAISE,base.above(i)));
                var removed=new LinkedHashSet<BlockPos>();
                // After each cut, evaluate what it exposes from this stance.
                boolean progress;
                do {
                    progress=false;
                    for (BlockPos p:targets) {
                        if (removed.size()>=Math.min(12,quota)) break;
                        if (p.equals(origin.below()) || p.equals(base.below()) || removed.contains(p)
                                || p.getY()<feet.getY() || world.work(p)<=0 || !world.reachable(feet,p,removed)) continue;
                        removed.add(p);
                        progress=true;
                        ticks+=world.work(p)+3;
                        actions.add(new Step(Kind.MINE,p));
                    }
                } while (progress && removed.size()<Math.min(12,quota));
                if (removed.isEmpty()) continue;
                for (int i=height-1;i>=0;i--) actions.add(new Step(Kind.RECOVER,base.above(i)));
                if (distance>0) actions.add(new Step(Kind.RETURN,origin));
                var candidate=new Plan(List.copyOf(actions),height,removed.size(),ticks);
                if (best==null || candidate.rate()>best.rate()) best=candidate;
                if (removed.size()>=quota || removed.size()==targets.size()) break;
            }
        }
        return best;
    }
}
