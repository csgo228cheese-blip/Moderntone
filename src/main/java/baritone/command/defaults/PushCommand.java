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

import baritone.Baritone;
import baritone.api.IBaritone;
import baritone.api.command.Command;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.datatypes.RelativeBlockPos;
import baritone.api.command.exception.CommandException;
import baritone.api.command.exception.CommandInvalidStateException;
import net.minecraft.world.phys.EntityHitResult;

import java.util.List;
import java.util.stream.Stream;

final class PushCommand extends Command {
    PushCommand(IBaritone bot) { super(bot, "push"); }

    @Override public void execute(String label, IArgConsumer args) throws CommandException {
        args.requireExactly(3);
        var pos = args.getDatatypePost(RelativeBlockPos.INSTANCE, ctx.playerFeet());
        if (!(ctx.minecraft().hitResult instanceof EntityHitResult hit) || !hit.getEntity().isPushable()
                || hit.getEntity() == ctx.player() || hit.getEntity().isPassenger()) {
            throw new CommandInvalidStateException("Наведитесь на сущность, которую можно толкать.");
        }
        if (!ctx.world().getWorldBorder().isWithinBounds(pos) || ctx.world().isOutsideBuildHeight(pos))
            throw new CommandInvalidStateException("Точка вне границ мира.");
        if (!((Baritone) baritone).getPathingBehavior().isSafeToCancel())
            throw new CommandInvalidStateException("Дождитесь безопасной остановки.");
        baritone.getPathingBehavior().cancelEverything();
        ((Baritone) baritone).push().start(hit.getEntity(), pos);
        logDirect("Толкаю " + hit.getEntity().getName().getString() + " к " + pos.toShortString());
    }

    @Override public Stream<String> tabComplete(String label, IArgConsumer args) throws CommandException {
        return args.tabCompleteDatatype(RelativeBlockPos.INSTANCE);
    }

    @Override public String getShortDesc() { return "Дотолкать выбранную сущность до блока"; }
    @Override public List<String> getLongDesc() { return List.of(getShortDesc(), "> push <x> <y> <z>", "> push ~ ~ ~5"); }
}
