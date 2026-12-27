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

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.pathing.goals.*;
import baritone.api.process.IMineProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.cache.CachedChunk;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.BlockStateInterface;
import baritone.utils.GameAccess;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.stream.Collectors;

import static baritone.api.pathing.movement.ActionCosts.COST_INF;

/**
 * Mine blocks of a certain type
 *
 * @author leijurv
 */
public final class MineProcess extends BaritoneProcessHelper implements IMineProcess {

    private BlockOptionalMetaLookup filter;
    // Meteor Rejects 0.3 targets the release names of Meteor Baritone 1.21.11.
    // Its @Shadow writes this field directly, so it must remain the single source of truth.
    private volatile List<BlockPos> a;

    private List<BlockPos> blacklist; // inaccessible
    private BlockPos branchPoint;
    private GoalRunAway branchPointRunaway;
    private record Request(BlockOptionalMeta block, int count) {}
    private final Deque<Request> remaining = new ArrayDeque<>();
    private int desiredQuantity;

    public void mineBatch(List<BlockOptionalMeta> blocks, List<Integer> counts) {
        remaining.clear();
        for (int i = 0; i < blocks.size(); i++) remaining.addLast(new Request(blocks.get(i), counts.get(i)));
        nextRequest();
    }

    private void nextRequest() {
        Request request = remaining.removeFirst();
        logDirect("Добываю " + request.block + " до " + request.count);
        begin(request.count, new BlockOptionalMetaLookup(request.block));
    }
    private int tickCount;
    private volatile long generation;
    private final MiningSession session;
    private final DropCollector drops;
    private TreePlan tree;
    private boolean logs;
    private AccessPlan access;
    private int nextAccess;
    private final WorkSites sites=new WorkSites();
    private final Replant replant=new Replant();
    private boolean lumber;
    private String reasoning="Ищу ближайшую доступную группу";
    public String decision() {
        if (access!=null) return access.description();
        return (session.target()!=null ? "Добыча "+session.target().toShortString() : drops.busy() ? "Собираю добычу" : reasoning)
                +", локальных кандидатов "+local.size();
    }
    boolean reservedSupport(BlockPos p) { return sites.reserved(p); }
    void trackRoot(BlockPos target) { if (lumber) replant.track(ctx,target); }
    public void lumber(int count) {
        var species=net.minecraft.core.registries.BuiltInRegistries.BLOCK.stream()
                .filter(b -> b.defaultBlockState().is(BlockTags.LOGS))
                .filter(b -> {
                    var name=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath();
                    return !name.startsWith("stripped_") && (name.endsWith("_log") || name.endsWith("_stem"));
                }).toList();
        if (species.isEmpty()) throw new IllegalArgumentException("В мире не загружены породы древесины.");
        mine(count,new BlockOptionalMetaLookup(species));
        lumber=true;
    }
    private final List<BlockPos> local = new ArrayList<>();
    private BlockPos scannedFrom;
    private int revealTicks, lastRefresh, scans;
    private long scanSequence, lastApplied;
    private boolean searching, localWork;
    private final List<BlockPos> failedBreaks = new ArrayList<>();
    private final Map<BlockPos,Integer> retry = new HashMap<>();
    private final Set<BlockPos> changed = new HashSet<>();
    private final Set<BlockPos> visible = new LinkedHashSet<>();
    private final Set<BlockPos> remembered = new LinkedHashSet<>();

    public int worldScans() { return scans; }

    public void changed(BlockPos pos) {
        if (scannedFrom == null || pos.distSqr(scannedFrom) > 144) return;
        if (changed.size() >= 64) scannedFrom = null;
        else changed.add(pos.immutable());
    }

    private void refreshBlock(BlockPos p, CalculationContext exposed) {
        if (p.distToCenterSqr(ctx.playerHead()) <= 49 && ctx.world().hasChunkAt(p)
                && p.getY() >= ctx.world().getMinY() + Baritone.settings().minYLevelWhileMining.value
                && p.getY() <= Baritone.settings().maxYLevelWhileMining.value
                && filter.has(ctx.world().getBlockState(p)) && (exposed == null || isNextToAir(exposed,p))) {
            visible.add(p.immutable());
        } else visible.remove(p);
    }

