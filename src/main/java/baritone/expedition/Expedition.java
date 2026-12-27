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
import baritone.utils.GameAccess;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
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
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

import static baritone.api.process.PathingCommandType.*;

/** Temporary process above normal jobs and below the explicit pause command. */
public final class Expedition extends BaritoneProcessHelper {
    private final Depot depot;
    private final Backpack backpack;
    private final TaskQueue queue;
    private final Threats threats = new Threats();
    private final Survival survivalActions;
    private TerrainMemory memory;
    private JobJournal journal;
    private IncidentHistory incidents;

    public void death(String message) {
        if (incidents==null || !Baritone.settings().deathHistory.value) return;
        try { incidents.death(tick,message); }
        catch (IOException ex) { logDirect("Не удалось записать обстоятельства смерти: "+ex.getMessage()); }
    }
    private String lastDecision="Ожидание";

    public void rememberJob(String job) {
        if (journal==null) return;
        try { journal.set(job); }
        catch (IOException e) { logDirect("Ошибка сохранения задачи: "+e.getMessage()); }
    }

    public void finished(String... kinds) {
        if (journal!=null) for (String kind:kinds) if (journal.running(kind)) rememberJob(null);
    }

    public boolean restore() {
        if (journal==null || journal.pending()==null) return false;
        if (baritone.getPathingControlManager().hasOrdinaryTask()) throw new IllegalArgumentException("Сначала остановите текущую задачу.");
        return baritone.getCommandManager().execute(journal.pending());
    }

    private Object world;
    private int tick;
    private int scanAt;
    private int replanAt;
    private int duelDeadline;
    private BlockPos escapeLeg;
    private int escapeUntil, escapeRetry;
    private int retreatAt;
    private int retryAt;
    private boolean retreating;
    private int shelteredUntil;
    private Goal taskGoal;
    private BlockPos bypass;
    private int bypassUntil;
    private Goal ownGoal;
    private PathingCommandContext travelCommand;
    private String status = "Ожидание";
    private BlockPos danger;
    private int dangerUntil;

    public Expedition(Baritone baritone) {
        super(baritone);
        survivalActions = new Survival(baritone);
        depot = new Depot(baritone);
        backpack=new Backpack(baritone);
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
                incidents=new IncidentHistory(directory);
                memory = new TerrainMemory(directory);
                journal = new JobJournal(directory);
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
        var p=ctx.player();
        if (incidents!=null && Baritone.settings().deathHistory.value && p.isAlive()
                && incidents.due(tick,isActive(),p.getHealth())) {
            String action=baritone.getMineProcess().isActive() ? baritone.getMineProcess().decision()
                    : baritone.push().isActive() ? "push" : status;
            incidents.record(tick,p.getHealth(),"еда="+p.getFoodData().getFoodLevel()+" воздух="+p.getAirSupply()
                    +" огонь="+p.isOnFire()+" лава="+p.isInLava()+" щит="+p.isBlocking()
                    +" позиция="+ctx.playerFeet().toShortString()+" "+threats.details(p.position())
                    +" "+survivalActions.assessment()+" "+action+" / "+lastDecision);
        }
        if (!p.isAlive()) stop();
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
        backpack.reset();
        memory = null;
        journal=null;
        incidents=null;
        world = null;
        tick = 0;
    }

    public void stop() {
        survivalActions.reset();
        queue.stop();
        depot.stop();
        backpack.interrupt();
        threats.clear();
        taskGoal=null; bypass=null;
        escapeLeg=null;
        duelDeadline=escapeUntil=escapeRetry=0;
        retreating = false;
        ownGoal = null;
        travelCommand = null;
        danger = null;
        dangerUntil = scanAt = replanAt = retreatAt = retryAt = shelteredUntil = 0;
        status = "Ожидание";
    }

    public static boolean foodReserve(net.minecraft.client.player.LocalPlayer player) {
        if (player.getFoodData().getFoodLevel()<17 || player.getHealth()<16 || !Baritone.settings().autoEat.value) return false;
        int total=0;
        var inv=player.getInventory();
        for (int i=-1;i<(Baritone.settings().allowInventory.value?36:9);i++) {
            var stack=i<0 ? player.getOffhandItem() : inv.getItem(i);
            if (Survival.safeFood(stack)) {
                var food=stack.get(net.minecraft.core.component.DataComponents.FOOD);
                if (food!=null) total+=food.nutrition()*stack.getCount();
            }
            if (total>=24) return true;
        }
        return false;
    }

    public boolean unsafeShortcut(BlockPos pos) {
        return pos.equals(danger) || threats.unsafeShortcut(ctx.player().position(),pos)
                || memory!=null && Baritone.settings().rememberTerrain.value && memory.dangerous(pos);
    }

