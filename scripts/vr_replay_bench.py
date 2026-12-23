#!/usr/bin/env python3
"""Virtual-sensor replay generator for Celerant Vivecraft.

Emits sparse VR device observations (head, hands, waist, feet) plus full-body ground truth, the
same protocol the sparse VR tracking literature uses (AvatarPoser, HMD-Poser): real or synthetic
motion is observed by virtual HMD/controllers/trackers with configurable sensor noise, and the
solver is scored against the ground truth with MPJPE (cm), rotation error, velocity error, and
foot skating.

Corpora:
    fk          built-in forward-kinematics corpus (14 motions, 120 frames each)
    amass       AMASS .npz sequence via smplx (pip install smplx; SMPL model files required)
    bones-seed  documented stub (SOMA CSV; convert with the MotionBricks/BONES tools first)

Outputs:
    --out FILE          replay JSON consumed by tooling/tests:
                        {"fps":60,"frames":[{"devices":{name:[x,y,z,qx,qy,qz,qw]},
                                             "truth":{joint:[x,y,z]}}]}
    --osc HOST:PORT     stream the device frames to a running addon (port 39600) for live checks
                        in Minecraft; ground truth is not sent.

The Java suite (VrReplayBenchTest) already scores the built-in corpus; this script is the
extension path for real mocap datasets and for live addon replay.
"""

from __future__ import annotations

import argparse
import json
import math
import random
import socket
import struct
import time
from typing import Dict, List, Tuple

MOTIONS = ("NOD_ROLL", "TURN", "BOW", "TWIST", "CHEST_TWIST", "SIT", "SQUAT", "KNEEL",
           "RAISE", "CROSS", "BACK", "SHIFT", "PRONE", "SUPINE")
STEPS = 120
FPS = 60
DEVICE_NAMES = ("head", "hand_l", "hand_r", "waist", "foot_l", "foot_r",
                "elbow_l", "elbow_r", "knee_l", "knee_r")


# --- tiny vector/quaternion helpers --------------------------------------------------------

def q_mul(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz)


def q_rot(q, v):
    x, y, z, w = q
    vx, vy, vz = v
    tx = 2 * (y * vz - z * vy)
    ty = 2 * (z * vx - x * vz)
    tz = 2 * (x * vy - y * vx)
    return (vx + w * tx + (y * tz - z * ty),
            vy + w * ty + (z * tx - x * tz),
            vz + w * tz + (x * ty - y * tx))


def q_axis(axis, angle):
    half = angle * 0.5
    s = math.sin(half)
    return (axis[0] * s, axis[1] * s, axis[2] * s, math.cos(half))


def q_from_euler_xyz(x, y, z):
    return q_mul(q_axis((1, 0, 0), x), q_mul(q_axis((0, 1, 0), y), q_axis((0, 0, 1), z)))


def add(a, b):
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


def offset(base, q, x, y, z):
    return add(base, q_rot(q, (x, y, z)))


def gaussian_rotation(rng, sigma):
    return q_from_euler_xyz(rng.gauss(0, sigma), rng.gauss(0, sigma), rng.gauss(0, sigma))


def apply_noise(frame, rng, pos_sigma, rot_sigma, dropout):
    noisy_devices = {}
    for name, pose in frame["devices"].items():
        if rng.random() < dropout:
            continue
        x, y, z, qx, qy, qz, qw = pose
        pos = (x + rng.gauss(0, pos_sigma), y + rng.gauss(0, pos_sigma), z + rng.gauss(0, pos_sigma))
        rot = q_mul((qx, qy, qz, qw), gaussian_rotation(rng, rot_sigma))
        noisy_devices[name] = [*pos, *rot]
    return {"devices": noisy_devices, "truth": frame["truth"]}


# --- FK corpus (mirrors VrMotionTest.generate) ---------------------------------------------

