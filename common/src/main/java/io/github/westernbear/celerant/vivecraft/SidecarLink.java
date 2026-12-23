package io.github.westernbear.celerant.vivecraft;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;

import io.github.westernbear.celerant.vivecraft.VrFrame.Devices;
import io.github.westernbear.celerant.vivecraft.VrFrame.Sample;

/**
 * Localhost OSC link to the optional motion-completion sidecar (scripts/vr_mocap_helper.py).
 * Sends world-space VR device poses to the sidecar and listens for its heartbeat. While a fresh
 * heartbeat is present the sidecar is considered in control (it writes full-body bones through
 * Celerant's VMC receiver), so the addon suspends its own analytic override; when heartbeats stop
 * the analytic solver takes over again.
 */
final class SidecarLink {
	static final int DEFAULT_SEND_PORT = 39600;
	static final int DEFAULT_LISTEN_PORT = 39601;
	private static final long HEARTBEAT_TIMEOUT_MS = 1000;

	private boolean enabled;
	private int sendPort = DEFAULT_SEND_PORT;
	private int listenPort = DEFAULT_LISTEN_PORT;
	private DatagramSocket sender;
	private DatagramSocket listener;
	private Thread listenerThread;
	private volatile long lastHeartbeatMs;

	synchronized void configure(boolean enabled, int sendPort, int listenPort) {
		if (this.enabled == enabled && this.sendPort == sendPort && this.listenPort == listenPort) {
			if (enabled) return;
		}
		shutdown();
		this.enabled = enabled;
		this.sendPort = sendPort;
		this.listenPort = listenPort;
		lastHeartbeatMs = 0;
		if (!enabled) return;
		try {
			sender = new DatagramSocket();
			listener = new DatagramSocket(null);
			listener.setReuseAddress(true);
			listener.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), listenPort));
			listener.setSoTimeout(200);
			listenerThread = new Thread(this::listen, "celerant-vivecraft-sidecar");
			listenerThread.setDaemon(true);
			listenerThread.start();
		} catch (SocketException failure) {
			VivecraftAddon.LOGGER.warn("Cannot open sidecar OSC ports {} / {}", sendPort, listenPort, failure);
			shutdown();
		}
	}

	synchronized void shutdown() {
		enabled = false;
		if (sender != null) sender.close();
		if (listener != null) listener.close();
		sender = null;
		listener = null;
		listenerThread = null;
		lastHeartbeatMs = 0;
	}

	boolean enabled() {
		return enabled;
	}

	int sendPort() {
		return sendPort;
	}

	int listenPort() {
		return listenPort;
	}

	/** True when the sidecar sent a heartbeat within the timeout and is driving the avatar. */
	boolean sidecarInControl() {
		return enabled && System.currentTimeMillis() - lastHeartbeatMs <= HEARTBEAT_TIMEOUT_MS;
	}

	String status() {
		if (!enabled) return "off";
		return sidecarInControl() ? "connected" : "waiting";
	}

	/** Sends the current world-space device samples to the sidecar (best effort, localhost). */
	void send(VivecraftTracking.Samples samples) {
		if (!enabled || sender == null || samples == null) return;
		try {
			InetSocketAddress target = new InetSocketAddress(InetAddress.getLoopbackAddress(), sendPort);
			send(target, "head", samples.head());
			send(target, "waist", samples.waist());
			sendSide(target, "left", samples.left());
			sendSide(target, "right", samples.right());
		} catch (RuntimeException failure) {
			// Best-effort telemetry; never break tracking for a sidecar packet.
		}
	}

	private void sendSide(InetSocketAddress target, String prefix, Devices devices) {
		if (devices == null) return;
		send(target, prefix + "_hand", devices.hand());
		send(target, prefix + "_elbow", devices.elbow());
		send(target, prefix + "_knee", devices.knee());
		send(target, prefix + "_foot", devices.foot());
	}

	private void send(InetSocketAddress target, String name, Sample sample) {
		if (sample == null || sample.pos() == null || sample.rotation() == null) return;
		byte[] packet = OscCodec.encodeFloats("/celerantvivecraft/vr/" + name,
			(float) sample.pos().x, (float) sample.pos().y, (float) sample.pos().z,
			sample.rotation().x, sample.rotation().y, sample.rotation().z, sample.rotation().w);
		try {
			sender.send(new DatagramPacket(packet, packet.length, target));
		} catch (IOException ignored) {
			// Drop the packet; the analytic solver stays in control on heartbeat timeout.
		}
	}

	private void listen() {
		byte[] buffer = new byte[1024];
		while (!Thread.currentThread().isInterrupted()) {
			DatagramSocket socket = listener;
			if (socket == null || socket.isClosed()) return;
			try {
				DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
				socket.receive(packet);
				OscCodec.Decoded decoded = OscCodec.decode(packet.getData(), packet.getLength());
				if (decoded != null && "/celerantvivecraft/alive".equals(decoded.address())) {
					lastHeartbeatMs = System.currentTimeMillis();
				}
			} catch (java.net.SocketTimeoutException timeout) {
				// Poll loop.
			} catch (IOException | RuntimeException failure) {
				if (listener == null || listener.isClosed()) return;
			}
		}
	}
}
