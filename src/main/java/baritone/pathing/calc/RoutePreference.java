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

package baritone.pathing.calc;

/** A stable preference for each destination within a single A* search. */
record RoutePreference(long seed, double variation, double turnCost) {
    RoutePreference {
        variation = Double.isFinite(variation) ? Math.clamp(variation, 0, 0.1) : 0;
        turnCost = Double.isFinite(turnCost) ? Math.clamp(turnCost, 0, 2) : 0;
    }

    double factor(long position) {
        if (variation == 0) return 1;
        // SplitMix64 finalizer. Revisiting a node must never reroll its weight.
        long x = position + seed;
        x = (x ^ (x >>> 30)) * 0xbf58476d1ce4e5b9L;
        x = (x ^ (x >>> 27)) * 0x94d049bb133111ebL;
        return 1 + variation * ((x ^ (x >>> 31)) >>> 11) * 0x1.0p-53;
    }

    double bend(int ax, int az, int bx, int bz) {
        if (turnCost == 0 || (ax == 0 && az == 0) || (bx == 0 && bz == 0)) return 0;
        int dot = ax * bx + az * bz;
        if (ax * bz == az * bx) return dot > 0 ? 0 : 2 * turnCost;
        if (dot == 0) return turnCost;
        double lengths = Math.sqrt((ax * ax + az * az) * (double) (bx * bx + bz * bz));
        return turnCost * (1 - dot / lengths);
    }
}