    // Keep local knowledge independent of the renderer/goal cap. A late world search
    // cannot displace a live vein. Reconcile periodically for chunk replacement.
    private List<BlockPos> nearby() {
        if (Baritone.settings().legitMine.value) return knownOreLocations();
        BlockPos feet = ctx.playerFeet();
        boolean rebuild = !feet.equals(scannedFrom) || tickCount - lastRefresh >= 40;
        if (!rebuild && changed.isEmpty()) return local;
        var exposed = Baritone.settings().allowOnlyExposedOres.value ? new CalculationContext(baritone) : null;
        int range = exposed == null ? 0 : Math.max(1, Baritone.settings().allowOnlyExposedOresDistance.value);
        if (rebuild || range > 3 || changed.size() > 24) {
            scannedFrom = feet;
            lastRefresh = tickCount;
            visible.clear();
            for (var p : BlockPos.betweenClosed(feet.offset(-7,-6,-7),feet.offset(7,8,7))) refreshBlock(p, exposed);
        } else {
            for (var center : changed) {
                for (var p : BlockPos.betweenClosed(center.offset(-range,-range,-range),center.offset(range,range,range)))
                    refreshBlock(p, exposed);
            }
        }
        changed.clear();
        local.clear();
        local.addAll(visible);
        if (local.size() >= 32) local.sort(Comparator.comparingDouble(p -> workCost(feet, p)));
        else local.sort(Comparator.comparingDouble(feet::distSqr));
        // Retain small deposits as we walk away for pickup. Never accumulate a world of stone.
        remembered.removeIf(p -> p.distSqr(feet)>24*24 || !ctx.world().hasChunkAt(p)
                || !filter.has(ctx.world().getBlockState(p)));
        for (int i=0; i<Math.min(48,local.size()); i++) {
            if (remembered.size() >= 128) break;
            remembered.add(local.get(i));
        }
        return local;
    }

    private List<BlockPos> knownOreLocations() {
        return a;
    }

    public boolean needsPickaxe() {
        BlockOptionalMetaLookup active = filter;
        return active != null && active.blocks().stream()
                .anyMatch(b -> b.getBlock().defaultBlockState().is(BlockTags.MINEABLE_WITH_PICKAXE));
    }

    public boolean canHarvestTargets(ItemStack stack) {
        BlockOptionalMetaLookup active = filter;
        return active == null || active.blocks().stream().map(b -> b.getBlock().defaultBlockState())
                .filter(s -> s.is(BlockTags.MINEABLE_WITH_PICKAXE) && s.requiresCorrectToolForDrops())
                .allMatch(stack::isCorrectToolForDrops);
    }

    private int inventoryCount(BlockOptionalMetaLookup active) {
        int total=0;
        for (var stack : ctx.player().getInventory().getNonEquipmentItems()) {
            if (active.has(stack)) total+=stack.getCount();
            if (Baritone.settings().useShulkerBackpacks.value && stack.getItem() instanceof net.minecraft.world.item.BlockItem b
                    && b.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock) {
                var contents=stack.get(net.minecraft.core.component.DataComponents.CONTAINER);
                if (contents!=null) total+=GameAccess.contents(contents).filter(active::has).mapToInt(ItemStack::getCount).sum();
            }
        }
        return total;
    }

    public boolean hasQuota() {
        BlockOptionalMetaLookup active = filter;
        return active != null && desiredQuantity > 0 && inventoryCount(active) >= desiredQuantity;
    }

    public boolean matches(ItemStack stack) {
        BlockOptionalMetaLookup active = filter;
        return active != null && active.has(stack);
    }

    public static double oreScore(double distance, double yaw, double pitch, boolean adjacent) {
        return MiningSession.cost(distance, yaw, pitch, adjacent);
    }

    public MineProcess(Baritone baritone) {
        super(baritone);
        session = new MiningSession(baritone);
        drops = new DropCollector(baritone);
    }

