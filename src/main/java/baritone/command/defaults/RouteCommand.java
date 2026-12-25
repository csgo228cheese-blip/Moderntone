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

package baritone.command.defaults;

import baritone.api.IBaritone;
import baritone.api.command.Command;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.exception.CommandException;
import baritone.api.command.exception.CommandInvalidStateException;
import baritone.behavior.PathingBehavior;

import java.util.List;
import java.util.stream.Stream;

final class RouteCommand extends Command {
    enum Action {
        INFO("routeinfo", "Показать следующие шаги и число проблемных переходов"),
        DETOUR("detour", "Запросить обход текущего перехода, сохранив цель"),
        CLEAR("forgetsteps", "Сбросить временную память о неудачных переходах");

        final String name;
        final String description;

        Action(String name, String description) {
            this.name = name;
            this.description = description;
        }
    }

    private final Action action;

    RouteCommand(IBaritone baritone, Action action) {
        super(baritone, action.name);
        this.action = action;
    }

    @Override
    public void execute(String label, IArgConsumer args) throws CommandException {
        args.requireMax(0);
        PathingBehavior pathing = (PathingBehavior) baritone.getPathingBehavior();
        var executor = pathing.getCurrent();
        var memory = pathing.stepMemory();
        switch (action) {
            case CLEAR -> {
                int count = memory.size();
                memory.clear();
                logDirect("Удалено переходов — " + count + ". Изменения учтутся при следующем расчёте.");
            }
            case DETOUR -> {
                if (executor == null || !pathing.isPathing()) {
                    throw new CommandInvalidStateException("Нет активного маршрута.");
                }
                if (!executor.requestDetour()) {
                    throw new CommandInvalidStateException("Дождитесь безопасной остановки на земле.");
                }
                logDirect("Запрошен обход. Если обхода нет, путь может остаться прежним.");
            }
            case INFO -> {
                logDirect("Проблемных переходов в памяти — " + memory.size());
                if (executor == null) {
                    logDirect(pathing.getInProgress().isPresent() ? "Идёт расчёт пути." : "Нет маршрута.");
                    return;
                }
                var steps = executor.getPath().movements();
                int index = executor.getPosition();
                if (index >= steps.size()) return;
                logDirect((pathing.isPathing() ? "Шаг " : "Пауза на шаге ") + (index + 1) + " из " + steps.size());
                logDirect("План сегмента — сломать " + executor.toBreak().size()
                        + ", поставить " + executor.toPlace().size() + " блоков.");
                for (int i = index; i < Math.min(index + 5, steps.size()); i++) {
                    var step = steps.get(i);
                    var d = step.getDirection();
                    String type = step.getClass().getSimpleName().replaceFirst("^Movement", "");
                    logDirect((i + 1) + ". " + type + "  ΔXYZ (" + d.getX() + ", " + d.getY() + ", " + d.getZ() + ")");
                }
            }
        }
    }

    @Override
    public Stream<String> tabComplete(String label, IArgConsumer args) {
        return Stream.empty();
    }

    @Override
    public String getShortDesc() {
        return action.description;
    }

    @Override
    public List<String> getLongDesc() {
        return List.of(action.description, "> " + action.name);
    }
}
