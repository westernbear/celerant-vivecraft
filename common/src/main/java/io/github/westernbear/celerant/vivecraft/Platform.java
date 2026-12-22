package io.github.westernbear.celerant.vivecraft;

/** Loader services the common module needs. Implemented by the Fabric and NeoForge modules. */
public interface Platform {
	boolean isModLoaded(String modId);

	/** Registers a callback fired when the local client leaves a world or disconnects. */
	void onClientPlayerQuit(Runnable callback);
}