    @Override
    public boolean isActive() {
        return filter != null;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        tickCount++;
        for (BlockPos p : failedBreaks) retry.putIfAbsent(p, tickCount + 120);
        retry.entrySet().removeIf(entry -> {
            if (entry.getValue() > tickCount) return false;
            failedBreaks.remove(entry.getKey());
            blacklist.remove(entry.getKey());
            return true;
        });
        BlockPos completed = session.completed(filter);
        if (revealTicks > 0) revealTicks--;
        if (completed != null) {
            if (lumber) replant.broken(completed);
            drops.broken(completed);
            // The server can send the adjacent ore changes several ticks after the break.
            localWork = true;
            changed(completed);
            remembered.remove(completed);
            a.remove(completed);
            if (tree == null && Baritone.settings().smartMining.value) revealTicks = 12;
        }
        // The entity may disappear this tick. Retire the previous pickup pulse
        // before observe() removes its owner, including transitions between quotas.
        if (drops.collecting() && isSafeToCancel) baritone.getInputOverrideHandler().clearAllKeys();
        drops.observe(filter);
        if (access!=null) {
            boolean enough=desiredQuantity>0 && inventoryCount(filter)+drops.expected(filter)>=desiredQuantity;
            var step=access.tick(session,filter,failedBreaks,calcFailed,isSafeToCancel,enough);
            if (step!=null) return step;
            boolean failure=access.failed();
            access=null;
            nextAccess=tickCount+40;
            if (failure) { cancel(); return null; }
            scannedFrom=null;
            return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
        }
        if (logs && tree == null && !calcFailed && !hasQuota() && session.target() == null && !drops.busy()
                && isSafeToCancel && ctx.player().onGround() && Baritone.settings().smartMining.value
                && Baritone.settings().allowBreak.value && !Baritone.settings().legitMine.value
                && !Baritone.settings().allowOnlyExposedOres.value) {
            tree = TreePlan.discover(baritone, filter, nearby());
        }
        if (tree != null) {
            baritone.getInputOverrideHandler().clearAllKeys();
            var action = tree.tick(session, filter, failedBreaks, calcFailed, isSafeToCancel);
            if (action != null) return action;
            boolean failure = tree.failed();
            tree = null;
            if (failure) {
                cancel();
                return null;
            }
            if (drops.busy()) {
                var pickup = drops.collect(false);
                if (pickup != null) return pickup;
            }
        }
        if (isSafeToCancel && session.target() == null && drops.busy()) {
            boolean finish = desiredQuantity > 0 && inventoryCount(filter) + drops.expected(filter) >= desiredQuantity;
            // Do not interrupt a continuous sweep to collect every third item.
            boolean continueRow = session.inStroke() && !drops.collecting() && session.hasNeighbor(nearby(), filter, failedBreaks);
            boolean pickupFailed = calcFailed && drops.collecting();
            if (finish || !continueRow) baritone.getInputOverrideHandler().clearAllKeys();
            PathingCommand pickup = !finish && continueRow ? null : drops.collect(pickupFailed);
            if (pickupFailed) calcFailed = false;
            if (pickup != null) return pickup;
        }
        if (lumber && tree==null && session.target()==null && replant.pending()) {
            if (!isSafeToCancel) return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
            if (replant.plant(baritone,ctx)) return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
        }
        if (hasQuota()) {
            baritone.getInputOverrideHandler().clearAllKeys();
            logDirect("Collected at least " + desiredQuantity + " valid items");
            if (!remaining.isEmpty()) {
                nextRequest();
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            baritone.expedition().finished("mine","lumber");
            cancel();
            return null;
        }
        boolean smart = Baritone.settings().smartMining.value;
        if (calcFailed) {
            // A failed stance is not evidence that the nearest ore is unreachable.
            if (sites.failed(ctx.player().tickCount)) calcFailed = false;
        }
        if (calcFailed && smart && isSafeToCancel && ctx.player().onGround() && Baritone.settings().allowBreak.value) {
            baritone.getInputOverrideHandler().clearAllKeys();
            if (session.work(nearby(), filter, failedBreaks, null))
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (calcFailed) {
            if (!knownOreLocations().isEmpty() && Baritone.settings().blacklistClosestOnFailure.value) {
                logDirect("Unable to find any path to " + filter + ", blacklisting presumably unreachable closest instance...");
                if (Baritone.settings().notificationOnMineFail.value) {
                    logNotification("Unable to find any path to " + filter + ", blacklisting presumably unreachable closest instance...", true);
                }
                knownOreLocations().stream().min(Comparator.comparingDouble(ctx.playerFeet()::distSqr)).ifPresent(p -> {
                    blacklist.add(p);
                    retry.put(p, tickCount + 100);
                });
                knownOreLocations().removeIf(blacklist::contains);
            } else {
                logDirect("Unable to find any path to " + filter + ", canceling mine");
                if (Baritone.settings().notificationOnMineFail.value) {
                    logNotification("Unable to find any path to " + filter + ", canceling mine", true);
                }
                cancel();
                return null;
            }
        }

        int mineGoalUpdateInterval = Baritone.settings().mineGoalUpdateInterval.value;
        List<BlockPos> curr = new ArrayList<>(knownOreLocations());
        if (mineGoalUpdateInterval > 0 && tickCount % mineGoalUpdateInterval == 0 && !searching
                && (!smart || (session.target() == null && revealTicks == 0 && !drops.busy()
                && curr.stream().noneMatch(p -> p.distSqr(ctx.playerFeet()) <= 24*24)
                && nearby().isEmpty()))) {
            a(curr, new CalculationContext(baritone, true));
        }
        if (Baritone.settings().legitMine.value) {
            if (!addNearby()) {
                cancel();
                return null;
            }
        }
        Optional<BlockPos> shaft = curr.stream()
                .filter(pos -> pos.getX() == ctx.playerFeet().getX() && pos.getZ() == ctx.playerFeet().getZ())
                .filter(pos -> pos.getY() >= ctx.playerFeet().getY())
                .filter(pos -> !(BlockStateInterface.get(ctx, pos).getBlock() instanceof AirBlock)) // after breaking a block, it takes mineGoalUpdateInterval ticks for it to actually update this list =(
                .min(Comparator.comparingDouble(ctx.playerFeet().above()::distSqr));
        baritone.getInputOverrideHandler().clearAllKeys();
        if (Baritone.settings().smartMining.value && isSafeToCancel && ctx.player().onGround()
                && Baritone.settings().allowBreak.value && session.work(nearby(), filter, failedBreaks, null)) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (isSafeToCancel && drops.busy()) {
            var pickup = drops.collect(calcFailed);
            if (pickup != null) return pickup;
        }
        if (revealTicks > 0 && isSafeToCancel && ctx.player().onGround())
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        if (smart && isSafeToCancel && tickCount>=nextAccess && ctx.player().onGround()
                && Baritone.settings().allowBreak.value
                && !Baritone.settings().legitMine.value && !drops.busy() && session.target()==null) {
            nextAccess=tickCount+15;
            int needed=desiredQuantity>0 ? desiredQuantity-inventoryCount(filter) : 12;
            access=AccessPlan.find(baritone,filter,nearby(),exclusions(),needed);
            if (access!=null) {
                baritone.getPathingBehavior().cancelSegmentIfSafe();
                logDirect(access.description());
                return new PathingCommand(null,PathingCommandType.REQUEST_PAUSE);
            }
        }
        if (shaft.isPresent() && ctx.player().onGround() && filter.has(ctx.world().getBlockState(shaft.get()))
                && !failedBreaks.contains(shaft.get())) {
            BlockPos pos = shaft.get();
            BlockState state = baritone.bsi.get0(pos);
            if (!MovementHelper.avoidBreaking(baritone.bsi, pos.getX(), pos.getY(), pos.getZ(), state)) {
                Optional<Rotation> rot = RotationUtils.reachable(ctx, pos);
                if (rot.isPresent() && isSafeToCancel) {
                    baritone.getLookBehavior().updateTarget(rot.get(), true);
                    MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(pos));
                    if (ctx.isLookingAt(pos) || ctx.playerRotations().isReallyCloseTo(rot.get())) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                    }
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }
            }
        }
        PathingCommand command = updateGoal();
        if (command == null) {
            // none in range
            // maybe say something in chat? (ahem impact)
            cancel();
            return null;
        }
        return command;
    }


