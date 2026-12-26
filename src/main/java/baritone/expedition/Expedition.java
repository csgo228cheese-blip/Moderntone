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

import baritone.Baritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.process.PathingCommand;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.PathingCommandContext;
import baritone.utils.pathing.Favoring;
import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

import static baritone.api.process.PathingCommandType.*;

/** Temporary process above normal jobs and below the explicit pause command. */
public final class Expedition extends BaritoneProcessHelper {
    private final Depot depot;
    private final TaskQueue queue;
    private final Threats threats = new Threats();
    private final Survival survivalActions;
    private TerrainMemory memory;
    private Object world;
    private int tick;
    private int scanAt;
    private int replanAt;
    private int retreatAt;
    private int retryAt;
    private boolean retreating;
    private int shelteredUntil;
    private Goal ownGoal;
    private PathingCommandContext travelCommand;
    private String status = "Ожидание";
    private BlockPos danger;
    private int dangerUntil;

    public Expedition(Baritone baritone) {
        super(baritone);
        survivalActions = new Survival(baritone);
        depot = new Depot(baritone);
        queue = new TaskQueue(baritone, depot);
    }

    public void updateWorld() {
        if (world != ctx.world()) {
            resetWorld();
            world = ctx.world();
            var data = baritone.getWorldProvider().getCurrentWorld();
            var server = ctx.minecraft().getCurrentServer();
            // The upstream cache groups unrelated Realms under the same directory.
            Path directory = data == null || server != null && server.isRealm() ? null : data.directory;
            try {
                memory = new TerrainMemory(directory);
            } catch (IOException e) {
                logDirect("Не удалось открыть память мира. " + e.getMessage());
                memory = TerrainMemory.transientMemory();
            }
        }
        tick++;
        if (tick % 600 == 0) {
            memory.prune(System.currentTimeMillis());
            save();
        }
        if (!ctx.player().isAlive()) stop();
        if (tick >= dangerUntil) danger = null;
    }

    private void save() {
        if (memory == null) return;
        try {
            memory.save();
        } catch (IOException e) {
            logDirect("Не удалось сохранить память мира. " + e.getMessage());
        }
    }

    public void resetWorld() {
        save();
        stop();
        depot.reset();
        memory = null;
        world = null;
        tick = 0;
    }

    public void stop() {
        survivalActions.reset();
        queue.stop();
        depot.stop();
        threats.clear();
        retreating = false;
        ownGoal = null;
        travelCommand = null;
        danger = null;
        dangerUntil = scanAt = replanAt = retreatAt = retryAt = shelteredUntil = 0;
        status = "Ожидание";
    }

    public boolean travelling() { return ownGoal != null; }

    public void road(BlockPos pos) {
        if (memory != null && Baritone.settings().rememberTerrain.value && !retreating && !pos.equals(danger)) {
            memory.road(pos.asLong(), System.currentTimeMillis());
        }
    }

    public void applyCosts(Favoring costs) {
        if (memory != null && Baritone.settings().rememberTerrain.value) memory.apply(costs);
        if (Baritone.settings().smartMobs.value) threats.apply(costs, ctx.player().position(), retreating);
        if (Baritone.settings().anticipateHazards.value && danger != null && tick < dangerUntil) costs.discourage(BetterBlockPos.longHash(
                danger.getX(), danger.getY(), danger.getZ()), 16);
    }

    @Override public boolean isTemporary() { return true; }
    @Override public double priority() { return -0.5; }
    @Override public String displayName0() { return status; }
    @Override public void onLostControl() { survivalActions.release(); }

    @Override
    public boolean isActive() {
        return ctx.player() != null && ctx.player().isAlive() && (queue.running() || depot.active() || survivalActions.eating()
                || depot.failure() != null || ownGoal != null || retreating
                || baritone.getPathingControlManager().hasOrdinaryTask());
    }

    private void announce(String message) {
        if (!Objects.equals(status, message)) logDirect(message);
        status = message;
    }

    private void release() {
        if (ownGoal != null) {
            baritone.getPathingBehavior().cancelSegmentIfSafe();
            baritone.getPathingBehavior().secretInternalSetGoal(null);
            ownGoal = null;
            travelCommand = null;
        }
    }

