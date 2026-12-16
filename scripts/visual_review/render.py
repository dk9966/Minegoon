from __future__ import annotations

import json
from pathlib import Path

# Blocks paint as these RGB values in the top-down map.
PALETTE = {
    "air": (18, 18, 22),
    "water": (40, 70, 160),
    "lava": (200, 70, 20),
    "grass_block": (70, 120, 50),
    "dirt": (110, 80, 45),
    "stone": (120, 120, 120),
    "cobblestone": (100, 100, 100),
    "oak_log": (90, 70, 40),
    "oak_leaves": (50, 110, 40),
    "sand": (200, 190, 120),
    "gravel": (130, 130, 130),
    "deepslate": (70, 70, 80),
    "iron_ore": (130, 110, 100),
    "coal_ore": (50, 50, 50),
}

MOB_COLOR = (220, 60, 60)
HELPER_COLOR = (250, 220, 60)
PATH_COLOR = (240, 240, 240)


def snapshot_text(data: dict, path: list[tuple[int, int]]) -> str:
    work = data.get("work") or {}
    helper = data.get("helper") or {}
    x, y, z = helper.get("x"), helper.get("y"), helper.get("z")
    pos = f"({x:.1f}, {y:.1f}, {z:.1f})" if all(v is not None for v in (x, y, z)) else "(unknown)"
    lines = [
        f"Helper at {pos} health {helper.get('health')} food {helper.get('food')}",
        f"Task: {work.get('task', '')} | step: {work.get('step', '')} | have {work.get('have')}/{work.get('need')}",
    ]
    if work.get("last_error"):
        lines.append(f"Last error: {work['last_error']}")
    mobs = data.get("mobs") or []
    if mobs:
        mob_bits = ", ".join(f"{row[0]}@{row[1]},{row[2]}" for row in mobs[:8])
        lines.append(f"Mobs nearby: {mob_bits}")
    if path:
        lines.append(f"Path last minute ({len(path)} points): " + " -> ".join(f"{x},{z}" for x, z in path[-12:]))
    lines.append("Top-down columns (dx,dz,height_delta,block):")
    for row in (data.get("columns") or [])[:40]:
        lines.append(f"  {row[0]},{row[1]} dy={row[2]} {row[3]}")
    if len(data.get("columns") or []) > 40:
        lines.append(f"  ... {len(data['columns']) - 40} more columns")
    return "\n".join(lines)


def render_map(data: dict, path: list[tuple[int, int]], out: Path, scale: int = 6) -> None:
    try:
        from PIL import Image, ImageDraw
    except ImportError as error:
        raise RuntimeError("pip install pillow is required for visual review maps") from error

    columns = data.get("columns") or []
    if not columns:
        return
    size = 17
    pixels = [[PALETTE["air"] for _ in range(size)] for _ in range(size)]
    heights = [[0 for _ in range(size)] for _ in range(size)]
    for dx, dz, delta, block in columns:
        gx = dx + 8
        gz = dz + 8
        if 0 <= gx < size and 0 <= gz < size:
            pixels[gz][gx] = PALETTE.get(block, (150, 100, 200))
            heights[gz][gx] = delta
    image = Image.new("RGB", (size * scale, size * scale), PALETTE["air"])
    draw = ImageDraw.Draw(image)
    for z in range(size):
        for x in range(size):
            color = pixels[z][x]
            draw.rectangle((x * scale, z * scale, (x + 1) * scale - 1, (z + 1) * scale - 1), fill=color)
    if path:
        points = [((dx + 8) * scale + scale // 2, (dz + 8) * scale + scale // 2) for dx, dz in path]
        if len(points) >= 2:
            draw.line(points, fill=PATH_COLOR, width=max(1, scale // 3))
    center = 8 * scale + scale // 2
    draw.ellipse((center - scale, center - scale, center + scale, center + scale), fill=HELPER_COLOR)
    for row in data.get("mobs") or []:
        _, dx, dz, hostile = row[0], int(row[1]), int(row[2]), bool(row[3])
        mx = (dx + 8) * scale + scale // 2
        mz = (dz + 8) * scale + scale // 2
        color = MOB_COLOR if hostile else (180, 180, 220)
        draw.rectangle((mx - 2, mz - 2, mx + 2, mz + 2), fill=color)
    out.parent.mkdir(parents=True, exist_ok=True)
    image.save(out)


def load_snapshot(path: Path) -> dict:
    return json.loads(path.read_text())


def write_clip(frame_paths: list[Path], out: Path, fps: float = 2.0) -> bool:
    if not frame_paths:
        return False
    try:
        from PIL import Image
    except ImportError:
        return False
    out.parent.mkdir(parents=True, exist_ok=True)
    images = [Image.open(path) for path in frame_paths]
    if out.suffix == ".gif":
        images[0].save(out, save_all=True, append_images=images[1:], duration=int(1000 / fps), loop=0)
        return True
    try:
        import subprocess

        list_file = out.with_suffix(".frames.txt")
        list_file.write_text("\n".join(f"file '{path}'\nduration {1 / fps}" for path in frame_paths) + "\n")
        subprocess.run(
            ["ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(list_file), "-pix_fmt", "yuv420p", str(out)],
            check=True,
            capture_output=True,
        )
        list_file.unlink(missing_ok=True)
        return True
    except (FileNotFoundError, subprocess.CalledProcessError):
        gif = out.with_suffix(".gif")
        images[0].save(gif, save_all=True, append_images=images[1:], duration=int(1000 / fps), loop=0)
        return True