    @Override
    public void onLostControl() {
        mine(0, (BlockOptionalMetaLookup) null);
    }

    @Override
    public String displayName0() {
        return "Mine " + filter;
    }

    private PathingCommand updateGoal() {
        BlockOptionalMetaLookup filter = filterFilter();
        if (filter == null) {
            return null;
        }

        boolean legit = Baritone.settings().legitMine.value;
        List<BlockPos> locs = new ArrayList<>(knownOreLocations());
        if (!legit && Baritone.settings().smartMining.value) {
            var fresh = nearby();
            // Apply the display limit after checking reachability and safety, so a
            // rejected first block cannot hide the next usable one.
            int limit = Math.max(48, Baritone.settings().mineMaxOreLocationsCount.value);
            for (var pos : remembered) {
                if (!visible.contains(pos)) locs.add(pos);
            }
            for (var pos : fresh) {
                if (limit <= 0) break;
                if (!blacklist.contains(pos) && !failedBreaks.contains(pos)) {
                    locs.add(pos);
                    limit--;
                }
            }
        }
        if (!locs.isEmpty()) {
            CalculationContext context = new CalculationContext(baritone);
            List<BlockPos> locs2 = prune(context, locs, filter, Baritone.settings().mineMaxOreLocationsCount.value, exclusions(), droppedItemsScan());
            if (locs2.isEmpty()) {
                this.a = new ArrayList<>();
            } else {
                this.a = locs2;
                if (!legit && !logs && Baritone.settings().smartMining.value) {
                    var site=sites.choose(ctx,locs2,ctx.player().tickCount);
                    if (site!=null && !ctx.playerFeet().equals(site.feet())) {
                        reasoning="Позиция "+site.feet().toShortString()+", доступно "+site.count()
                                +", оценка "+Math.round(site.rate())+" блоков/мин, обратный путь "+(site.wayBack().size()-1)+" шагов";
                        return new PathingCommand(new GoalBlock(site.feet()),PathingCommandType.REVALIDATE_GOAL_AND_PATH);
                    }
                }
                // The fallback goal requires standing inside the target column, at y, y-1 or y-2.
                // Only filter after testing adjacent work sites and temporary access. Do not blacklist
                // the deposit: another tool, support or nearby position may make it useful again.
                if (!legit && !logs && Baritone.settings().smartMining.value && !context.hasThrowaway) {
                    var supported=locs2.stream().filter(pos->!floatingGoal(pos)).toList();
                    if (supported.isEmpty()) {
                        logDirect("Нет опоры под целями и доступной позиции для добычи.");
                        return null;
                    }
                    locs2=new ArrayList<>(supported);
                    this.a=locs2;
                }
                var goals=locs2;
                Goal goal = new GoalComposite(goals.stream().map(loc -> coalesce(loc, goals, context)).toArray(Goal[]::new));
                return new PathingCommand(goal, legit ? PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH : PathingCommandType.REVALIDATE_GOAL_AND_PATH);
            }
        }
        if (!searching && !legit && Baritone.settings().smartMining.value && (localWork || scans == 0)
                && Baritone.settings().mineGoalUpdateInterval.value > 0) {
            remembered.clear();
            a(new ArrayList<>(), new CalculationContext(baritone, true));
        }
        if (searching) return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        // we don't know any ore locations at the moment
        if (!legit && !Baritone.settings().exploreForBlocks.value) {
            return null;
        }
        // only when we should explore for blocks or are in legit mode we do this
        int y = Baritone.settings().legitMineYLevel.value;
        if (branchPoint == null) {
            /*if (!baritone.getPathingBehavior().isPathing() && playerFeet().y == y) {
                // cool, path is over and we are at desired y
                branchPoint = playerFeet();
                branchPointRunaway = null;
            } else {
                return new GoalYLevel(y);
            }*/
            branchPoint = ctx.playerFeet();
        }
        // TODO shaft mode, mine 1x1 shafts to either side
        // TODO also, see if the GoalRunAway with maintain Y at 11 works even from the surface
        if (branchPointRunaway == null) {
            branchPointRunaway = new GoalRunAway(1, y, branchPoint) {
                @Override
                public boolean isInGoal(int x, int y, int z) {
                    return false;
                }

                @Override
                public double heuristic() {
                    return Double.NEGATIVE_INFINITY;
                }
            };
        }
        return new PathingCommand(branchPointRunaway, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    private List<BlockPos> exclusions() {
        List<BlockPos> result = new ArrayList<>(blacklist);
        result.addAll(failedBreaks);
        return result;
    }

    // OreSim injects at HEAD of this exact two-argument rescan method and may cancel it.
    private void a(List<BlockPos> already, CalculationContext context) {
        long job = generation, sequence = ++scanSequence;
        BlockOptionalMetaLookup filter = filterFilter();
        if (filter == null) {
            return;
        }
        if (Baritone.settings().legitMine.value) {
            return;
        }
        // Run the mixin and snapshot the job on the client thread. Only the search runs in the pool.
        List<BlockPos> dropped = droppedItemsScan();
        List<BlockPos> excluded = exclusions();
        int limit = Baritone.settings().mineMaxOreLocationsCount.value;
        localWork = false;
        scans++;
        searching = true;
        var client = ctx.minecraft();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            if (job != generation) return List.<BlockPos>of();
            List<BlockPos> locs = searchWorld(context, filter, limit, already, excluded, dropped);
            locs.addAll(dropped);
            return locs;
        }, Baritone.getExecutor()).whenCompleteAsync((locations, error) -> {
            if (job != generation) return;
            searching = false;
            if (error != null) {
                error.printStackTrace();
                logDirect("Не удалось обновить список блоков. Проверяю ближайшие цели.");
                return;
            }
            acceptScan(job, sequence, filter, locations);
        }, client);
    }

