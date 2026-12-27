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

/** Short-horizon ground collision model. Replan from measured positions after each actual tick. */
final class PushSimulation {
    record Move(Vec3 heading, boolean sprint, boolean advance, double cost) {}
    private static final double DRAG = 0.546;
    private static final double[] ANGLES = {0, 0.16, -0.16, 0.38, -0.38, 0.76, -0.76};
    private double impulse = 0.05;

    static double contactScale(double dx,double dz,double radius,double strength) {
        double separation=Math.max(Math.abs(dx),Math.abs(dz));
        if (separation>=radius || separation<0.01) return 0;
        double root=Math.sqrt(separation);
        return strength*Math.min(1,1/root)/root;
    }

    // At low speed server interpolation can hide several ticks of contact. Brake on overlap,
    // then measure the response before committing another impulse.
    enum Thrust { APPROACH, RELEASE, COAST }
    static Thrust terminal(Vec3 gap,Vec3 velocity,double radius) {
        double separation=Math.max(Math.abs(gap.x),Math.abs(gap.z));
        if (separation<radius) return Thrust.RELEASE;
        double speed=Math.max(0,velocity.dot(gap.normalize()));
        if (speed>0.075 && separation-radius<speed*1.5) return Thrust.COAST;
        return speed<0.055 || separation>radius+0.32 ? Thrust.APPROACH : Thrust.COAST;
    }

    void observe(double along, double prior) {
        double response = along - prior * DRAG;
        if (response > 0.005 && response < 0.17) impulse += 0.2 * (response - impulse);
    }

    Move choose(Vec3 player, Vec3 point, Vec3 pv, Vec3 ev, Vec3 target, Vec3 heading,
                double radius, boolean canSprint) {
        Vec3 forward = heading.normalize();
        Move best = new Move(forward, false, false, Double.POSITIVE_INFINITY);
        // Try committing for one, three or seven ticks, then coasting to evaluate overshoot.
        for (double angle : ANGLES) {
            Vec3 dir = forward.yRot((float) angle);
            for (int mode = 0; mode <= (canSprint ? 2 : 1); mode++) {
                if (mode == 0 && angle != 0) continue;
                for (int pulse : new int[]{1, 3, 7}) {
                    double acceleration = mode == 0 ? 0 : mode == 1 ? 0.098 : 0.1274;
                    double score = predict(player, point, pv, ev, target, dir, radius, acceleration, pulse);
                    if (score < best.cost) best = new Move(dir, mode == 2, mode != 0, score);
                    if (mode == 0) break;
                }
            }
        }
        return best;
    }

    private double predict(Vec3 player, Vec3 point, Vec3 pv, Vec3 ev, Vec3 goal, Vec3 dir,
                           double radius, double acceleration, int pulse) {
        double x = player.x, z = player.z, tx = point.x, tz = point.z;
        double vx = pv.x, vz = pv.z, ux = ev.x, uz = ev.z;
        double distance = point.subtract(goal).horizontalDistance();
        double ax = (goal.x - tx) / Math.max(distance, 0.01), az = (goal.z - tz) / Math.max(distance, 0.01);
        double total = 0;
        for (int i = 0; i < 9; i++) {
            vx = DRAG * vx + (i < pulse ? acceleration * dir.x : 0);
            vz = DRAG * vz + (i < pulse ? acceleration * dir.z : 0);
            ux *= DRAG;
            uz *= DRAG;
            x += vx;
            z += vz;
            double dx = tx - x, dz = tz - z, gap = Math.hypot(dx, dz);
            double kick=contactScale(dx,dz,radius,impulse);
            if (kick>0) {
                ux += dx * kick;
                uz += dz * kick;
                vx -= dx * kick;
                vz -= dz * kick;
            }
            tx += ux;
            tz += uz;
            double miss = Math.hypot(goal.x - tx, goal.z - tz);
            double cross = dx * az - dz * ax;
            double overlap = Math.max(0, 0.54 * radius - (dx * ax + dz * az));
            double cost = miss + 2.8 * cross * cross + 8 * overlap * overlap;
            if (distance > 0.65) cost += 0.44 * Math.max(0, gap - radius);
            if (miss < 0.7) cost += 1.4 * Math.hypot(ux, uz);
            total += cost * (i == 8 ? 3 : 1);
        }
        return total;
    }
}
