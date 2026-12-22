#!/usr/bin/env python3
"""Prototype VR mocap sidecar for Celerant Vivecraft.

Receives sparse VR device poses over OSC, asks a pluggable motion-completion engine for a
full-body pose, and forwards bone rotations to Celerant's VMC receiver. The analytic solver in
the mod stays active as the fallback when this helper is not running or stops answering.

This prototype ships no model binaries. Implement an engine adapter for ARDY (PyTorch/CUDA) or
MotionBricks (ONNX/TensorRT) and select it with --engine; see docs/vr-mocap-research.md.

OSC input contract (from the addon, localhost UDP, default port 39600):
    /celerantvivecraft/vr/head     <x> <y> <z> <qx> <qy> <qz> <qw>
    /celerantvivecraft/vr/hand_l   ... (same layout; also hand_r, waist, foot_l, foot_r,
                                        elbow_l, elbow_r, knee_l, knee_r)

OSC output contract (to Celerant's VMC receiver, default port 39539):
    /VMC/Ext/Bone/Pos  <bone name> <x> <y> <z> <qx> <qy> <qz> <qw>
"""

from __future__ import annotations

import argparse
import math
import socket
import struct
import time
from dataclasses import dataclass, field
from typing import Dict, Iterable, Optional, Tuple

DEFAULT_LISTEN_PORT = 39600
DEFAULT_VMC_PORT = 39539
DEVICE_NAMES = ("head", "hand_l", "hand_r", "waist", "foot_l", "foot_r",
                "elbow_l", "elbow_r", "knee_l", "knee_r")
# Humanoid bones Celerant's VMC receiver understands (VRM humanoid names).
OUTPUT_BONES = ("hips", "spine", "chest", "neck", "head",
                "leftUpperArm", "leftLowerArm", "leftHand",
                "rightUpperArm", "rightLowerArm", "rightHand",
                "leftUpperLeg", "leftLowerLeg", "leftFoot",
                "rightUpperLeg", "rightLowerLeg", "rightFoot")

Pose = Tuple[float, float, float, float, float, float, float]  # x, y, z, qx, qy, qz, qw


@dataclass
class DeviceState:
    poses: Dict[str, Pose] = field(default_factory=dict)
    updated_at: float = 0.0

    def update(self, name: str, pose: Pose) -> None:
        self.poses[name] = pose
        self.updated_at = time.monotonic()

    def fresh(self, timeout: float) -> bool:
        return bool(self.poses) and time.monotonic() - self.updated_at <= timeout


class MocapEngine:
    """Adapter interface for a motion-completion backend."""

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        """Return a pose for each bone in OUTPUT_BONES given sparse device poses.

        Positions are model/world units, rotations are quaternions (x, y, z, w).
        """
        raise NotImplementedError


class PassthroughEngine(MocapEngine):
    """Identity backend: forwards device rotations to matching humanoid bones.

    Useful to validate the OSC/VMC plumbing without downloading a model. It does not synthesize
    a full body; bones without a matching device keep Celerant's current pose.
    """

    MAPPING = {
        "head": "head",
        "hand_l": "leftHand",
        "hand_r": "rightHand",
        "waist": "hips",
        "foot_l": "leftFoot",
        "foot_r": "rightFoot",
        "elbow_l": "leftLowerArm",
        "elbow_r": "rightLowerArm",
        "knee_l": "leftLowerLeg",
        "knee_r": "rightLowerLeg",
    }

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        out: Dict[str, Pose] = {}
        for device, bone in self.MAPPING.items():
            pose = devices.get(device)
            if pose is not None:
                out[bone] = pose
        return out


class ArdyEngine(MocapEngine):
    """Adapter skeleton for NVIDIA ARDY (real-time streaming, Apache-2.0).

    Steps to implement:
      1. Load the ARDY model and its SOMA skeleton (see nv-tlabs/ardy).
      2. Map device poses to SOMA end-effector constraints (head, hands, pelvis, feet).
      3. Run the streaming denoiser with the latest constraints and take the newest frame.
      4. Retarget SOMA joint rotations to VRM humanoid bones and return them here.
    """

    def __init__(self, checkpoint: Optional[str] = None, device: str = "cuda") -> None:
        self.checkpoint = checkpoint
        self.device = device

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        raise NotImplementedError("Implement the ARDY streaming adapter; see docs/vr-mocap-research.md")


