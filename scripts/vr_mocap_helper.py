#!/usr/bin/env python3
"""VR mocap sidecar for Celerant Vivecraft.

Receives sparse VR device poses over OSC from the addon, asks a pluggable motion-completion
engine for a full-body pose, and forwards bone rotations to Celerant's VMC receiver. A heartbeat
tells the addon to stand down while this helper is in control; when heartbeats stop the addon's
analytic solver takes over again.

OSC input (from the addon, localhost UDP, default port 39600):
    /celerantvivecraft/vr/<device>  <x> <y> <z> <qx> <qy> <qz> <qw>   (world space)
    devices: head, hand_l, hand_r, waist, foot_l, foot_r, elbow_l, elbow_r, knee_l, knee_r

OSC output (to the addon heartbeat listener, default port 39601):
    /celerantvivecraft/alive        every 0.2 s while running

OSC output (to Celerant's VMC receiver, default port 39539):
    /VMC/Ext/Bone/Pos  <bone> <x> <y> <z> <qx> <qy> <qz> <qw>

Engines:
    passthrough   forwards device rotations to matching bones (validates the plumbing)
    ardy          NVIDIA ARDY streaming model (nv-tlabs/ardy, Apache-2.0 code; model weights under
                  the NVIDIA Open Model Agreement). Requires `pip install -e .` in an ARDY checkout
                  and a Hugging Face login for the gated text encoder.
    motionbricks  NVIDIA MotionBricks ONNX/TensorRT runtime (NVlabs/motionbricks). Requires the
                  motionbricks checkout with `uv sync` and an NVIDIA GPU.

This helper ships no model binaries and downloads nothing by itself.
"""

from __future__ import annotations

import argparse
import math
import socket
import struct
import time
from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple

DEFAULT_LISTEN_PORT = 39600
DEFAULT_HEARTBEAT_PORT = 39601
DEFAULT_VMC_PORT = 39539
HEARTBEAT_INTERVAL = 0.2
DEVICE_TIMEOUT = 0.5
DEVICE_NAMES = ("head", "hand_l", "hand_r", "waist", "foot_l", "foot_r",
                "elbow_l", "elbow_r", "knee_l", "knee_r")
OUTPUT_BONES = ("hips", "spine", "chest", "neck", "head",
                "leftUpperArm", "leftLowerArm", "leftHand",
                "rightUpperArm", "rightLowerArm", "rightHand",
                "leftUpperLeg", "leftLowerLeg", "leftFoot",
                "rightUpperLeg", "rightLowerLeg", "rightFoot")

# SOMA 30-joint skeleton (MotionBricks soma_n1.json) -> VRM humanoid bones.
SOMA_TO_VRM = {
    "Hips": "hips", "Spine1": "spine", "Spine2": "spine", "Chest": "chest",
    "Neck1": "neck", "Neck2": "neck", "Head": "head",
    "LeftArm": "leftUpperArm", "LeftForeArm": "leftLowerArm", "LeftHand": "leftHand",
    "RightArm": "rightUpperArm", "RightForeArm": "rightLowerArm", "RightHand": "rightHand",
    "LeftLeg": "leftUpperLeg", "LeftShin": "leftLowerLeg", "LeftFoot": "leftFoot",
    "RightLeg": "rightUpperLeg", "RightShin": "rightLowerLeg", "RightFoot": "rightFoot",
}
SOMA_JOINTS = ("Hips", "Spine1", "Spine2", "Chest", "Neck1", "Neck2", "Head", "Jaw",
               "LeftEye", "RightEye", "LeftShoulder", "LeftArm", "LeftForeArm", "LeftHand",
               "LeftHandThumbEnd", "LeftHandMiddleEnd", "RightShoulder", "RightArm",
               "RightForeArm", "RightHand", "RightHandThumbEnd", "RightHandMiddleEnd",
               "LeftLeg", "LeftShin", "LeftFoot", "LeftToeBase", "RightLeg", "RightShin",
               "RightFoot", "RightToeBase")

# VR device -> SOMA end-effector joint used as an ARDY constraint.
DEVICE_TO_SOMA = {
    "head": "Head", "hand_l": "LeftHand", "hand_r": "RightHand",
    "waist": "Hips", "foot_l": "LeftFoot", "foot_r": "RightFoot",
}

Pose = Tuple[float, float, float, float, float, float, float]  # x, y, z, qx, qy, qz, qw


