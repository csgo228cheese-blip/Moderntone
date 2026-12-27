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

import baritone.process.MineProcess;
import net.minecraft.world.phys.Vec3;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

public class ExpeditionTest {
    @Test
    public void keepMovingWhenAlreadyOpeningAGap() {
        Vec3 enemy = new Vec3(-2.4,0,0);
        var c = new Threats.Contact(enemy,enemy.scale(0.8),5,false);
        Vec3 ahead = new Vec3(6,0,1);
        assertTrue(MeleeBypass.escaping(c,Vec3.ZERO,ahead.scale(0.02),ahead));
        assertFalse(MeleeBypass.escaping(c,Vec3.ZERO,Vec3.ZERO,ahead));
        assertFalse(MeleeBypass.escaping(c,Vec3.ZERO,ahead.scale(-0.02),ahead));
        assertFalse(MeleeBypass.escaping(c,Vec3.ZERO,ahead.scale(0.02),ahead.scale(-1)));
    }

    @Test
    public void foodIsReservedUntilItCanHelp() {
        assertFalse(Survival.needFood(5, 20, 20));
        assertFalse(Survival.needFood(20, 20, 19));
        assertTrue(Survival.needFood(14, 20, 19));
        assertTrue(Survival.needFood(20, 20, 16));
    }

    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void taskGrammarSupportsOnlyFiniteJobs() {
        assertEquals(-8, task("goto -8 70 42").value(0));
        assertEquals(List.of("12", "iron_ore", "deepslate_iron_ore"), task("mine 12 iron_ore deepslate_iron_ore").arguments());
        assertEquals(20, task("wait 20").value(0));
        assertEquals("depot", task("depot").kind());
        for (String invalid : List.of("wait -1", "wait 3601", "goto 7 9", "mine 0 stone", "mine 1", "cancel", "depot off", "goto 40000000 64 0")) {
            assertThrows(IllegalArgumentException.class, () -> task(invalid));
        }
    }

    private TaskQueue.Task task(String line) {
        return TaskQueue.Task.parse(line.split(" "));
    }

    @Test
    public void queueCapacityAndCancellation() {
        TaskQueue queue = new TaskQueue(null, null);
        assertThrows(IllegalArgumentException.class, () -> queue.command(new String[]{"start"}));
        for (int i = 0; i < 32; i++) queue.command(new String[]{"add", "wait", "1"});
        assertThrows(IllegalArgumentException.class, () -> queue.command(new String[]{"add", "wait", "1"}));
        queue.command(new String[]{"start"});
        assertTrue(queue.running());
        queue.stop();
        assertFalse(queue.running());
        assertThrows(IllegalArgumentException.class, () -> queue.command(new String[]{"start"}));
    }

    @Test
    public void terrainSurvivesRestartAndIsDimensionLocal() throws Exception {
        var path = temp.newFolder().toPath();
        long now = System.currentTimeMillis();
        TerrainMemory data = new TerrainMemory(path);
        data.mark("mine-1", Long.MIN_VALUE);
        data.road(-42, now);
        data.danger(51, now);
        data.save();
        TerrainMemory copy = new TerrainMemory(path);
        assertEquals(data.summary(), copy.summary());
        assertEquals(Long.valueOf(Long.MIN_VALUE), copy.place("mine-1"));
        assertNull(new TerrainMemory(temp.newFolder().toPath()).place("mine-1"));
        copy.clearTerrain();
        assertEquals(Long.valueOf(Long.MIN_VALUE), copy.place("mine-1"));
        copy.forget("mine-1");
        copy.save();
        assertNull(new TerrainMemory(path).place("mine-1"));
    }

