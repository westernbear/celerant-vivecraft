package io.github.westernbear.celerant.vivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.westernbear.celerant.vivecraft.TrackingController;
import net.minecraft.client.Minecraft;

/** Updates the VR tracking pose once per rendered frame, before Celerant prepares avatar poses. */
@Mixin(Minecraft.class)
abstract class MinecraftRenderMixin {
	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void celerantvivecraft$updateTracking(boolean renderLevel, CallbackInfo ci) {
		TrackingController.onRenderFrame((Minecraft) (Object) this);
	}
}
