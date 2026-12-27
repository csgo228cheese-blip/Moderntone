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

import net.minecraft.world.phys.Vec3;
import org.junit.Test;
import static org.junit.Assert.*;

public class PushRouteTest {
    final Vec3 target=new Vec3(0.5,0,2.5),actor=new Vec3(0.5,0,0.5),goal=new Vec3(0.5,0,9.5);
    @Test public void crossingTheDestinationAtSpeedDoesNotCountAsArrival() {
        assertFalse(PushProcess.settled(new Vec3(0,0,0.04),0.01,0));
        assertFalse(PushProcess.settled(Vec3.ZERO,0.26,0));
        assertFalse(PushProcess.settled(Vec3.ZERO,0.1,1));
        assertTrue(PushProcess.settled(Vec3.ZERO,0.1,0));
    }

    @Test public void squareDiagonalContactAndBraking() {
        assertTrue(PushSimulation.contactScale(0.68,0.68,0.75,0.05)>0);
        assertEquals(0, PushSimulation.contactScale(0.76,0.01,0.75,0.05),0);
        assertEquals(0, PushSimulation.contactScale(0,0,0.75,0.05),0);
        assertEquals(PushSimulation.Thrust.RELEASE,PushSimulation.terminal(new Vec3(0.7,0,0.7),Vec3.ZERO,0.75));
        assertEquals(PushSimulation.Thrust.COAST,PushSimulation.terminal(new Vec3(0.82,0,0),new Vec3(0.12,0,0),0.75));
        assertEquals(PushSimulation.Thrust.APPROACH,PushSimulation.terminal(new Vec3(0.82,0,0),Vec3.ZERO,0.75));
    }

    @Test public void openRunHasOnlyOneLeg() {
        assertEquals(java.util.List.of(goal),PushRoute.find((v,a)->true,actor,target,goal,0.75));
    }
    @Test public void wallRequiresAUsableSideAndReturn() {
        PushRoute.Space area=(v,a)->Math.abs(v.x-0.5)>0.95 || Math.abs(v.z-5.5)>0.95;
        var path=PushRoute.find(area,actor,target,goal,0.75);
        assertTrue(path.size()>=3);
        Vec3 prev=target;
        for (var point:path) {
            assertTrue(PushRoute.sweep(area,prev,point,false));
            assertTrue(PushRoute.hasMargin(area,prev,point));
            prev=point;
        }
        assertEquals(goal,prev);
    }
    @Test public void narrowLaneRemainsUsableIfNoWiderRouteExists() {
        PushRoute.Space area=(v,a)->a || Math.abs(v.x-0.5)<0.1;
        assertFalse(PushRoute.hasMargin(area,target,goal));
        assertEquals(java.util.List.of(goal),PushRoute.find(area,actor,target,goal,0.75));
    }
    @Test public void trappedTargetAndBlockedStanceAreRejected() {
        assertTrue(PushRoute.find((v,a)->a || v.distanceTo(target)<0.1 || v.equals(goal),actor,target,goal,0.75).isEmpty());
        assertTrue(PushRoute.find((v,a)->!a,actor,target,goal,0.75).isEmpty());
    }
    @Test public void momentumIsNotIndependentMotion() {
        var line=new Vec3(0,0,1);
        assertFalse(PushProcess.activeMotion(line.scale(0.12),line.scale(0.11),line,true));
        assertFalse(PushProcess.activeMotion(line.scale(0.1092),line.scale(0.2),line,false));
        assertTrue(PushProcess.activeMotion(line.scale(-0.14),Vec3.ZERO,line,true));
        assertTrue(PushProcess.activeMotion(new Vec3(0.17,0,0),Vec3.ZERO,line,true));
    }
    @Test public void separatedClustersShareTheCandidateBudget() {
        var line=new java.util.ArrayList<net.minecraft.core.BlockPos>();
        for(int i=0;i<20;i++) line.add(new net.minecraft.core.BlockPos(i,0,0));
        var remote=new net.minecraft.core.BlockPos(2,0,7);
        line.add(remote);
        assertEquals(remote,WorkSites.representatives(line).get(1));
    }

    @Test public void climbNeedsHeadroomInBothDirections() {
        var start=net.minecraft.core.BlockPos.ZERO;
        var step=start.east().above();
        assertFalse(WorkSites.approaches(start,step::equals,p->false).containsKey(step));
        assertTrue(WorkSites.approaches(start,step::equals,p->true).containsKey(step));
        assertFalse(WorkSites.approaches(step,start::equals,p->false).containsKey(start));
        assertTrue(WorkSites.approaches(step,start::equals,p->true).containsKey(start));
    }

    @Test public void ratesRewardClustersAndPenalizeExpensiveReturn() {
        assertTrue(WorkSites.rate(5,50,12,12,0)>WorkSites.rate(2,20,12,12,0));
        assertTrue(WorkSites.rate(3,30,5,5,0)>WorkSites.rate(3,30,5,20,4));
    }
}
