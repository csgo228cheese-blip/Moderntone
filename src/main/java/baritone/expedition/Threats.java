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

import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.path.PathExecutor;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.utils.pathing.Favoring;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class Threats {
    record Contact(Vec3 now, Vec3 predicted, double radius, boolean urgent, boolean explosive, boolean ranged, double power) {
        Contact(Vec3 now,Vec3 predicted,double radius,boolean urgent,boolean explosive,boolean ranged) {
            this(now,predicted,radius,urgent,explosive,ranged,3);
        }
        Contact(Vec3 now, Vec3 predicted, double radius, boolean urgent) {
            this(now, predicted, radius, urgent, urgent, false);
        }
        double multiplier(double distance) {
            double risk = Math.clamp(1 - distance / radius, 0, 1);
            return 1 + (urgent ? 30 : 12) * risk * risk;
        }

        // If already within arm's reach allow escaping outward, even from the same block.
        boolean blocksRetreat(Vec3 from, Vec3 point) {
            double d = distance(point);
            return d < (urgent ? 3.0 : 1.6) && d + 0.05 < distance(from);
        }

        double distance(Vec3 point) {
            return Math.min(now.distanceTo(point), predicted.distanceTo(point));
        }
    }

    private final List<Contact> contacts = new ArrayList<>();
    private final List<String> names=new ArrayList<>();
    private List<BlockPos> sources=List.of();
    private int refreshSources;

    private void refreshSources(IPlayerContext ctx) {
        if (refreshSources-->0) return;
        refreshSources=19;
        var feet=ctx.playerFeet();
        var found=new ArrayList<BlockPos>();
        var chunks=ctx.world().getChunkSource();
        for (int dx=-2;dx<=2;dx++) for (int dz=-2;dz<=2;dz++) {
            var chunk=chunks.getChunk((feet.getX()>>4)+dx,(feet.getZ()>>4)+dz,
                    net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false);
            if (chunk==null) continue;
            for (var p:chunk.getBlockEntitiesPos()) {
                if (p.distSqr(feet)>36*36) continue;
                var state=chunk.getBlockState(p);
                if (state.is(Blocks.SPAWNER) || state.is(Blocks.TRIAL_SPAWNER) || state.is(Blocks.SCULK_SHRIEKER)
                        && state.getValue(net.minecraft.world.level.block.SculkShriekerBlock.CAN_SUMMON)) found.add(p.immutable());
            }
        }
        sources=found.stream().sorted(Comparator.comparingDouble(feet::distSqr)).limit(8).toList();
    }

    int sourceCount() { return sources.size(); }
    private void applySources(baritone.utils.pathing.Favoring costs) {
        int range=Math.clamp(baritone.Baritone.settings().mobSpawnerAvoidanceRadius.value,0,24);
        double factor=baritone.Baritone.settings().mobSpawnerAvoidanceCoefficient.value;
        if (range==0 || factor<=1) return;
        for (var center:sources) {
            for (int x=-range;x<=range;x++) for (int z=-range;z<=range;z++) {
                int remaining=range*range-x*x-z*z;
                if (remaining<0) continue;
                int height=(int)Math.sqrt(remaining);
                for (int y=-height;y<=height;y++) {
                    double weight=1+(factor-1)*(1+3.0*(remaining-y*y)/(range*range));
                    costs.discourage(baritone.api.utils.BetterBlockPos.longHash(center.getX()+x,center.getY()+y,center.getZ()+z),weight);
                }
            }
        }
    }

    String details(Vec3 player) {
        StringBuilder s=new StringBuilder("угроз=").append(contacts.size());
        for (int i=0;i<Math.min(4,contacts.size());i++) {
            s.append(" ").append(names.get(i)).append("@").append(Math.round(contacts.get(i).now.distanceTo(player)*10)/10.0);
        }
        return s.append(" источников=").append(sources.size()).toString();
    }

    private PathExecutor tracked;
    private final java.util.Set<Long> open = new java.util.HashSet<>();

    static double radius(boolean creeper, boolean lit, boolean ranged, boolean vulnerable) {
        double base = creeper ? (lit ? 10 : 7) : ranged ? 16 : 5;
        return base + (vulnerable ? 1.5 : 0);
    }

    static boolean exposed(float hp, int armor, int food) {
        return hp <= 10 || armor < 5 || food <= 6;
    }

    private static boolean canHarm(net.minecraft.world.entity.Entity entity) {
        // Tiny vanilla slimes cannot deal contact damage. Magma cubes still can.
        return !net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals("minecraft:slime") || entity.getBbWidth()>0.6f;
    }

    void scan(IPlayerContext ctx) {
        refreshSources(ctx);
        contacts.clear();
        names.clear();
        var player = ctx.player();
        boolean vulnerable = exposed(player.getHealth(), player.getArmorValue(), player.getFoodData().getFoodLevel());
        ctx.entitiesStream().filter(e -> e instanceof Mob && e.isAlive() && e.distanceToSqr(player) <= 24 * 24)
                .filter(Threats::canHarm)
                .map(e -> (Mob) e).filter(m -> m instanceof Enemy || m.getTarget() == player)
                .filter(m -> !(m instanceof EnderMan ender) || ender.isCreepy())
                .filter(m -> !(m instanceof ZombifiedPiglin) || m.isAggressive() || m.getTarget() == player)
                .filter(m -> !(m instanceof Spider) || m.isAggressive() || player.getLightLevelDependentMagicValue() < 0.5)
                .filter(m -> m instanceof Creeper && m.distanceToSqr(player) < 64 || player.hasLineOfSight(m))
                .sorted(Comparator.comparingDouble(m -> (m instanceof Creeper ? -600 : 0) + m.distanceToSqr(player))).limit(24)
                .forEach(m -> {
                    boolean lit = m instanceof Creeper c && (c.isIgnited() || c.getSwellDir() > 0);
                    boolean ranged = m instanceof RangedAttackMob || m.getType() == net.minecraft.world.entity.EntityType.SKELETON;
                    double radius = radius(m instanceof Creeper, lit, ranged, vulnerable);
                    Vec3 now = m.position();
                    Vec3 future = now.add(Math.clamp((now.x - m.xo) * 7, -2, 2), 0,
                            Math.clamp((now.z - m.zo) * 7, -2, 2));
                    boolean charged=m instanceof Creeper c && c.isPowered();
                    names.add(m.getType().getDescriptionId());
                    contacts.add(new Contact(now, future, charged ? radius+6 : radius, lit, m instanceof Creeper, ranged, charged ? 6 : 3));
                });
    }

    List<Contact> nearby(Vec3 player, boolean retreating) {
        return contacts.stream().filter(c -> c.distance(player) <= c.radius + (retreating ? 2 : 0)).toList();
    }

    List<Contact> interceptions(Vec3 at,Vec3 heading) {
        if (heading.lengthSqr()<0.1) return List.of();
        return contacts.stream().filter(c -> !c.explosive && !c.ranged && c.distance(at)<=11
                && MeleeBypass.threatens(c,at,heading)).toList();
    }

    void clear() {
        clearContacts();
        tracked = null;
        open.clear();
    }

    void clearContacts() {
        sources=List.of();
        refreshSources=0;
        contacts.clear();
    }

    boolean unsafeShortcut(Vec3 player,BlockPos pos) {
        var point=Vec3.atBottomCenterOf(pos);
        if (baritone.Baritone.settings().mobSpawnerAvoidanceCoefficient.value>1) {
            double r=Math.min(16,baritone.Baritone.settings().mobSpawnerAvoidanceRadius.value);
            for (var source:sources)
                if (source.distToCenterSqr(point)<Math.min(r*r,source.distToCenterSqr(player)-1)) return true;
        }
        if (contacts.isEmpty()) return false;
        for (var c:contacts) {
            double limit=c.explosive || c.ranged ? c.radius : 3.5;
            if (c.distance(point)<Math.min(limit,c.distance(player)-0.1)) return true;
        }
        return false;
    }

    int count() {
        return contacts.size();
    }

    void apply(Favoring costs, Vec3 player, boolean retreat) {
        applySources(costs);
        for (Contact c : contacts) {
            BlockPos center = BlockPos.containing(c.now);
            int r = (int) Math.ceil(c.radius) + 2;
            for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, -2, -r), center.offset(r, 2, r))) {
                Vec3 point = Vec3.atBottomCenterOf(p);
                double d = c.distance(point);
                if (d >= c.radius) continue;
                long key = BetterBlockPos.longHash(p.getX(), p.getY(), p.getZ());
                if (c.blocksRetreat(player, point) || !retreat && !c.ranged && d < 3.5 && d < c.distance(player)) costs.block(key);
                else costs.discourage(key, c.multiplier(d));
            }
        }
    }

    // Inspect the next six actual destinations. Do not query unloaded chunks.
    BlockPos hazard(IPlayerContext ctx, PathExecutor path) {
        if (path != tracked) {
            open.clear();
            tracked = path;
        }
        var previous = new java.util.HashSet<>(open);
        open.clear();
        var steps = path.getPath().movements();
        for (int i = path.getPosition(); i < Math.min(steps.size(), path.getPosition() + 6); i++) {
            BlockPos p = steps.get(i).getDest();
            if (!ctx.world().hasChunkAt(p)) break;
            var floor = ctx.world().getBlockState(p.below());
            var body = ctx.world().getBlockState(p);
            if (floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.LAVA) || body.is(Blocks.LAVA)
                    || body.is(Blocks.FIRE) || body.is(Blocks.SOUL_FIRE) || body.is(Blocks.CACTUS)) return p;
            var move = steps.get(i);
            if ((move instanceof MovementTraverse || move instanceof MovementDiagonal) && move.getSrc().y == p.getY()) {
                // Planned excavation and bridge construction must not be mistaken for new obstacles.
                boolean walkable = floor.isCollisionShapeFullBlock(ctx.world(), p.below())
                        && body.isAir() && ctx.world().isEmptyBlock(p.above());
                if (walkable) open.add(p.asLong());
                else if (previous.contains(p.asLong())) return p;
            }
            Vec3 point = Vec3.atBottomCenterOf(p);
            for (Contact c : contacts) {
                // Soft avoidance belongs to the search cost. Repeated cancellation here previously
                // invalidated the safe lateral route while its owner was still turning towards it.
                double limit=c.explosive || c.ranged ? c.radius : 3.5;
                if (c.distance(point)<limit && c.distance(point)<c.distance(ctx.player().position())) return p;
            }
        }
        return null;
    }
}