    private PathingCommand hold(String message) {
        release();
        baritone.getInputOverrideHandler().clearAllKeys();
        announce(message);
        return new PathingCommand(null, REQUEST_PAUSE);
    }

    private PathingCommand travel(Goal goal, String reason) {
        var path = baritone.getPathingBehavior();
        if (!goal.equals(ownGoal)) {
            path.cancelSegmentIfSafe();
            baritone.getInputOverrideHandler().clearAllKeys();
            ownGoal = goal;
            travelCommand = new PathingCommandContext(goal, SET_GOAL_AND_PATH, new CalculationContext(baritone, true, true));
            announce(reason);
        }
        return travelCommand;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean safe) {
        var player = ctx.player();
        var path = baritone.getPathingBehavior();
        if (player.isFallFlying() || player.isPassenger() || baritone.getElytraProcess().isActive()) {
            survivalActions.release();
            return new PathingCommand(null, DEFER);
        }
        boolean survival = !player.isCreative() && !player.isSpectator();
        boolean scan = tick >= scanAt;
        if (scan) {
            scanAt = tick + 1;
            if (survival && Baritone.settings().smartMobs.value) threats.scan(ctx);
            else threats.clearContacts();
        }
        if (!safe) {
            return ownGoal == null ? new PathingCommand(null, DEFER) : travelCommand;
        }
        var nearby = threats.nearby(player.position(), retreating);
        if (!nearby.isEmpty() && survivalActions.eating()) survivalActions.release();
        if (survival && !depot.inMenu() && Baritone.settings().smartMobs.value && survivalActions.defend(nearby, tick))
            return hold("Закрываюсь щитом.");
        if (!nearby.isEmpty()) {
            if (depot.inMenu()) depot.fail("Враг рядом со складом.");
            var explosive = nearby.stream().filter(Threats.Contact::explosive)
                    .min(java.util.Comparator.comparingDouble(c -> c.distance(player.position()) - (c.urgent() ? 5 : 0))).orElse(null);
            if (explosive != null && (explosive.urgent() || explosive.distance(player.position()) < 4.5)) {
                baritone.getInputOverrideHandler().clearAllKeys();
                if (survivalActions.barrier(explosive, tick)) {
                    if (ownGoal != null) release();
                    retreating = true;
                    announce("Закрываю ноги от взрыва.");
                    return new PathingCommand(null, REQUEST_PAUSE);
                }
            }
            survivalActions.endCover();
            if (!retreating || scan && player.hurtTime > 0) {
                if (Baritone.settings().rememberTerrain.value) {
                    memory.danger(BlockPos.containing(nearby.getFirst().now()).asLong(), System.currentTimeMillis());
                }
            }
            if (retreating && calcFailed) {
                release();
                retryAt = tick + 2;
            }
            if (tick < retryAt) return hold("Путь отхода перекрыт. Повтор через секунду.");
            if (!retreating || tick >= retreatAt || ownGoal == null || ownGoal.isInGoal(ctx.playerFeet())) {
                retreating = true;
                retreatAt = tick + 20;
                if (explosive == null) {
                    BlockPos cover = survivalActions.shelter(nearby);
                    if (cover != null) {
                        shelteredUntil = tick + 38;
                        return travel(new GoalBlock(cover), "Укрываюсь от стрел.");
                    }
                }
                double distance = nearby.stream().mapToDouble(Threats.Contact::radius).max().orElse(4) + 3;
                BlockPos[] positions = nearby.stream().map(c -> BlockPos.containing(c.predicted())).toArray(BlockPos[]::new);
                return travel(new GoalRunAway(distance, positions), "Отхожу от мобов.");
            }
            return travel(ownGoal, "Отхожу от мобов.");
        }
        survivalActions.endCover();
        if (retreating) {
            if (tick < shelteredUntil && ownGoal instanceof GoalBlock && !calcFailed) {
                if (!ownGoal.isInGoal(ctx.playerFeet())) return travelCommand;
                baritone.getInputOverrideHandler().clearAllKeys();
                return new PathingCommand(null, REQUEST_PAUSE);
            }
            release();
            retreating = false;
            retryAt = 0;
        }

        int hunger = player.getFoodData().getFoodLevel();
        if (survival && !depot.inMenu() && survivalActions.eat()) return hold("Ем для восстановления.");
        if (survival && Baritone.settings().survivalGuard.value && player.getHealth() <= 6 && !depot.inMenu()) {
            return hold("Мало здоровья. Восстановите больше 6 HP для продолжения.");
        }
        if (depot.checkAuto()) return hold("Переношу запасную кирку на панель.");
        if (depot.failure() != null) return hold(depot.failure());
        if (scan && path.getCurrent() != null && Baritone.settings().anticipateHazards.value) {
            BlockPos risk = threats.hazard(ctx, path.getCurrent());
            if (risk != null && (tick >= replanAt || !risk.equals(danger))) {
                danger = risk;
                dangerUntil = tick + 60;
                replanAt = tick + 24;
                path.cancelSegmentIfSafe();
                baritone.getInputOverrideHandler().clearAllKeys();
                return new PathingCommand(null, REQUEST_PAUSE);
            }
        }
        if (depot.active()) {
            if (calcFailed && ownGoal != null) {
                depot.fail("Нет доступного пути к складу.");
                return hold(depot.failure());
            }
            if (depot.inMenu() && !depot.goal().isInGoal(ctx.playerFeet())) {
                depot.fail("Игрок отошёл от склада.");
                return hold(depot.failure());
            }
            if (!depot.goal().isInGoal(ctx.playerFeet())) {
                return travel(ownGoal == null ? depot.goal() : ownGoal, "Иду к складу.");
            }
            release();
            baritone.getInputOverrideHandler().clearAllKeys();
            depot.service();
            if (!depot.active() && depot.failure() == null) announce(depot.receipt());
            return new PathingCommand(null, REQUEST_PAUSE);
        }
        release();
        if (survival && Baritone.settings().survivalGuard.value && hunger <= 5) {
            return hold("Критический голод. Поешьте для продолжения.");
        }
        if (queue.tick()) return hold("Выполняю очередь.");
        status = "Обычное движение";
        return new PathingCommand(null, DEFER);
    }