    public BlockPos protectedSeal() { return survivalActions.protectedSeal(); }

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
        return ctx.player() != null && ctx.player().isAlive() && (queue.running() || backpack.active() || depot.active() || survivalActions.eating()
                || depot.failure() != null || ownGoal != null || retreating
                || baritone.getPathingControlManager().hasOrdinaryTask());
    }

    private void announce(String message) {
        if (!Objects.equals(status, message)) logDirect(message);
        status = lastDecision = message;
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
        if (survivalActions.protectedSeal()!=null) nearby=nearby.stream().filter(c->!survivalActions.blockedBySeal(c)).toList();
        if (!retreating && ownGoal==null) {
            taskGoal=baritone.getCustomGoalProcess().isActive() ? baritone.getCustomGoalProcess().getGoal() : path.getGoal();
        }
        var progress=threats.count()==0 ? Vec3.ZERO : MeleeBypass.direction(taskGoal,ctx.playerFeet());
        var unfiltered=nearby;
        if (survival && Baritone.settings().smartMobs.value) survivalActions.sense(nearby);
        else survivalActions.clearSense();
        if (!survivalActions.canEat(nearby) && survivalActions.eating()) survivalActions.release();
        if (backpack.active() && (!nearby.isEmpty() || survivalActions.incoming())) backpack.interrupt();
        if (backpack.active()) {
            release();
            announce(backpack.status());
            backpack.tick();
            return new PathingCommand(null,REQUEST_PAUSE);
        }
        boolean tunnel=survival && !depot.inMenu() && !nearby.isEmpty()
                && nearby.stream().noneMatch(c->c.ranged() || c.explosive()) && survivalActions.confined(nearby.getFirst());
        if (!tunnel) duelDeadline=0;
        if (tunnel && duelDeadline==0) duelDeadline=tick+100;
        if (tunnel && tick<duelDeadline && nearby.size()==1 && survivalActions.canDuel() && !GameAccess.screen(ctx)) {
            survivalActions.endCover();
            var command=hold("Держу проход и атакую с места.");
            if (!survivalActions.combat(nearby,tick)) {
                var aim=nearby.getFirst().now().add(0,1.25,0);
                baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(
                        ctx.playerHead(),aim,ctx.playerRotations()),true);
            }
            return command;
        }
        if (tunnel) {
            baritone.getInputOverrideHandler().clearAllKeys();
            if (survivalActions.sealPassage(nearby.getFirst(),tick)) {
                release();
                announce("Перекрываю узкий проход перед мобом.");
                return new PathingCommand(null,REQUEST_PAUSE);
            }
        }
        if (survival && !depot.inMenu() && Baritone.settings().smartMobs.value && survivalActions.defend(nearby, tick))
            return hold("Закрываюсь щитом.");
        boolean outnumbered=nearby.size()>1 || player.getHealth()<14;
        if (player.getHealth()>=14 && progress.lengthSqr()>0.1 && nearby.stream()
                .noneMatch(c->MeleeBypass.threatens(c,player.position(),progress))) outnumbered=false;
        boolean pressured=survival && outnumbered && !depot.inMenu() && !survivalActions.incoming()
                && !nearby.isEmpty() && nearby.stream().noneMatch(c->c.urgent() || c.explosive() || c.ranged());
        if (pressured && player.onGround() && !player.isInWater()) {
            if (player.getHealth()>=14 && progress.lengthSqr()>0.1 && !calcFailed && escapeLeg==null) {
                if (bypass==null || tick>=bypassUntil || ctx.playerFeet().equals(bypass)
                        || threats.unsafeShortcut(player.position(),bypass)) {
                    bypass=MeleeBypass.choose(ctx,nearby,progress);
                    bypassUntil=tick+55;
                }
                if (bypass!=null) {
                    survivalActions.endCover();
                    shelteredUntil=0;
                    retreating=true;
                    return travel(new GoalBlock(bypass),"Обхожу группу мобов.");
                }
            }
            if (calcFailed || tick>=escapeUntil || ctx.playerFeet().equals(escapeLeg)
                    || escapeLeg!=null && (threats.unsafeShortcut(player.position(),escapeLeg)
                    || !ctx.world().isEmptyBlock(escapeLeg))) escapeLeg=null;
            if (escapeLeg==null && tick>=escapeRetry && !calcFailed) {
                escapeLeg=EscapePlan.choose(ctx,nearby,player.getHealth()<14 ? Vec3.ZERO : progress);
                escapeUntil=tick+32;
                escapeRetry=tick+4;
            }
            if (escapeLeg!=null) {
                bypass=null;
                retreating=true;
                shelteredUntil=0;
                survivalActions.endCover();
                return travel(new GoalBlock(escapeLeg),"Выбираю путь отхода с учётом следующих поворотов.");
            }
        } else escapeLeg=null;
        boolean openingGap = bypass != null && !calcFailed && tick < bypassUntil
                && nearby.size() == 1 && MeleeBypass.escaping(nearby.getFirst(), player.position(),
                        player.getDeltaMovement(), Vec3.atBottomCenterOf(bypass));
        if (!openingGap && survival && !depot.inMenu() && survivalActions.combat(nearby,tick)) {
            var command=hold("Отбиваюсь от ближайшей угрозы.");
            if (survivalActions.safeBackstep(nearby.getFirst()))
                baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_BACK,true);
            return command;
        }
        if (survivalActions.incoming() && nearby.isEmpty() && survival && !depot.inMenu()) {
            retreating=true;
            return travel(new GoalRunAway(4,ctx.playerFeet()),"Ухожу с траектории стрелы.");
        }
        if (survival && !depot.inMenu() && !survivalActions.incoming() && player.getHealth()>=12
                && player.getFoodData().getFoodLevel()>6 && !player.isInWater()
                && nearby.stream().noneMatch(c -> c.ranged() || c.explosive() || c.urgent())) {
            if (bypass!=null && !calcFailed && tick<bypassUntil && !ctx.playerFeet().equals(bypass)
                    && nearby.stream().allMatch(c -> c.distance(Vec3.atBottomCenterOf(bypass))>3.6))
                return travel(new GoalBlock(bypass),"Обхожу угрозу сбоку.");
            bypass=null;
            if (nearby.isEmpty()) nearby=threats.interceptions(player.position(),progress).stream()
                    .filter(c->!survivalActions.blockedBySeal(c)).toList();
            if (!nearby.isEmpty() && nearby.stream().noneMatch(c -> MeleeBypass.threatens(c,player.position(),progress))) {
                nearby=java.util.List.of();
            } else if (!nearby.isEmpty() && !calcFailed) {
                bypass=MeleeBypass.choose(ctx,nearby,progress);
                if (bypass!=null) {
                    survivalActions.endCover();
                    retreating=true;
                    bypassUntil=tick+55;
                    shelteredUntil=0;
                    return travel(new GoalBlock(bypass),"Обхожу угрозу сбоку.");
                }
            }
        } else bypass=null;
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
        if (survival && !depot.inMenu() && survivalActions.canEat(unfiltered) && survivalActions.eat()) return hold("Ем для восстановления.");
        if (survival && Baritone.settings().survivalGuard.value && player.getHealth() <= 6
                && !player.isInLava() && !player.isOnFire() && !player.isUnderWater() && !depot.inMenu()) {
            return hold("Мало здоровья. Восстановите больше 6 HP для продолжения.");
        }
        if (survival && !depot.active() && !survivalActions.eating()) backpack.auto(tick);
        if (backpack.active()) return hold("Освобождаю место в шалкере.");
        if (depot.checkAuto()) return hold("Переношу запасную кирку на панель.");
        if (depot.failure() != null) return hold(depot.failure());
        if (scan && path.getCurrent() != null && Baritone.settings().anticipateHazards.value) {
            BlockPos risk = threats.hazard(ctx, path.getCurrent());
            if (risk != null && (tick>=replanAt || danger==null || danger.distSqr(risk)>9)) {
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
            case "why" -> {
                if (args.length==1 && args[0].equals("death"))
                    yield incidents==null || !Baritone.settings().deathHistory.value ? "История отключена." : incidents.summary();
                if (args.length!=0) throw new IllegalArgumentException("#why [death]");
                var path=baritone.getPathingBehavior();
                var route=path.getCurrent();
                var action=baritone.push().isActive() ? baritone.push().progress() : baritone.getMineProcess().isActive()
                        ? baritone.getMineProcess().decision() : "Цель "+path.getGoal();
                yield status+". "+(backpack.status().isBlank() ? "" : backpack.status()+". ")+action+". Прямой участок до "+(route==null || route.directEnd()<0 ? "—"
                        : route.getPath().positions().get(route.directEnd()).toShortString())
                        +". "+survivalActions.assessment()+". Угроз "+threats.count()+", источников "+threats.sourceCount()+". Последняя реакция: "+lastDecision+". "+path.stepMemory().reason()
                        +". Сохранено: "+(journal==null || journal.pending()==null ? "—" : journal.pending());
            }
            case "escape" -> {
                if (args.length!=0) throw new IllegalArgumentException("#escape");
                threats.scan(ctx);
                var exit=ExitSearch.choose(ctx,threats.nearby(ctx.player().position(),true));
                baritone.getCustomGoalProcess().setGoalAndPath(exit);
                rememberJob("escape");
                yield "Ищу безопасный выход.";
            }
            case "lumber" -> {
                if (args.length>1) throw new IllegalArgumentException("#lumber [количество]");
                int count=args.length==0 ? 0 : Integer.parseInt(args[0]);
                if (count<0 || count==0 && args.length>0) throw new IllegalArgumentException("Требуется положительное количество.");
                baritone.getMineProcess().lumber(count);
                rememberJob(count==0 ? "lumber" : "lumber "+count);
                yield "Заготавливаю древесину с пересадкой при наличии саженцев.";
            }
            case "queue" -> queue.command(args);
            case "depot" -> args.length>0 && args[0].equals("pack") ? backpack.command(args) : depot.command(args);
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