class MotionBricksEngine(MocapEngine):
    """Adapter skeleton for NVIDIA MotionBricks (ONNX/TensorRT in-betweening).

    Steps to implement:
      1. Load the SOMA ONNX models from nvidia/MotionBricks.
      2. Build context/target poses from the latest VR device constraints.
      3. Sample the generated segment at the current time and retarget SOMA -> VRM humanoid.
    """

    def __init__(self, model_dir: Optional[str] = None) -> None:
        self.model_dir = model_dir

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        raise NotImplementedError("Implement the MotionBricks adapter; see docs/vr-mocap-research.md")


# --- minimal OSC codec (no external dependency) -------------------------------------------

def _read_string(data: bytes, offset: int) -> Tuple[str, int]:
    end = data.index(b"\x00", offset)
    text = data[offset:end].decode("utf-8")
    padded = (end + 4) & ~3
    return text, padded


def decode_osc(data: bytes) -> Tuple[str, list]:
    address, offset = _read_string(data, 0)
    tags, offset = _read_string(data, offset)
    if not tags.startswith(","):
        raise ValueError("OSC type tag string must start with ','")
    values = []
    for tag in tags[1:]:
        if tag == "f":
            values.append(struct.unpack_from(">f", data, offset)[0])
            offset += 4
        elif tag == "i":
            values.append(struct.unpack_from(">i", data, offset)[0])
            offset += 4
        elif tag == "s":
            text, offset = _read_string(data, offset)
            values.append(text)
        else:
            raise ValueError(f"unsupported OSC tag {tag!r}")
    return address, values


def encode_osc(address: str, tags: str, payload: bytes = b"") -> bytes:
    def pad(raw: bytes) -> bytes:
        return raw + b"\x00" * ((4 - len(raw) % 4) % 4)
    return pad(address.encode("utf-8")) + pad(("," + tags).encode("utf-8")) + payload


def encode_bone_pos(bone: str, pose: Pose) -> bytes:
    # Pose carries x y z qx qy qz qw; VMC /VMC/Ext/Bone/Pos uses the same order after the name.
    payload = pad_string(bone) + struct.pack(">fffffff", pose[0], pose[1], pose[2],
                                              pose[3], pose[4], pose[5], pose[6])
    return encode_osc("/VMC/Ext/Bone/Pos", "sffffff", payload)


def pad_string(text: str) -> bytes:
    raw = text.encode("utf-8") + b"\x00"
    return raw + b"\x00" * ((4 - len(raw) % 4) % 4)


# --- helper loop ---------------------------------------------------------------------------

class MocapHelper:
    def __init__(self, engine: MocapEngine, listen_port: int, vmc_port: int,
                 timeout: float = 0.5, vmc_host: str = "127.0.0.1") -> None:
        self.engine = engine
        self.timeout = timeout
        self.devices = DeviceState()
        self.receiver = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.receiver.bind(("127.0.0.1", listen_port))
        self.receiver.settimeout(0.05)
        self.sender = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.vmc_target = (vmc_host, vmc_port)

    def handle_packet(self, data: bytes) -> None:
        try:
            address, values = decode_osc(data)
        except (ValueError, struct.error, UnicodeDecodeError):
            return
        prefix = "/celerantvivecraft/vr/"
        if not address.startswith(prefix):
            return
        name = address[len(prefix):]
        if name not in DEVICE_NAMES or len(values) < 7:
            return
        pose = tuple(float(v) for v in values[:7])
        if not all(math.isfinite(v) for v in pose):
            return
        self.devices.update(name, pose)  # type: ignore[arg-type]

    def step(self) -> None:
        if not self.devices.fresh(self.timeout):
            return
        try:
            bones = self.engine.complete(dict(self.devices.poses))
        except NotImplementedError:
            return
        for bone, pose in bones.items():
            if bone in OUTPUT_BONES:
                self.sender.sendto(encode_bone_pos(bone, pose), self.vmc_target)

    def run(self) -> None:
        while True:
            try:
                data, _ = self.receiver.recvfrom(65535)
                self.handle_packet(data)
            except socket.timeout:
                pass
            self.step()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine", choices=["passthrough", "ardy", "motionbricks"],
                        default="passthrough")
    parser.add_argument("--listen-port", type=int, default=DEFAULT_LISTEN_PORT)
    parser.add_argument("--vmc-port", type=int, default=DEFAULT_VMC_PORT)
    parser.add_argument("--checkpoint", default=None)
    parser.add_argument("--device", default="cuda")
    args = parser.parse_args()
    if args.engine == "ardy":
        engine: MocapEngine = ArdyEngine(args.checkpoint, args.device)
    elif args.engine == "motionbricks":
        engine = MotionBricksEngine(args.checkpoint)
    else:
        engine = PassthroughEngine()
    MocapHelper(engine, args.listen_port, args.vmc_port).run()


if __name__ == "__main__":
    main()
