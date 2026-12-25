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

package baritone.launch.mixins;

import baritone.api.BaritoneAPI;
import baritone.api.utils.Rotation;
import baritone.behavior.LookBehavior;
import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow public abstract float yRot();
    @Shadow public abstract float xRot();

    @Inject(method = "setup", at = @At("RETURN"))
    private void moderntone$applyMotion(Level level, Entity entity, boolean detached, boolean mirrored,
                                        float partial, CallbackInfo ci) {
        if (detached || !(entity instanceof LocalPlayer player)) return;
        var instance = BaritoneAPI.getProvider().getBaritoneForPlayer(player);
        if (instance == null) return;
        LookBehavior look = (LookBehavior) instance.getLookBehavior();
        float yaw = look.cameraYawOffset(partial);
        float pitch = look.cameraPitchOffset(partial);
        if (yaw != 0 || pitch != 0) setRotation(yRot() + yaw, Rotation.clampPitch(xRot() + pitch));
    }
}