def fk_frame(motion: str, index: int, points: int = 10) -> dict:
    t = math.pi * 2 * index / STEPS
    a = 0.5 - 0.5 * math.cos(t)
    wave = math.sin(t)
    bend = {"BOW": -1.18 * a, "SQUAT": -0.55 * a, "PRONE": -1.571 * a,
            "SUPINE": 1.571 * a}.get(motion, 0.0)
    waist = q_mul(q_axis((0, 1, 0), 2.1 * wave if motion == "TWIST" else 0.33),
                  q_axis((1, 0, 0), bend * (0.25 if motion in ("BOW", "SQUAT") else 1.0)))
    chest = waist
    if motion == "CHEST_TWIST":
        chest = q_mul(chest, q_axis((0, 1, 0), 0.87 * wave))
    if motion in ("BOW", "SQUAT"):
        chest = q_mul(chest, q_axis((1, 0, 0), 0.75 * bend))
    look = chest
    if motion == "NOD_ROLL":
        look = q_mul(q_mul(look, q_axis((1, 0, 0), wave * 0.95)), q_axis((0, 0, 1), 0.55 * a))
    if motion == "TURN":
        look = q_mul(look, q_axis((0, 1, 0), 1.5 * wave))
    low = {"KNEEL": 0.55 * a, "SQUAT": 0.55 * a, "SIT": 0.38 * a,
           "PRONE": 0.7 * a, "SUPINE": 0.7 * a}.get(motion, 0.0)
    hip = (0.1 * wave, 0.9 - low, 0.2 * a)
    spine = offset(hip, waist, 0, 0.1, 0)
    head_joint = offset(spine, chest, 0, 0.5, 0)
    eyes = offset(head_joint, look, 0, 0.1, 0)
    truth = {"hips": hip, "spine": spine, "head": head_joint}
    devices = {"head": [*eyes, *look]}
    for sign, side in ((-1, "left"), (1, "right")):
        lift = max(0.0, sign * wave) if motion == "SHIFT" else 0.0
        thigh = {"KNEEL": 0.2 * a, "SQUAT": 1.25 * a, "SIT": 1.5 * a}.get(motion, 1.4 * lift)
        shin = {"KNEEL": -1.65 * a, "SQUAT": -1.25 * a}.get(motion, -0.1 * a)
        top = offset(hip, waist, sign * 0.1, 0, 0)
        knee = offset(top, q_mul(waist, q_axis((1, 0, 0), thigh)), 0, -0.4, 0)
        foot = offset(knee, q_mul(waist, q_axis((1, 0, 0), shin)), 0, -0.4, 0)
        shoulder = offset(spine, chest, sign * 0.2, 0.35, 0)
        swing = {"RAISE": 2.93 * a, "CROSS": -0.92 * a}.get(motion, 0.15)
        back = 1.23 * a if motion == "BACK" else (-0.88 * a if motion == "CROSS" else 0.0)
        upper = q_mul(q_mul(chest, q_axis((0, 0, 1), sign * swing)), q_axis((1, 0, 0), -back - 0.36))
        lower = q_mul(q_mul(chest, q_axis((0, 0, 1), sign * swing)), q_axis((1, 0, 0), -back + 0.53))
        elbow = offset(shoulder, upper, 0, -0.3, 0)
        hand = offset(elbow, lower, 0, -0.3, 0)
        truth.update({f"{side}Shoulder": shoulder, f"{side}Elbow": elbow, f"{side}Hand": hand,
                      f"{side}Hip": top, f"{side}Knee": knee, f"{side}Foot": foot})
        prefix = "l" if sign < 0 else "r"
        devices[f"hand_{prefix}"] = [*hand, *lower]
        if points >= 10:
            devices[f"elbow_{prefix}"] = [*elbow, *upper]
            devices[f"knee_{prefix}"] = [*knee, *waist]
        if points >= 6:
            devices[f"foot_{prefix}"] = [*foot, *waist]
    if points >= 6:
        devices["waist"] = [*hip, *waist]
    return {"devices": devices, "truth": truth}


def fk_corpus(points: int) -> List[dict]:
    frames = []
    for motion in MOTIONS:
        for index in range(STEPS + 1):
            frames.append(fk_frame(motion, index, points))
    return frames


# --- AMASS / BONES-SEED loaders ------------------------------------------------------------

SMPL_VIRTUAL_SENSORS = {
    "head": 15, "hand_l": 20, "hand_r": 21, "waist": 0, "foot_l": 7, "foot_r": 8,
}
SMPL_TRUTH_JOINTS = {"hips": 0, "spine": 3, "head": 15, "leftHand": 20, "rightHand": 21,
                     "leftFoot": 7, "rightFoot": 8, "leftKnee": 4, "rightKnee": 5}