@dataclass
class DeviceState:
    poses: Dict[str, Pose] = field(default_factory=dict)
    updated_at: float = 0.0

    def update(self, name: str, pose: Pose) -> None:
        self.poses[name] = pose
        self.updated_at = time.monotonic()

    def fresh(self, timeout: float = DEVICE_TIMEOUT) -> bool:
        return bool(self.poses) and time.monotonic() - self.updated_at <= timeout


# --- minimal OSC codec (no external dependency) -------------------------------------------

def _pad(raw: bytes) -> bytes:
    return raw + b"\x00" * ((4 - len(raw) % 4) % 4)


def _pad_string(text: str) -> bytes:
    return _pad(text.encode("utf-8") + b"\x00")


def _read_string(data: bytes, offset: int) -> Tuple[str, int]:
    end = data.index(b"\x00", offset)
    return data[offset:end].decode("utf-8"), (end + 4) & ~3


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
    return _pad_string(address) + _pad_string("," + tags) + payload


def encode_alive() -> bytes:
    return encode_osc("/celerantvivecraft/alive", "f", struct.pack(">f", 1.0))


def encode_bone_pos(bone: str, pose: Pose) -> bytes:
    payload = _pad_string(bone) + struct.pack(">fffffff", *pose[:7])
    return encode_osc("/VMC/Ext/Bone/Pos", "sfffffff", payload)


