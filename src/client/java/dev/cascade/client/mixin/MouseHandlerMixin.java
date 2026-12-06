package dev.cascade.client.mixin;

import com.mojang.blaze3d.Blaze3D;
import dev.cascade.client.gui.RadialMenuScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets the radial menu work without a cursor: while it is open the mouse stays captured (hidden),
 * and raw mouse movement goes to the menu instead of turning the camera.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow private double accumulatedDX;
	@Shadow private double accumulatedDY;
	@Shadow private double lastHandleMovementTime;

	/** Opening a screen normally frees the cursor; keep it captured for the radial menu. */
	@Inject(method = "releaseMouse", at = @At("HEAD"), cancellable = true)
	private void cascade$keepGrabbedForRadial(CallbackInfo ci) {
		if (minecraft.gui.screen() instanceof RadialMenuScreen) ci.cancel();
	}

	/** Route mouse movement to the radial menu as a pointing direction; the camera stays still. */
	@Inject(method = "handleAccumulatedMovement", at = @At("HEAD"), cancellable = true)
	private void cascade$feedRadial(CallbackInfo ci) {
		if (minecraft.gui.screen() instanceof RadialMenuScreen radial) {
			radial.onMouseDelta(accumulatedDX, accumulatedDY);
			accumulatedDX = 0;
			accumulatedDY = 0;
			lastHandleMovementTime = Blaze3D.getTime();
			ci.cancel();
		}
	}
}
