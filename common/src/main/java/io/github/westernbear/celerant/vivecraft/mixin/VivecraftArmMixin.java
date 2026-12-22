package io.github.westernbear.celerant.vivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.westernbear.celerant.vivecraft.TrackingController;

/** Vivecraft bypasses the vanilla AvatarRenderer hand methods. Hide only the skin, never held items. */
@Pseudo
@Mixin(targets = "org.vivecraft.client_vr.render.VRArmRenderer", remap = false)
abstract class VivecraftArmMixin {
	@Inject(method = {"renderRightHand", "renderLeftHand"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void celerantvivecraft$hideTrackedArm(CallbackInfo ci) {
		if (TrackingController.getInstance().isTrackingActive()) ci.cancel();
	}
}
