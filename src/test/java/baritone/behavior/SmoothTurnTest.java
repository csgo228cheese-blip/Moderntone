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

package baritone.behavior;

import baritone.api.utils.Rotation;
import baritone.behavior.look.ForkableRandom;
import org.junit.Test;

import static org.junit.Assert.*;

public class SmoothTurnTest {
    private final SmoothTurn turn = new SmoothTurn(new ForkableRandom(47));

    @Test
    public void independentSweepsHaveEarlyPeakAndSoftLanding() {
        var traces = new java.util.HashSet<Rotation>();
        var target = new Rotation(95, 4);
        for (int seed=0;seed<128;seed++) {
            var sweep = new SmoothTurn(new ForkableRandom(seed));
            var current = new Rotation(0,0);
            int peak = 0;
            float max = 0;
            for (int t=1;t<=24;t++) {
                var next = sweep.step(current,target,7,28,true);
                float velocity = next.getYaw()-current.getYaw();
                assertTrue(velocity>=0 && velocity<=28.001);
                if (velocity>max) { peak=t; max=velocity; }
                if (t==4) traces.add(next);
                if (t>=12) assertTrue(velocity<4);
                current=next;
            }
            assertTrue(peak<=6);
            assertEquals(95,current.getYaw(),0.001);
            assertEquals(4,current.getPitch(),0.001);
        }
        assertTrue(traces.size()>120);
    }

    @Test
    public void crossesSeamInBothDirections() {
        for (int sign : new int[]{-1, 1}) {
            Rotation current = new Rotation(sign * 179, 0);
            for (int i = 0; i < 30; i++) {
                current = turn.step(current, new Rotation(-sign * 179, 0), 5, 24, true);
                assertTrue(sign * current.getYaw() >= 179 && sign * current.getYaw() <= 181);
            }
            assertEquals(sign * 181, current.getYaw(), 0);
        }
    }

    @Test
    public void limitsTravelAndSettlesWithoutOvershoot() {
        Rotation current = new Rotation(0, -90);
        for (int i = 0; i < 80; i++) {
            Rotation next = turn.step(current, new Rotation(180, 105), 5, 12, true);
            assertTrue(next.getYaw() >= current.getYaw() && next.getYaw() <= 180);
            assertTrue(next.getPitch() >= current.getPitch() && next.getPitch() <= 90);
            assertTrue(next.getYaw() - current.getYaw() <= 12.001);
            assertTrue(next.getPitch() - current.getPitch() <= 12.001);
            current = next;
        }
        assertEquals(180, current.getYaw(), 0);
        assertEquals(90, current.getPitch(), 0);
    }

    @Test
    public void reversesAndResets() {
        Rotation start = new Rotation(0, 0);
        Rotation target = new Rotation(75, -30);
        Rotation first = turn.step(start, target, 5, 24, true);
        Rotation second = turn.step(first, target, 5, 24, true);
        assertTrue(second.getYaw() > 2 * first.getYaw());
        assertTrue(turn.step(second, start, 5, 24, true).getYaw() < second.getYaw());
        turn.reset();
        assertEquals(0, turn.yawRemaining(0), 0);
        assertEquals(0, turn.pitchRemaining(0), 0);
    }

    @Test
    public void invalidSettingsStillProduceBoundedSteps() {
        Rotation result = turn.step(new Rotation(0, 0), new Rotation(170, 90), -1, Double.NaN, false);
        assertTrue(result.getYaw() > 0 && result.getYaw() <= 24);
    }

    @Test
    public void framesAreMonotoneAndDoNotAdvanceTheController() {
        Rotation current = new Rotation(0, 0);
        for (int tick = 0; tick < 30; tick++) {
            Rotation next = turn.step(current, new Rotation(130, -70), 5, 24, true);
            float last = turn.yawRemaining(0);
            assertEquals(current.getYaw(), next.getYaw() - last, 0.0001);
            for (int frame = 1; frame <= 100; frame++) {
                float remaining = turn.yawRemaining(frame / 100f);
                assertTrue(remaining >= 0 && remaining <= last);
                assertTrue(turn.pitchRemaining(frame / 100f) <= 0);
                last = remaining;
            }
            assertEquals(0, last, 0);
            current = next;
        }
        turn.reset();
        assertEquals(0, turn.yawRemaining(0.5f), 0);
    }

