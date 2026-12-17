package io.github.westernbear.celerant.client.remote;

import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.loco.LocoParams;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
public final class RemoteLocoApplicator {
	private RemoteLocoApplicator() {
	}

	public static String summarize() {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return "no level";
		}
		StringBuilder sb = new StringBuilder();
		for (Player player : client.level.players()) {
			if (client.player != null && player.getUUID().equals(client.player.getUUID())) {
				continue;
			}
			LocoParams loco = CelerantNetworking.remoteLoco(player.getUUID());
			RemoteAvatarManager.RemoteSlot slot = RemoteAvatarManager.get(player.getUUID());
			sb.append(player.getGameProfile().name())
				.append(" mag=").append(String.format("%.2f", loco.velocityMagnitude()))
				.append(" avatar=").append(slot != null && slot.ready() ? slot.avatarId() : "-")
				.append('\n');
		}
		return sb.isEmpty() ? "no remotes" : sb.toString();
	}
}
