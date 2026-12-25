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
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

final class TaskQueue {
    record Task(String kind, List<String> arguments) {
        static Task parse(String[] args) {
            if (args.length == 0) throw usage();
            int size = args.length;
            switch (args[0]) {
                case "goto" -> {
                    if (size != 4) throw usage();
                    for (int i = 1; i < 4; i++) number(args[i], -29_999_984, 29_999_984);
                }
                case "wait" -> {
                    if (size != 2) throw usage();
                    number(args[1], 1, 3600);
                }
                case "mine" -> {
                    if (size < 3 || size > 10) throw usage();
                    number(args[1], 1, 2304);
                }
                case "depot" -> {
                    if (size != 1) throw usage();
                }
                default -> throw usage();
            }
            return new Task(args[0], List.copyOf(Arrays.asList(args).subList(1, size)));
        }

        static int number(String value, int min, int max) {
            try {
                int n = Integer.parseInt(value);
                if (n >= min && n <= max) return n;
            } catch (NumberFormatException ignored) {}
            throw new IllegalArgumentException("Ожидается целое число от " + min + " до " + max);
        }

        private static IllegalArgumentException usage() {
            return new IllegalArgumentException("#queue add goto X Y Z | mine N блок... | wait секунды | depot");
        }

        int value(int index) { return Integer.parseInt(arguments.get(index)); }

        @Override public String toString() { return kind + " " + String.join(" ", arguments); }
    }

    private final Baritone baritone;
    private final Depot depot;
    private final Deque<Task> tasks = new ArrayDeque<>();
    private boolean running;
    private Task current;
    private GoalBlock goal;
    private BlockOptionalMetaLookup ores;
    private int wait;

    TaskQueue(Baritone baritone, Depot depot) {
        this.baritone = baritone;
        this.depot = depot;
    }

    boolean running() { return running; }

    String command(String[] args) {
        String verb = args.length == 0 ? "list" : args[0];
        if (verb.equals("add")) {
            if (tasks.size() >= 32) throw new IllegalArgumentException("Максимум 32 задачи.");
            Task task = Task.parse(Arrays.copyOfRange(args, 1, args.length));
            if (task.kind.equals("mine")) {
                for (String name : task.arguments.subList(1, task.arguments.size())) {
                    Identifier id = Identifier.tryParse(name);
                    if (id == null || BuiltInRegistries.BLOCK.getOptional(id).orElse(Blocks.AIR) == Blocks.AIR) {
                        throw new IllegalArgumentException("Неизвестный блок " + name);
                    }
                }
            }
            tasks.addLast(task);
            return "Добавлено " + task;
        }
        if (args.length <= 1) {
            switch (verb) {
                case "list": return (running ? "Выполняется " : "Ожидает ") + tasks;
                case "start":
                    if (tasks.isEmpty() || running) throw new IllegalArgumentException("Очередь пуста или уже запущена.");
                    running = true;
                    return "Очередь запущена.";
                case "clear":
                    stop();
                    return "Очередь очищена. Активную работу можно остановить через #cancel.";
            }
        }
        throw new IllegalArgumentException("#queue add | list | start | clear");
    }

    void stop() {
        running = false;
        current = null;
        tasks.clear();
    }

    // Only advance after verifying the postcondition. A failed task stays at the head for retry.
    boolean tick() {
        if (!running || depot.active()) return false;
        var ctx = baritone.getPlayerContext();
        if (current != null) {
            if (current.kind.equals("wait") && --wait > 0) return true;
            if (baritone.getPathingControlManager().hasOrdinaryTask()) return false;
            if (current.kind.equals("depot") && !depot.completed()) return failed();
            if (current.kind.equals("goto") && !goal.isInGoal(ctx.playerFeet())) return failed();
            if (current.kind.equals("mine") && ctx.player().getInventory().getNonEquipmentItems().stream()
                    .filter(ores::has).mapToInt(ItemStack::getCount).sum() < current.value(0)) return failed();
            tasks.removeFirst();
            current = null;
            if (tasks.isEmpty()) {
                running = false;
                baritone.getPathingBehavior().logDirect("Очередь завершена.");
                return false;
            }
        }
        if (baritone.getPathingControlManager().hasOrdinaryTask()) return false;
        current = tasks.getFirst();
        switch (current.kind) {
            case "goto" -> {
                goal = new GoalBlock(current.value(0), current.value(1), current.value(2));
                baritone.getCustomGoalProcess().setGoalAndPath(goal);
            }
            case "mine" -> {
                ores = new BlockOptionalMetaLookup(current.arguments.stream().skip(1).toArray(String[]::new));
                baritone.getMineProcess().mine(current.value(0), ores);
            }
            case "wait" -> wait = current.value(0) * 20;
            case "depot" -> {
                try {
                    depot.command(new String[]{"run"});
                } catch (IllegalArgumentException ex) {
                    baritone.getPathingBehavior().logDirect(ex.getMessage());
                    return failed();
                }
            }
        }
        return true;
    }

    private boolean failed() {
        baritone.getPathingBehavior().logDirect("Очередь остановлена на " + current + ". Для повтора #queue start.");
        running = false;
        current = null;
        return false;
    }
}