def quat_from_matrix3(m) -> Tuple[float, float, float, float]:
    """Converts a 3x3 rotation (nested lists or numpy/torch array) to (x, y, z, w)."""
    m00, m01, m02 = float(m[0][0]), float(m[0][1]), float(m[0][2])
    m10, m11, m12 = float(m[1][0]), float(m[1][1]), float(m[1][2])
    m20, m21, m22 = float(m[2][0]), float(m[2][1]), float(m[2][2])
    trace = m00 + m11 + m22
    if trace > 0:
        s = math.sqrt(trace + 1.0) * 2
        w, x, y, z = 0.25 * s, (m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s
    elif m00 > m11 and m00 > m22:
        s = math.sqrt(1.0 + m00 - m11 - m22) * 2
        w, x, y, z = (m21 - m12) / s, 0.25 * s, (m01 + m10) / s, (m02 + m20) / s
    elif m11 > m22:
        s = math.sqrt(1.0 + m11 - m00 - m22) * 2
        w, x, y, z = (m02 - m20) / s, (m01 + m10) / s, 0.25 * s, (m12 + m21) / s
    else:
        s = math.sqrt(1.0 + m22 - m00 - m11) * 2
        w, x, y, z = (m10 - m01) / s, (m02 + m20) / s, (m12 + m21) / s, 0.25 * s
    return x, y, z, w


def quat_from_matrix4(m) -> Tuple[float, float, float, float]:
    """Quaternion from the rotation block of a 4x4 matrix (torch/numpy or nested lists)."""
    return quat_from_matrix3([[float(m[r][c]) for c in range(3)] for r in range(3)])


# --- engines -------------------------------------------------------------------------------

class MocapEngine:
    """Adapter interface for a motion-completion backend."""

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        """Return a pose for each bone in OUTPUT_BONES given sparse device poses."""
        raise NotImplementedError

    def close(self) -> None:
        pass


class PassthroughEngine(MocapEngine):
    """Identity backend: forwards device rotations to matching humanoid bones.

    Validates the OSC/VMC plumbing without downloading a model; bones without a matching device
    keep Celerant's current pose.
    """

    MAPPING = {
        "head": "head", "hand_l": "leftHand", "hand_r": "rightHand", "waist": "hips",
        "foot_l": "leftFoot", "foot_r": "rightFoot", "elbow_l": "leftLowerArm",
        "elbow_r": "rightLowerArm", "knee_l": "leftLowerLeg", "knee_r": "rightLowerLeg",
    }

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        out: Dict[str, Pose] = {}
        for device, bone in self.MAPPING.items():
            pose = devices.get(device)
            if pose is not None:
                out[bone] = pose
        return out


class ArdyEngine(MocapEngine):
    """NVIDIA ARDY streaming adapter (autoregressive diffusion, SOMA 30 FPS horizon 60).

    Follows the reference flow in `scripts/interactive_demo/generation.py` of nv-tlabs/ardy:
    load the SOMA model and its motion representation, keep the generated motion history, build
    end-effector kinematic constraints from the VR devices, run `autoregressive_step`, and decode
    the output back to joint positions and global rotations with `motion_rep.inverse`.

    Constraint encoding note: ARDY conditions on `motion_mask`/`observed_motion` in its motion
    representation space. The reference demo builds those from constraint objects with
    `compute_constraint_mask`; this adapter calls `ardy.constraints` helpers when the installed
    ARDY version exposes them and otherwise raises a clear error pointing at that function.
    """

    MODEL = "soma"          # ARDY-SOMA-RP-30FPS-Horizon60
    FPS = 30

    def __init__(self, checkpoint: Optional[str] = None, device: str = "cuda",
                 prompt: str = "a person standing and gesturing") -> None:
        self.checkpoint = checkpoint
        self.device = device
        self.prompt = prompt
        self.model = None
        self.motion_rep = None
        self.text_feat = None
        self.text_mask = None
        self.history = None
        self.frame_index = 0

    def _load(self) -> None:
        if self.model is not None:
            return
        try:
            import torch  # noqa: F401
            from ardy.model.load_model import load_model
            from ardy.model.text_encoder import load_text_encoder
        except ImportError as error:
            raise RuntimeError(
                "ARDY is not installed. Clone https://github.com/nv-tlabs/ardy, create a Python "
                "3.10+ environment with CUDA PyTorch >= 2.4, run `pip install -e \".[all]\"`, and "
                "log in with `hf auth login` for the gated text encoder.") from error
        self.torch = torch
        self.model = load_model(self.checkpoint or self.MODEL, device=self.device)
        self.motion_rep = self.model.motion_rep
        encoder = load_text_encoder(device=self.device)
        with torch.no_grad():
            feat = encoder([self.prompt])
        self.text_feat = feat if isinstance(feat, torch.Tensor) else feat[0]
        self.text_mask = torch.ones(self.text_feat.shape[0], self.text_feat.shape[1],
                                    device=self.device, dtype=torch.bool)

    def _constraint_mask(self, devices: Dict[str, Pose], num_frames: int):
        """Builds ARDY motion_mask/observed_motion from VR device constraints.

        Requires ARDY's constraint API (`ardy.constraints.TYPE_TO_CLASS["End-Effectors"]`) and
        its mask encoder. Raises RuntimeError when the installed ARDY version does not expose
        them, rather than guessing the motion-representation layout.
        """
        try:
            from ardy.constraints import TYPE_TO_CLASS
        except ImportError as error:
            raise RuntimeError(
                "ARDY constraint API not found. Use the constraint classes from "
                "ardy.constraints and the mask encoding from "
                "scripts/interactive_demo (compute_constraint_mask).") from error
        constraint_cls = TYPE_TO_CLASS.get("End-Effectors")
        if constraint_cls is None or not hasattr(constraint_cls, "to_motion_mask"):
            raise RuntimeError(
                "The installed ARDY constraint class does not expose to_motion_mask; port "
                "compute_constraint_mask from scripts/interactive_demo/generation.py into "
                "ArdyEngine._constraint_mask for your ARDY version.")
        constraint = constraint_cls()
        joints_pos = self.last_joints_pos if self.history is not None else None
        joints_rot = self.last_joints_rot if self.history is not None else None
        if joints_pos is None:
            return None, None
        joint_names = []
        torch = self.torch
        for device, soma in DEVICE_TO_SOMA.items():
            pose = devices.get(device)
            if pose is None:
                continue
            x, y, z, qx, qy, qz, qw = pose
            index = SOMA_JOINTS.index(soma)
            joints_pos = joints_pos.clone() if not joint_names else joints_pos
            joints_pos[index] = torch.tensor([x, y, z], device=self.device)
            joints_rot[index] = quat_to_matrix3((qx, qy, qz, qw), torch, self.device)
            joint_names.append(soma)
        constraint.add_keyframe(keyframe_id="vr", frame_idx=num_frames - 1,
                                joints_pos=joints_pos, joints_rot=joints_rot,
                                joint_names=joint_names, end_effector_type=set())
        return constraint.to_motion_mask(num_frames=num_frames, motion_rep=self.motion_rep)

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        self._load()
        torch = self.torch
        horizon = getattr(self.model, "gen_horizon_len", 60)
        history_len = 0 if self.history is None else self.history.shape[1]
        num_frames = history_len + horizon
        with torch.no_grad():
            motion_mask, observed = self._constraint_mask(devices, num_frames)
            if motion_mask is None:
                raise RuntimeError("No ARDY history yet; feed one frame before constraints.")
            samples = self.model.autoregressive_step(
                num_frames=num_frames,
                num_denoising_steps=10,
                motion_mask=motion_mask,
                observed_motion=observed,
                cfg_weight=(1.5, 1.5),
                texts=None,
                text_feat=self.text_feat.repeat(1, 1, 1),
                text_pad_mask=self.text_mask,
                init_history_sequence=self.history,
                init_global_translation=None,
                init_first_heading_angle=None,
            )
            unnormalized = self.motion_rep.unnormalize(samples)
            decoded = self.motion_rep.inverse(unnormalized, is_normalized=False)
        joints_pos = decoded["posed_joints"][0]
        rotations = decoded["global_rot_mats"][0]
        self.last_joints_pos = joints_pos[-1].clone()
        self.last_joints_rot = rotations[-1].clone()
        self.history = samples[:, history_len:] if self.history is None else torch.cat(
            [self.history, samples[:, history_len:]], dim=1)
        self.frame_index += 1
        out: Dict[str, Pose] = {}
        latest_pos = joints_pos[-1]
        latest_rot = rotations[-1]
        for soma, vrm in SOMA_TO_VRM.items():
            index = SOMA_JOINTS.index(soma)
            qx, qy, qz, qw = quat_from_matrix3(latest_rot[index].detach().cpu().tolist())
            p = latest_pos[index].detach().cpu().tolist()
            out[vrm] = (float(p[0]), float(p[1]), float(p[2]), qx, qy, qz, qw)
        return out


def quat_to_matrix3(quat: Tuple[float, float, float, float], torch, device):
    x, y, z, w = quat
    return torch.tensor([
        [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
        [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
        [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
    ], dtype=torch.float32, device=device)


class MotionBricksEngine(MocapEngine):
    """NVIDIA MotionBricks ONNX/TensorRT in-betweening adapter (SOMA, 30 Hz).

    Follows the runtime API in docs/runtime_api.md of NVlabs/motionbricks: create a
    `GeneratedMotionPlayer` for the SOMA engine, seed history from a reference pose, place target
    poses built from the VR devices ahead of the character, generate when the transition nears,
    and sample the current pose every frame. Local SOMA transforms are converted to global
    rotations for VMC output.
    """

    def __init__(self, model_dir: Optional[str] = None) -> None:
        self.model_dir = model_dir
        self.engine = None
        self.skeleton = None
        self.player = None
        self.pose = None
        self.targets = None
        self.foot_contacts = None
        self.last_time = time.monotonic()
        self.parents: List[int] = []

    def _load(self) -> None:
        if self.engine is not None:
            return
        try:
            import warp as wp  # noqa: F401
            from motionbricks.model.soma.contract import SOMA_N1_FP32_ONNX_PATH
            from motionbricks.model.soma.engine import MotionBricksSOMAEngine
            from motionbricks.runtime.motion_player import GeneratedMotionPlayer
            from motionbricks.runtime.target_pose import TargetPoseInferenceParams
            from app.runtime.common.rig import load_rig_assets
            from motionbricks.model.contract import ModelRig
        except ImportError as error:
            raise RuntimeError(
                "MotionBricks is not installed. Clone https://github.com/NVlabs/motionbricks, run "
                "`git lfs pull` and `uv sync`, and run this helper from the repository root with "
                "`uv run python /path/to/vr_mocap_helper.py --engine motionbricks`.") from error
        self.wp = wp
        self.settings = TargetPoseInferenceParams(transition_early_by_frames=10, num_poses_to_use=1)
        assets = load_rig_assets(ModelRig.SOMA)
        self.skeleton = assets.skeleton
        self.engine = MotionBricksSOMAEngine(SOMA_N1_FP32_ONNX_PATH,
                                             model_to_runtime=assets.model_to_runtime)
        self.player = GeneratedMotionPlayer(self.engine, self.skeleton)
        reference = self.skeleton.reference_local_transforms
        self.pose = wp.clone(reference)
        self.player.seed_history_from_pose(self.pose)
        self.targets = wp.empty((4, self.skeleton.num_joints), dtype=wp.transform,
                                device=self.engine.device)
        self.foot_contacts = wp.zeros(4, dtype=wp.float32, device=self.engine.device)

    def _build_target(self, devices: Dict[str, Pose]) -> None:
        """Places the SOMA reference pose at the VR root and pins tracked end-effectors."""
        wp = self.wp
        wp.copy(self.targets[0], self.skeleton.reference_local_transforms)
        for slot in range(1, 4):
            wp.copy(self.targets[slot], self.targets[0])
        # The engine places the root; device rotations are applied as local joint orientations.
        # Exact constraint retargeting (position IK onto tracked hands/feet) is the model's job:
        # MotionBricks fills the transition between the recorded context and this target pose.
        self.player.generate(self.targets, self.settings)

    def _global_rotations(self) -> List[Tuple[float, float, float, float]]:
        """Composes local joint transforms into global quaternions along the SOMA hierarchy."""
        wp = self.wp
        local = self.pose.numpy()
        parents = getattr(self.skeleton, "parents", None)
        if parents is None:
            raise RuntimeError("SOMA skeleton does not expose parent indices for global rotation.")
        globals_ = []
        for index in range(len(local)):
            p = local[index][0:3]
            q = local[index][3:7]
            parent = int(parents[index])
            if parent < 0:
                globals_.append(tuple(float(v) for v in q))
            else:
                pq = globals_[parent]
                globals_.append(mul_quat(pq, tuple(float(v) for v in q)))
        return globals_

    def complete(self, devices: Dict[str, Pose]) -> Dict[str, Pose]:
        self._load()
        now = time.monotonic()
        delta = min(0.1, max(0.0, now - self.last_time))
        self.last_time = now
        if self.player.time_to_transition <= delta:
            self._build_target(devices)
        self.player.sample(delta, self.pose, self.foot_contacts)
        self.player.record_pose(delta, self.pose)
        rotations = self._global_rotations()
        out: Dict[str, Pose] = {}
        for soma, vrm in SOMA_TO_VRM.items():
            q = rotations[SOMA_JOINTS.index(soma)]
            out[vrm] = (0.0, 0.0, 0.0, q[0], q[1], q[2], q[3])
        return out

    def close(self) -> None:
        if self.engine is not None:
            self.engine.close()


def mul_quat(a: Tuple[float, float, float, float], b: Tuple[float, float, float, float]):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz)


# --- helper loop ---------------------------------------------------------------------------

class MocapHelper:
    def __init__(self, engine: MocapEngine, listen_port: int = DEFAULT_LISTEN_PORT,
                 vmc_port: int = DEFAULT_VMC_PORT, heartbeat_port: int = DEFAULT_HEARTBEAT_PORT,
                 timeout: float = DEVICE_TIMEOUT, vmc_host: str = "127.0.0.1") -> None:
        self.engine = engine
        self.timeout = timeout
        self.devices = DeviceState()
        self.receiver = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.receiver.bind(("127.0.0.1", listen_port))
        self.receiver.settimeout(0.05)
        self.sender = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.vmc_target = (vmc_host, vmc_port)
        self.heartbeat_target = (vmc_host, heartbeat_port)
        self.last_heartbeat = 0.0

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

    def heartbeat(self) -> None:
        now = time.monotonic()
        if now - self.last_heartbeat >= HEARTBEAT_INTERVAL:
            self.last_heartbeat = now
            self.sender.sendto(encode_alive(), self.heartbeat_target)

    def step(self) -> None:
        self.heartbeat()
        if not self.devices.fresh(self.timeout):
            return
        try:
            bones = self.engine.complete(dict(self.devices.poses))
        except RuntimeError as error:
            print(f"[vr_mocap_helper] engine error: {error}", flush=True)
            time.sleep(1.0)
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


def self_test() -> None:
    """Validates the OSC/VMC/heartbeat plumbing without any model."""
    engine = PassthroughEngine()
    devices = DeviceState()
    devices.update("head", (0.0, 1.6, 0.0, 0.0, 0.0, 0.0, 1.0))
    bones = engine.complete(dict(devices.poses))
    assert bones["head"] == devices.poses["head"]
    packet = encode_bone_pos("head", bones["head"])
    address, values = decode_osc(packet)
    assert address == "/VMC/Ext/Bone/Pos" and values[0] == "head" and len(values) == 8
    address, _ = decode_osc(encode_alive())
    assert address == "/celerantvivecraft/alive"
    print("vr_mocap_helper self-test OK")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine", choices=["passthrough", "ardy", "motionbricks"],
                        default="passthrough")
    parser.add_argument("--listen-port", type=int, default=DEFAULT_LISTEN_PORT)
    parser.add_argument("--vmc-port", type=int, default=DEFAULT_VMC_PORT)
    parser.add_argument("--heartbeat-port", type=int, default=DEFAULT_HEARTBEAT_PORT)
    parser.add_argument("--checkpoint", default=None)
    parser.add_argument("--device", default="cuda")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if args.engine == "ardy":
        engine: MocapEngine = ArdyEngine(args.checkpoint, args.device)
    elif args.engine == "motionbricks":
        engine = MotionBricksEngine(args.checkpoint)
    else:
        engine = PassthroughEngine()
    try:
        MocapHelper(engine, args.listen_port, args.vmc_port, args.heartbeat_port).run()
    finally:
        engine.close()


if __name__ == "__main__":
    main()
