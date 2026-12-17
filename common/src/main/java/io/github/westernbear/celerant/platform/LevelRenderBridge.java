package io.github.westernbear.celerant.platform;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;

public interface LevelRenderBridge {

	PoseStack poseStack();

	SubmitNodeCollector submitNodeCollector();

	CameraRenderState cameraRenderState();
}
