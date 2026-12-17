package io.github.westernbear.celerant.client.mixin;

import io.github.westernbear.celerant.client.AvatarHandCancelProbe;
import io.github.westernbear.celerant.client.VrmRuntime;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;

import com.mojang.blaze3d.vertex.PoseStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class ItemInHandRendererMixin {

	@Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
	private void celerant$hideVanillaFirstPersonHands(float partialTick, PoseStack poseStack,
		SubmitNodeCollector collector, PlayerRenderState playerState,
		FirstPersonHandsAndItemsRenderState state, CallbackInfo callbackInfo) {
		if (VrmRuntime.getInstance().isLocalAvatarActive()) {
			AvatarHandCancelProbe.note();
			callbackInfo.cancel();
		}
	}
}