    private void acceptScan(long job, long sequence, BlockOptionalMetaLookup filter, List<BlockPos> locs) {
        if (job != generation || sequence <= lastApplied) return;
        lastApplied = sequence;
        // Merge on the client thread. The worker may have started before an ore was exposed.
        if (Baritone.settings().smartMining.value) {
            if (session.target() != null) return;
            var fresh = nearby();
            if (!fresh.isEmpty()) {
                var merged = new ArrayList<>(fresh.subList(0,Math.min(48,fresh.size())));
                merged.addAll(locs);
                locs = prune(new CalculationContext(baritone), merged, filter,
                        Baritone.settings().mineMaxOreLocationsCount.value, exclusions(), droppedItemsScan());
            }
        }
        if (tree != null || locs.isEmpty() && (revealTicks > 0 || session.target() != null || drops.busy())) return;
        if (locs.isEmpty() && !Baritone.settings().exploreForBlocks.value) {
            logDirect("No locations for " + filter + " known, cancelling");
            if (Baritone.settings().notificationOnMineFail.value) {
                logNotification("No locations for " + filter + " known, cancelling", true);
            }
            cancel();
            return;
        }
        int limit = Math.max(0, Baritone.settings().mineMaxOreLocationsCount.value);
        this.a = locs.size() <= limit ? locs : new ArrayList<>(locs.subList(0, limit));
    }

