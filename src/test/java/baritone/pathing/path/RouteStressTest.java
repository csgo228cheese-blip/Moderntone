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

package baritone.pathing.path;

import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

/** Generate a grid route, then check the continuous plan with an independent swept-body sampler. */
public class RouteStressTest {
    private static final int W=19, H=15;
    private record Cell(int x,int z) {
        Vec3 center() { return new Vec3(x+0.5,0,z+0.5); }
    }

    @Test public void generatedRoutes() throws Exception {
        String replay=System.getenv("MODERNTONE_REPLAY");
        int count=replay==null ? 600 : 1;
        long first=replay==null ? 140000L : Long.parseLong(replay);
        var failures=new ArrayList<Path>();
        int routed=0;
        for (long seed=first;seed<first+count;seed++) {
            var trace=new StringBuilder("MODERNTONE_REPLAY="+seed+"\n");
            try {
                if (exercise(seed,trace)) routed++;
            } catch (AssertionError | RuntimeException error) {
                var dir=Files.createDirectories(Path.of("build","replays"));
                var file=dir.resolve("route-"+seed+".txt").toAbsolutePath();
                Files.writeString(file,trace.append(error).toString());
                failures.add(file);
            }
        }
        if (!failures.isEmpty()) fail(failures.size()+" failed, see "+failures.getFirst());
        if (replay==null) assertTrue("routed="+routed,routed>=400 && routed<600);
    }

    private boolean exercise(long seed,StringBuilder trace) {
        Random random=new Random(seed);
        boolean[][] wall=new boolean[W][H];
        var obstacles=new ArrayList<Cell>();
        Cell start=new Cell(0,random.nextInt(H)),end=new Cell(W-1,random.nextInt(H));
        double density=random.nextDouble()*0.33;
        for (int z=0;z<H;z++) {
            for (int x=0;x<W;x++) {
                Cell c=new Cell(x,z);
                boolean blocked=seed%10==0 ? x==W/2 : random.nextDouble()<density;
                if (seed%5==1) blocked=x%5==3 && (x%10==3 ? z<12 : z>2);
                if (blocked && !c.equals(start) && !c.equals(end)) {
                    wall[x][z]=true;
                    obstacles.add(c);
                }
                trace.append(c.equals(start)?'S':c.equals(end)?'G':wall[x][z]?'#':'.');
            }
            trace.append('\n');
        }
        var queue=new ArrayDeque<Cell>();
        var prev=new HashMap<Cell,Cell>();
        queue.add(start);
        prev.put(start,null);
        while (!queue.isEmpty()) {
            Cell a=queue.remove();
            for (Cell c:List.of(new Cell(a.x+1,a.z),new Cell(a.x-1,a.z),new Cell(a.x,a.z+1),new Cell(a.x,a.z-1))) {
                if (c.x<0 || c.z<0 || c.x>=W || c.z>=H || wall[c.x][c.z] || prev.containsKey(c)) continue;
                prev.put(c,a);
                queue.add(c);
            }
        }
        boolean reachable=prev.containsKey(end);
        var grid=new ArrayList<Cell>();
        for (Cell c=end;c!=null;c=prev.get(c)) grid.add(c);
        if (!reachable) grid.add(start);
        Collections.reverse(grid);
        var path=new ArrayList<DirectWalk.Point>();
        for (Cell c:grid) path.add(new DirectWalk.Point(c.center(),path.size()));
        double turn=0.35+random.nextDouble()*1.8;
        trace.append("turn="+turn+" grid="+grid+"\n");
        var route=DirectWalk.optimize(path,(a,b)->{
            for (var c:obstacles)
                if (DirectWalk.crosses(a.x,a.z,b.x-a.x,b.z-a.z,0.39,c.x,c.z)) return false;
            return true;
        },turn);
        trace.append("route="+route+"\n");
        assertEquals(reachable,!route.isEmpty());
        if (!reachable) return false;
        Vec3 a=start.center();
        int index=0;
        double length=0;
        for (var step:route) {
            Vec3 b=step.pos();
            assertTrue(step.index()>=index && step.index()<grid.size());
            index=step.index();
            length+=a.distanceTo(b);
            int samples=Math.max(1,(int)Math.ceil(a.distanceTo(b)*80));
            for (int i=0;i<=samples;i++) {
                Vec3 p=a.lerp(b,(double)i/samples);
                for (int x=(int)Math.floor(p.x-0.38);x<=p.x+0.38;x++)
                    for (int z=(int)Math.floor(p.z-0.38);z<=p.z+0.38;z++)
                        if (wall[x][z]) fail("collision "+p+" at "+x+","+z);
            }
            a=b;
        }
        assertEquals(end.center(),a);
        assertEquals(grid.size()-1,index);
        assertTrue(length<=grid.size()-1+1e-6);
        return true;
    }
}