    public String command(String label, String[] args) {
        if (memory == null) throw new IllegalArgumentException("Сначала войдите в мир.");
        return switch (label) {
            case "queue" -> queue.command(args);
            case "depot" -> depot.command(args);
            case "guard" -> {
                if (args.length != 0) throw new IllegalArgumentException("#guard");
                var p = ctx.player();
                Threats preview = new Threats();
                preview.scan(ctx);
                yield status + ". HP " + p.getHealth() + ", броня " + p.getArmorValue()
                        + ", еда " + p.getFoodData().getFoodLevel() + ", угроз " + preview.count()
                        + ", запас кирки " + (depot.needsPick() ? "мал" : "есть");
            }
            case "memory" -> memoryCommand(args);
            default -> throw new IllegalArgumentException("Неизвестная команда.");
        };
    }

    private String memoryCommand(String[] args) {
        if (args.length == 0) return memory.summary();
        if (args.length == 2 && args[0].equals("mark")) memory.mark(args[1], ctx.playerFeet().asLong());
        else if (args.length == 2 && args[0].equals("forget")) memory.forget(args[1]);
        else if (args.length == 2 && args[0].equals("goto")) {
            Long pos = memory.place(args[1]);
            if (pos == null) throw new IllegalArgumentException("Метка не найдена.");
            baritone.getCustomGoalProcess().setGoalAndPath(new GoalBlock(BlockPos.of(pos)));
        } else if (args.length == 1 && args[0].equals("danger")) {
            memory.danger(ctx.playerFeet().asLong(), System.currentTimeMillis());
        } else if (args.length == 1 && args[0].equals("clear")) memory.clearTerrain();
        else throw new IllegalArgumentException("#memory mark имя | goto имя | forget имя | danger | clear");
        save();
        return memory.summary();
    }
}