    private boolean internalMiningGoal(BlockPos pos, CalculationContext context, List<BlockPos> locs) {
        // Here, BlockStateInterface is used because the position may be in a cached chunk (the targeted block is one that is kept track of)
        if (locs.contains(pos)) {
            return true;
        }
        BlockState state = context.bsi.get0(pos);
        if (Baritone.settings().internalMiningAirException.value && state.getBlock() instanceof AirBlock) {
            return true;
        }
        return filter.has(state) && plausibleToBreak(context, pos);
    }

    private boolean floatingGoal(BlockPos target) {
        if (target.getY()<ctx.playerFeet().getY()+5 || target.distSqr(ctx.playerFeet())>81
                || !ctx.world().hasChunkAt(target) || !filter.has(ctx.world().getBlockState(target))) return false;
        for (int depth=1;depth<=3;depth++) if (!ctx.world().isEmptyBlock(target.below(depth))) return false;
        return true;
    }

    private Goal coalesce(BlockPos loc, List<BlockPos> locs, CalculationContext context) {
        boolean assumeVerticalShaftMine = !(baritone.bsi.get0(loc.above()).getBlock() instanceof FallingBlock);
        if (!Baritone.settings().forceInternalMining.value) {
            if (assumeVerticalShaftMine) {
                // we can get directly below the block
                return new GoalThreeBlocks(loc);
            } else {
                // we need to get feet or head into the block
                return new GoalTwoBlocks(loc);
            }
        }
        boolean upwardGoal = internalMiningGoal(loc.above(), context, locs);
        boolean downwardGoal = internalMiningGoal(loc.below(), context, locs);
        boolean doubleDownwardGoal = internalMiningGoal(loc.below(2), context, locs);
        if (upwardGoal == downwardGoal) { // symmetric
            if (doubleDownwardGoal && assumeVerticalShaftMine) {
                // we have a checkerboard like pattern
                // this one, and the one two below it
                // therefore it's fine to path to immediately below this one, since your feet will be in the doubleDownwardGoal
                // but only if assumeVerticalShaftMine
                return new GoalThreeBlocks(loc);
            } else {
                // this block has nothing interesting two below, but is symmetric vertically so we can get either feet or head into it
                return new GoalTwoBlocks(loc);
            }
        }
        if (upwardGoal) {
            // downwardGoal known to be false
            // ignore the gap then potential doubleDownward, because we want to path feet into this one and head into upwardGoal
            return new GoalBlock(loc);
        }
        // upwardGoal known to be false, downwardGoal known to be true
        if (doubleDownwardGoal && assumeVerticalShaftMine) {
            // this block and two below it are goals
            // path into the center of the one below, because that includes directly below this one
            return new GoalTwoBlocks(loc.below());
        }
        // upwardGoal false, downwardGoal true, doubleDownwardGoal false
        // just this block and the one immediately below, no others
        return new GoalBlock(loc.below());
    }

    private static class GoalThreeBlocks extends GoalTwoBlocks {

