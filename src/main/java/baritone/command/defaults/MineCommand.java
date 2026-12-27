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
import baritone.api.BaritoneAPI;
import baritone.api.command.exception.CommandInvalidStateException;
import baritone.api.IBaritone;
import baritone.api.command.Command;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.datatypes.ForBlockOptionalMeta;
import baritone.api.command.exception.CommandException;
import baritone.api.utils.BlockOptionalMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

public class MineCommand extends Command {

    public MineCommand(IBaritone baritone) {
        super(baritone, "mine");
    }

    @Override
    public void execute(String label, IArgConsumer args) throws CommandException {
        String saved = "mine "+args.rawRest().strip();
        Integer prefix = args.getAsOrDefault(Integer.class, null);
        args.requireMin(1);
        List<BlockOptionalMeta> blocks = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        while (args.hasAny()) {
            blocks.add(args.getDatatypeFor(ForBlockOptionalMeta.INSTANCE));
            if (args.hasAny() && args.peekAsOrNull(Integer.class) != null) {
                int count = args.getAs(Integer.class);
                if (count <= 0 || prefix != null || counts.size() != blocks.size() - 1)
                    throw new CommandInvalidStateException("Используйте #mine stone 64 oak_log 48");
                counts.add(count);
            }
        }
        if (prefix != null && prefix < 0 || !counts.isEmpty() && counts.size() != blocks.size())
            throw new CommandInvalidStateException("Укажите положительное количество для каждого блока");
        BaritoneAPI.getProvider().getWorldScanner().repack(ctx);
        if (counts.isEmpty()) {
            logDirect("Mining " + blocks);
            baritone.getMineProcess().mine(prefix == null ? 0 : prefix, blocks.toArray(BlockOptionalMeta[]::new));
        } else {
            ((Baritone) baritone).getMineProcess().mineBatch(blocks, counts);
        }
        ((Baritone)baritone).expedition().rememberJob(saved);
    }

    @Override
    public Stream<String> tabComplete(String label, IArgConsumer args) throws CommandException {
        args.getAsOrDefault(Integer.class, 0);
        while (args.has(2)) {
            args.getDatatypeFor(ForBlockOptionalMeta.INSTANCE);
            if (args.has(2) && args.peekAsOrNull(Integer.class) != null) args.getAs(Integer.class);
        }
        return args.tabCompleteDatatype(ForBlockOptionalMeta.INSTANCE);
    }

    @Override
    public String getShortDesc() {
        return "Mine some blocks";
    }

    @Override
    public List<String> getLongDesc() {
        return Arrays.asList(
                "The mine command allows you to tell Baritone to search for and mine individual blocks.",
                "",
                "The specified blocks can be ores, or any other block.",
                "",
                "Also see the legitMine settings (see #set l legitMine).",
                "",
                "Usage:",
                "> mine stone 64 grass_block 128 oak_log 48 - Separate inventory targets in order.",
                "> mine 64 stone deepslate - One combined inventory target.",
                "> mine diamond_ore - Mines all diamonds it can find."
        );
    }
}