    @Test
    public void horizontalSweepCurvesThenMakesASeparateCorrection() {
        Rotation from = new Rotation(0, 0), target = new Rotation(120, 0);
        float arc = 0, priorSpeed = 0;
        boolean slowed = false, corrected = false;
        for (int i = 0; i < 50; i++) {
            Rotation next = turn.step(from, target, 5, 24, true);
            arc = Math.max(arc, Math.abs(next.getPitch()));
            float speed = next.getYaw() - from.getYaw();
            if (slowed && speed > priorSpeed + 0.1) corrected = true;
            if (speed < priorSpeed && speed < 2) slowed = true;
            priorSpeed = speed;
            from = next;
        }
        assertTrue(arc > 0.05);
        assertTrue(corrected);
        assertTrue(from.isReallyCloseTo(target));
    }

    @Test
    public void movingAimAndRetargetingCannotHoldTheControllerAtTheStart() {
        Rotation from = new Rotation(0, 0);
        for (int i = 0; i < 50; i++) {
            from = turn.step(from, new Rotation(i * 2, i * 0.5f), 5, 24, false);
        }
        assertTrue(from.getYaw() > 80);
        Rotation target = new Rotation(-70, 56);
        for (int i = 0; i < 45; i++) {
            from = turn.step(from, target, 5, 24, true);
        }
        assertTrue(from.isReallyCloseTo(target));
        for (int i = 0; i < 100; i++) {
            from = turn.step(from, target, 5, 24, true);
            assertTrue(from.isReallyCloseTo(target));
        }
    }

    @Test
    public void alreadyAcquiredBlockDoesNotDrift() {
        Rotation at = new Rotation(174, 27);
        for (int i = 0; i < 5000; i++) {
            at = turn.step(at, at.withPitch(at.getPitch() + 0.0001f), 5, 24, true);
        }
        assertEquals(27, at.getPitch(), 0);
    }

    @Test
    public void travelHoldsThenChangesGazeWithoutAccumulatingPitch() {
        TravelGaze gaze = new TravelGaze(new ForkableRandom(27));
        Rotation start = gaze.aim(0, 0, 0, 4, 1);
        boolean changed = false;
        for (int i = 1; i < 1000; i++) {
            Rotation next = gaze.aim(0, 0, 0, 4, 1);
            if (i < 10) assertTrue(start.isReallyCloseTo(next));
            changed |= !start.isReallyCloseTo(next);
            assertTrue(Math.abs(next.getYaw()) <= 1.21 && Math.abs(next.getPitch() - 2) <= 1.41);
        }
        assertTrue(changed);
    }

    @Test
    public void anticipatesCornersAndGradeButDoesNotTurnAcrossSwitchbacks() {
        TravelGaze gaze = new TravelGaze(new ForkableRandom(7));
        assertEquals(-5, gaze.aim(0, 3, 0, 3, 0).getYaw(), 0);
        assertEquals(0, gaze.aim(0, 0, 0, -4, 0).getYaw(), 0);
        assertTrue(gaze.aim(0, 0, 1, 4, 0).getPitch() < 2);
        assertTrue(gaze.aim(0, 0, -1, 4, 0).getPitch() > 2);
        assertEquals(2, gaze.aim(0, 0, 0, 0, Double.NaN).getPitch(), 0);
        for (int run=30;run>0;run--) assertEquals(2,gaze.aim(0,0,0,run,0).getPitch(),0);
    }

    @Test
    public void gazeFollowsContinuousCurvesAndDoesNotAccumulate() {
        var motion = new GazeMotion(new ForkableRandom(125));
        var aim = new Rotation(178, 80);
        assertSame(aim, motion.offset(aim, 0));
        assertSame(aim, motion.offset(aim, Double.NaN));
        var prev = aim;
        int changes = 0;
        for (int tick = 0; tick < 5000; tick++) {
            Rotation r = motion.offset(aim, 1);
            assertEquals(178, r.getYaw(), 0.49);
            assertEquals(80, r.getPitch(), 0.33);
            assertEquals(prev.getYaw(), r.getYaw(), 0.18);
            assertEquals(prev.getPitch(), r.getPitch(), 0.13);
            if (Math.abs(prev.getYaw() - r.getYaw()) > 0.001) changes++;
            prev = r;
        }
        assertTrue(changes > 4000);
    }
}