    @Test
    public void memoryBoundsExpiryAndMalformedLines() throws Exception {
        var path = temp.newFolder().toPath();
        Files.writeString(path.resolve("moderntone-v1.txt"), "R broken clock\np:ok 27 0\nunknown\n");
        TerrainMemory data = new TerrainMemory(path);
        assertEquals(Long.valueOf(27), data.place("ok"));
        assertThrows(IllegalArgumentException.class, () -> data.mark("../bad", 10));
        long now = System.currentTimeMillis();
        for (int i = 0; i < 5000; i++) {
            data.road(i, now);
            data.danger(i, now);
        }
        data.save();
        var file = path.resolve("moderntone-v1.txt");
        assertEquals(4096 + 128 + 1, Files.readAllLines(file).size());
        data.prune(now + 31 * 60_000L);
        data.save();
        assertEquals(4097, Files.readAllLines(file).size());
        data.prune(now + 15 * 86_400_000L);
        data.save();
        assertEquals(List.of("p:ok 27 0"), Files.readAllLines(file));
    }

    @Test
    public void lowerArmorFoodOrHealthIncreasesSeparation() {
        assertFalse(Threats.exposed(20, 15, 20));
        assertTrue(Threats.exposed(20, 0, 20));
        assertTrue(Threats.exposed(20, 15, 6));
        assertTrue(Threats.exposed(8, 15, 20));
        double melee = Threats.radius(false, false, false, false);
        assertTrue(Threats.radius(false, false, false, true) > melee);
        assertTrue(Threats.radius(false, false, true, false) > melee);
        assertTrue(Threats.radius(true, true, false, false) > Threats.radius(true, false, false, false));
    }

    @Test
    public void predictionAlsoKeepsCurrentPositionDangerous() {
        var moving = new Threats.Contact(new Vec3(5, 0, 0), new Vec3(3, 0, 0), 3.5, false);
        assertEquals(3, moving.distance(Vec3.ZERO), 0);
        assertEquals(0, moving.distance(new Vec3(5, 0, 0)), 0);
        assertEquals(0, moving.distance(new Vec3(3, 0, 0)), 0);
    }

    @Test
    public void aPursuerIsDifferentFromAnIntercept() {
        var behind = new Threats.Contact(new Vec3(0,0,-5),new Vec3(0,0,-4),6,false);
        var crossing = new Threats.Contact(new Vec3(4,0,5),new Vec3(2,0,5),6,false);
        var close = new Threats.Contact(new Vec3(0,0,-2),new Vec3(0,0,-1),6,false);
        var forward = new Vec3(0,0,1);
        assertFalse(MeleeBypass.threatens(behind,Vec3.ZERO,forward));
        assertTrue(MeleeBypass.threatens(crossing,Vec3.ZERO,forward));
        assertTrue(MeleeBypass.threatens(close,Vec3.ZERO,forward));
        assertTrue(MeleeBypass.threatens(behind,Vec3.ZERO,Vec3.ZERO));
        assertEquals(4,MeleeBypass.clearance(Vec3.ZERO,forward.scale(8),behind.predicted()),0);
        assertEquals(2,MeleeBypass.clearance(Vec3.ZERO,forward.scale(8),crossing.predicted()),0);
    }

    @Test
    public void retreatNeverPrefersWalkingThroughTheZombie() {
        var zombie = new Threats.Contact(new Vec3(2, 0, 0), new Vec3(1.7, 0, 0), 3.5, false);
        assertTrue(zombie.blocksRetreat(Vec3.ZERO, new Vec3(1, 0, 0)));
        assertFalse(zombie.blocksRetreat(Vec3.ZERO, new Vec3(-1, 0, 0)));
        assertFalse(zombie.blocksRetreat(new Vec3(1.7, 0, 0), new Vec3(1, 0, 0)));
        assertTrue(zombie.multiplier(1) > zombie.multiplier(2));
        assertEquals(1, zombie.multiplier(8), 0);
        var creeper = new Threats.Contact(Vec3.ZERO, Vec3.ZERO, 7, true);
        assertTrue(creeper.multiplier(1) > zombie.multiplier(1));
    }

    @Test
    public void miningFavorsSmallTurnsAndNeighborsAcrossYawSeam() {
        assertTrue(MineProcess.oreScore(3, 358, 0, false) < MineProcess.oreScore(2, 150, 0, false));
        assertTrue(MineProcess.oreScore(2.4, 30, 0, true) < MineProcess.oreScore(2, 30, 0, false));
        assertTrue(MineProcess.oreScore(2, 0, 10, false) < MineProcess.oreScore(2, 0, 80, false));
    }
}
