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

package baritone.utils;

import baritone.api.utils.input.Input;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;

public class PlayerMovementInput extends ClientInput {

    private final InputOverrideHandler handler;

    PlayerMovementInput(InputOverrideHandler handler) {
        this.handler = handler;
    }

    static Vec2 direction(boolean up, boolean down, boolean left, boolean right) {
        // KeyboardInput produces a unit vector. LocalPlayer applies sneak/item slowdown later.
        return new Vec2((left ? 1 : 0) - (right ? 1 : 0),
                (up ? 1 : 0) - (down ? 1 : 0)).normalized();
    }

    @Override
    public void tick() {
        boolean up = handler.isInputForcedDown(Input.MOVE_FORWARD);
        boolean down = handler.isInputForcedDown(Input.MOVE_BACK);
        boolean left = handler.isInputForcedDown(Input.MOVE_LEFT);
        boolean right = handler.isInputForcedDown(Input.MOVE_RIGHT);
        this.moveVector = direction(up, down, left, right);
        this.keyPresses = new net.minecraft.world.entity.player.Input(up, down, left, right,
                handler.isInputForcedDown(Input.JUMP), handler.isInputForcedDown(Input.SNEAK),
                handler.isInputForcedDown(Input.SPRINT));
    }
}