def amass_corpus(path: str, model_dir: str, max_frames: int) -> List[dict]:
    """Replays an AMASS .npz sequence as virtual VR sensors (requires smplx + SMPL models)."""
    try:
        import numpy as np
        import smplx
        import torch
    except ImportError as error:
        raise SystemExit(
            "AMASS replay needs numpy, torch and smplx (`pip install smplx`) plus the SMPL model "
            "files from https://smpl.is.tue.mpg.de/ passed with --smpl-model-dir.") from error
    data = np.load(path)
    poses = data["poses"][:max_frames]
    trans = data["trans"][:max_frames]
    betas = torch.tensor(data["betas"][:1], dtype=torch.float32)
    model = smplx.SMPL(model_path=model_dir, gender="neutral", batch_size=len(poses))
    with torch.no_grad():
        output = model(
            betas=betas.repeat(len(poses), 1),
            global_orient=torch.tensor(poses[:, :3], dtype=torch.float32),
            body_pose=torch.tensor(poses[:, 3:72], dtype=torch.float32),
            transl=torch.tensor(trans, dtype=torch.float32),
        )
    joints = output.joints.detach().numpy() if hasattr(output, "joints") else output.joints_out
    frames = []
    for index in range(len(poses)):
        frame_joints = joints[index]
        devices = {}
        for name, joint in SMPL_VIRTUAL_SENSORS.items():
            position = frame_joints[joint]
            devices[name] = [float(position[0]), float(position[1]), float(position[2]),
                             0.0, 0.0, 0.0, 1.0]
        truth = {name: [float(v) for v in frame_joints[joint]]
                 for name, joint in SMPL_TRUTH_JOINTS.items()}
        frames.append({"devices": devices, "truth": truth})
    return frames


def bones_seed_corpus(path: str) -> List[dict]:
    raise SystemExit(
        "BONES-SEED ships SOMA CSV motions (bones-studio/seed). Convert a CSV to joint world "
        "positions with the MotionBricks/SOMA tooling, or use the ARDY/Kimodo benchmark scripts, "
        "then map the 30 SOMA joints to the replay schema (head, hands, waist, feet, truth).")


# --- OSC streaming to the addon ------------------------------------------------------------

def pad(raw: bytes) -> bytes:
    return raw + b"\x00" * ((4 - len(raw) % 4) % 4)


def osc_device(device: str, pose) -> bytes:
    address = pad(("/celerantvivecraft/vr/" + device).encode() + b"\x00")
    tags = pad(b",ffffff")
    body = struct.pack(">ffffff", *pose[:6])
    return address + tags + body


def stream_osc(frames: List[dict], host: str, port: int, fps: int, loops: int) -> None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    period = 1.0 / fps
    for _ in range(loops):
        for frame in frames:
            start = time.monotonic()
            for device, pose in frame["devices"].items():
                sock.sendto(osc_device(device, pose), (host, port))
            elapsed = time.monotonic() - start
            if elapsed < period:
                time.sleep(period - elapsed)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--corpus", choices=["fk", "amass", "bones-seed"], default="fk")
    parser.add_argument("--points", type=int, choices=[3, 6, 10], default=10)
    parser.add_argument("--amass", default=None, help="path to an AMASS .npz sequence")
    parser.add_argument("--smpl-model-dir", default=None)
    parser.add_argument("--bones-seed", default=None)
    parser.add_argument("--max-frames", type=int, default=600)
    parser.add_argument("--pos-sigma", type=float, default=0.005)
    parser.add_argument("--rot-sigma-deg", type=float, default=0.5)
    parser.add_argument("--dropout", type=float, default=0.0)
    parser.add_argument("--seed", type=int, default=1234)
    parser.add_argument("--out", default=None)
    parser.add_argument("--osc", default=None, help="HOST:PORT to stream device frames to")
    parser.add_argument("--loops", type=int, default=1)
    args = parser.parse_args()
    if args.corpus == "fk":
        frames = fk_corpus(args.points)
    elif args.corpus == "amass":
        if not args.amass or not args.smpl_model_dir:
            raise SystemExit("--amass and --smpl-model-dir are required for the AMASS corpus")
        frames = amass_corpus(args.amass, args.smpl_model_dir, args.max_frames)
    else:
        frames = bones_seed_corpus(args.bones_seed or "")
    rng = random.Random(args.seed)
    rot_sigma = math.radians(args.rot_sigma_deg)
    noisy = [apply_noise(frame, rng, args.pos_sigma, rot_sigma, args.dropout) for frame in frames]
    if args.out:
        with open(args.out, "w", encoding="utf-8") as handle:
            json.dump({"fps": FPS, "frames": noisy}, handle)
        print(f"wrote {len(noisy)} frames to {args.out}")
    if args.osc:
        host, port = args.osc.rsplit(":", 1)
        stream_osc(noisy, host, int(port), FPS, args.loops)
    if not args.out and not args.osc:
        print(f"{len(noisy)} frames ready ({args.corpus}, {args.points}-point)")


if __name__ == "__main__":
    main()