        public GoalThreeBlocks(BlockPos pos) {
            super(pos);
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return x == this.x && (y == this.y || y == this.y - 1 || y == this.y - 2) && z == this.z;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            int xDiff = x - this.x;
            int yDiff = y - this.y;
            int zDiff = z - this.z;
            return GoalBlock.calculate(xDiff, yDiff < -1 ? yDiff + 2 : yDiff == -1 ? 0 : yDiff, zDiff);
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 393857768;
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalThreeBlocks{x=%s,y=%s,z=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z)
            );
        }
    }

    public List<BlockPos> droppedItemsScan() {
        if (!Baritone.settings().mineScanDroppedItems.value) {
            return new ArrayList<>();
        }
        List<BlockPos> ret = new ArrayList<>();
        for (Entity entity : ((ClientLevel) ctx.world()).entitiesForRendering()) {
            if (entity instanceof ItemEntity) {
                ItemEntity ei = (ItemEntity) entity;
                if (filter.has(ei.getItem()) && drops.available(ei)) {
                    ret.add(entity.blockPosition());
                }
            }
        }
        return ret;
    }

    public static List<BlockPos> searchWorld(CalculationContext ctx, BlockOptionalMetaLookup filter, int max, List<BlockPos> alreadyKnown, List<BlockPos> blacklist, List<BlockPos> dropped) {
        List<BlockPos> locs = new ArrayList<>();
        List<Block> untracked = new ArrayList<>();
        for (BlockOptionalMeta bom : filter.blocks()) {
            Block block = bom.getBlock();
            if (CachedChunk.BLOCKS_TO_KEEP_TRACK_OF.contains(block)) {
                BetterBlockPos pf = ctx.baritone.getPlayerContext().playerFeet();

                // maxRegionDistanceSq 2 means adjacent directly or adjacent diagonally; nothing further than that
                locs.addAll(ctx.worldData.getCachedWorld().getLocationsOf(
                        BlockUtils.blockToString(block),
                        Baritone.settings().maxCachedWorldScanCount.value,
                        pf.x,
                        pf.z,
                        2
                ));
            } else {
                untracked.add(block);
            }
        }

        locs = prune(ctx, locs, filter, max, blacklist, dropped);

        if (!untracked.isEmpty() || (Baritone.settings().extendCacheOnThreshold.value && locs.size() < max)) {
            locs.addAll(BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(
                    ctx.getBaritone().getPlayerContext(),
                    filter,
                    max,
                    10,
                    32
            )); // maxSearchRadius is NOT sq
        }

        locs.addAll(alreadyKnown);

        return prune(ctx, locs, filter, max, blacklist, dropped);
    }

    private boolean addNearby() {
        List<BlockPos> dropped = droppedItemsScan();
        knownOreLocations().addAll(dropped);
        BlockPos playerFeet = ctx.playerFeet();
        BlockStateInterface bsi = new BlockStateInterface(ctx);


        BlockOptionalMetaLookup filter = filterFilter();
        if (filter == null) {
            return false;
        }

        int searchDist = 10;
        double fakedBlockReachDistance = 20; // at least 10 * sqrt(3) with some extra space to account for positioning within the block
        for (int x = playerFeet.getX() - searchDist; x <= playerFeet.getX() + searchDist; x++) {
            for (int y = playerFeet.getY() - searchDist; y <= playerFeet.getY() + searchDist; y++) {
                for (int z = playerFeet.getZ() - searchDist; z <= playerFeet.getZ() + searchDist; z++) {
                    // crucial to only add blocks we can see because otherwise this
                    // is an x-ray and it'll get caught
                    if (filter.has(bsi.get0(x, y, z))) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if ((Baritone.settings().legitMineIncludeDiagonals.value && knownOreLocations().stream().anyMatch(ore -> ore.distSqr(pos) <= 2 /* sq means this is pytha dist <= sqrt(2) */)) || RotationUtils.reachable(ctx, pos, fakedBlockReachDistance).isPresent()) {
                            knownOreLocations().add(pos);
                        }
                    }
                }
            }
        }
        this.a = prune(new CalculationContext(baritone), knownOreLocations(), filter, Baritone.settings().mineMaxOreLocationsCount.value, blacklist, dropped);
        return true;
    }

    // Keep this predicate explicit. Meteor Rejects redirects the has(BlockState) call here.
    private static boolean a(CalculationContext ctx, BlockOptionalMetaLookup filter, List<BlockPos> dropped, BlockPos pos) {
        return !ctx.bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ())
                || filter.has(ctx.get(pos.getX(), pos.getY(), pos.getZ())) || dropped.contains(pos);
    }

    private static List<BlockPos> prune(CalculationContext ctx, List<BlockPos> locs2, BlockOptionalMetaLookup filter, int max, List<BlockPos> blacklist, List<BlockPos> dropped) {
        dropped.removeIf(drop -> {
            for (BlockPos pos : locs2) {
                if (pos.distSqr(drop) <= 9 && filter.has(ctx.get(pos.getX(), pos.getY(), pos.getZ())) && MineProcess.plausibleToBreak(ctx, pos)) { // TODO maybe drop also has to be supported? no lava below?
                    return true;
                }
            }
            return false;
        });
        BlockPos origin = ctx.getBaritone().getPlayerContext().player().blockPosition();
        boolean dense = locs2.size() >= 32 && Baritone.settings().smartMining.value;
        List<BlockPos> locs = locs2
                .stream()
                .distinct()

                // remove any that are within loaded chunks that aren't actually what we want
                .filter(pos -> a(ctx, filter, dropped, pos))

                // remove any that are implausible to mine (encased in bedrock, or touching lava)
                .filter(pos -> MineProcess.plausibleToBreak(ctx, pos))

                .filter(pos -> {
                    if (Baritone.settings().allowOnlyExposedOres.value) {
                        return isNextToAir(ctx, pos);
                    } else {
                        return true;
                    }
                })

                .filter(pos -> pos.getY() >= Baritone.settings().minYLevelWhileMining.value + ctx.world.dimensionType().minY())

                .filter(pos -> pos.getY() <= Baritone.settings().maxYLevelWhileMining.value)

                .filter(pos -> !blacklist.contains(pos))

                .sorted(Comparator.comparingDouble(p -> dense ? workCost(origin, p) : origin.distSqr(p)))
                .collect(Collectors.toList());

        if (locs.size() > max) {
            return locs.subList(0, max);
        }
        return locs;
    }

    public static double workCost(BlockPos origin, BlockPos target) {
        int dy = target.getY() - origin.getY();
        return origin.distSqr(target) + 6.0 * Math.max(0, -dy) * Math.max(0, -dy) + Math.max(0, dy - 2) * 4.0;
    }

    public static boolean isNextToAir(CalculationContext ctx, BlockPos pos) {
        int radius = Baritone.settings().allowOnlyExposedOresDistance.value;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) <= radius
                            && MovementHelper.isTransparent(ctx.getBlock(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }


    public static boolean plausibleToBreak(CalculationContext ctx, BlockPos pos) {
        BlockState state = ctx.bsi.get0(pos);
        if (MovementHelper.getMiningDurationTicks(ctx, pos.getX(), pos.getY(), pos.getZ(), state, true) >= COST_INF) {
            return false;
        }
        if (MovementHelper.avoidBreaking(ctx.bsi, pos.getX(), pos.getY(), pos.getZ(), state)) {
            return false;
        }

        // bedrock above and below makes it implausible, otherwise we're good
        return !(ctx.bsi.get0(pos.above()).getBlock() == Blocks.BEDROCK && ctx.bsi.get0(pos.below()).getBlock() == Blocks.BEDROCK);
    }

    @Override
    public void mineByName(int quantity, String... blocks) {
        mine(quantity, new BlockOptionalMetaLookup(blocks));
    }

    @Override
    public void mine(int quantity, BlockOptionalMetaLookup filter) {
        remaining.clear();
        begin(quantity, filter);
    }

    private void begin(int quantity, BlockOptionalMetaLookup filter) {
        lumber=false;
        replant.reset();
        if (access!=null) baritone.getInputOverrideHandler().clearAllKeys();
        access=null;
        nextAccess=0;
        sites.reset();
        generation++;
        searching = localWork = false;
        if (filter != null) scans = 0;
        changed.clear();
        visible.clear();
        remembered.clear();
        retry.clear();
        tickCount = 0;
        revealTicks = 0;
        failedBreaks.clear();
        scannedFrom = null;
        local.clear();
        tree = null;
        logs = filter != null && filter.blocks().stream().anyMatch(b -> b.getBlock().defaultBlockState().is(BlockTags.LOGS));
        if (session.target() != null) baritone.getInputOverrideHandler().clearAllKeys();
        session.reset();
        drops.reset();
        this.filter = filter;
        if (this.filterFilter() == null) {
            this.filter = null;
        }
        this.desiredQuantity = quantity;
        this.a = new ArrayList<>();
        this.blacklist = new ArrayList<>();
        this.branchPoint = null;
        this.branchPointRunaway = null;
        if (this.filter != null && (!Baritone.settings().smartMining.value
                || Baritone.settings().legitMine.value || nearby().isEmpty() || Baritone.settings().mineGoalUpdateInterval.value <= 0)) {
            a(new ArrayList<>(), new CalculationContext(baritone, true));
        }
    }

    private BlockOptionalMetaLookup filterFilter() {
        if (this.filter == null) {
            return null;
        }
        if (!Baritone.settings().allowBreak.value) {
            BlockOptionalMetaLookup f = new BlockOptionalMetaLookup(this.filter.blocks()
                    .stream()
                    .filter(e -> Baritone.settings().allowBreakAnyway.value.contains(e.getBlock()))
                    .toArray(BlockOptionalMeta[]::new));
            if (f.blocks().isEmpty()) {
                logDirect("Unable to mine when allowBreak is false and target block is not in allowBreakAnyway!");
                return null;
            }
            return f;
        }
        return filter;
    }
}
