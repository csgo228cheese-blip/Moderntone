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

import baritone.api.utils.IPlayerContext;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.List;
import java.util.function.BiPredicate;

/** Conservative client estimates; enchantments, resistance and server modifiers are not assumed. */
final class DangerModel {
    static int impact(Vec3 pos, Vec3 velocity, AABB body, Vec3 motion, BiPredicate<Vec3,Vec3> wall) {
        Vec3 travel=Vec3.ZERO;
        for (int t=1;t<=20;t++) {
            Vec3 next=pos.add(velocity);
            var contact=body.move(travel).inflate(0.18).clip(pos,next.subtract(motion));
            if (contact.isPresent() && !wall.test(pos,contact.get())) return t;
            if (wall.test(pos,next)) break;
            travel=travel.add(motion);
            motion=motion.scale(0.85);
            velocity=velocity.scale(0.99).add(0,-0.05,0);
            pos=next;
        }
        return Integer.MAX_VALUE;
    }

    static double blast(double distance,double power,double exposure,double armor,double toughness) {
        if (distance>=2*power || exposure<=0) return 0;
        double fraction=(1-distance/(2*power))*exposure;
        double raw=(fraction*fraction+fraction)*7*power+1;
        double reduction=Math.clamp(armor-raw/(2+toughness/4),armor*0.2,20);
        return raw*(1-reduction/25);
    }

    static double estimate(IPlayerContext ctx,Vec3 origin,double power) {
        var player=ctx.player();
        var box=player.getBoundingBox();
        int visible=0;
        for (int i=0;i<3;i++) for(int j=0;j<3;j++) for(int k=0;k<3;k++) {
            var sample=new Vec3(box.minX+box.getXsize()*(0.05+i*0.45),box.minY+box.getYsize()*(0.05+j*0.45),
                    box.minZ+box.getZsize()*(0.05+k*0.45));
            if (ctx.world().clip(new ClipContext(sample,origin,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player))
                    .getType()==HitResult.Type.MISS) visible++;
        }
        return blast(origin.distanceTo(player.position()),power,visible/27.0,player.getArmorValue(),
                player.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
    }

    static double risk(List<Threats.Contact> enemies,Vec3 at) {
        double total=0;
        for (var c:enemies) total+=Math.max(0,c.multiplier(c.distance(at))-1)*(c.explosive()?2:1);
        return total;
    }
}
