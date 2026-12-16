from __future__ import annotations

import base64
import json
import os
import urllib.error
import urllib.request
from pathlib import Path


def review_moment(
    *,
    model: str,
    moment_kind: str,
    snapshot_text: str,
    job_log: str,
    frame_paths: list[Path],
    api_key: str | None,
    base_url: str,
) -> tuple[str, float]:
    """Returns (one_line_summary, cost_usd)."""
    if not api_key:
        return "vision review skipped: no API key", 0.0
    images = []
    for path in frame_paths[-4:]:
        if path.exists():
            images.append(base64.b64encode(path.read_bytes()).decode())
    inefficiency = moment_kind in {
        "path_efficiency",
        "repeat_action",
        "replan_loop",
        "wasted_resource",
        "long_detour",
        "slow_step",
        "slow_success",
        "periodic",
        "no_progress",
    }
    instruction = (
        "You review Minecraft helper-bot test trips for wasted time and bad decisions (not just deaths). "
        "Given the map text, job log, and top-down frames, reply with ONE short sentence: the biggest "
        "inefficiency or mistake visible at this moment — pointless walking, repeated work, wrong terrain, "
        "extra crafting stations, detours, or a step taking too long. Be specific."
        if inefficiency
        else (
            "You review Minecraft helper-bot test failures. Given the map text, job log, and a few "
            "top-down frames, reply with ONE short sentence: the first thing that went wrong, not the last. "
            "Name the terrain or mob if it matters."
        )
    )
    content: list[dict] = [
        {
            "type": "text",
            "text": f"{instruction}\n\nMOMENT: {moment_kind}\n\nSNAPSHOT:\n{snapshot_text}\n\nJOB LOG:\n{job_log[:6000]}",
        }
    ]
    for encoded in images:
        content.append({"type": "image_url", "image_url": {"url": f"data:image/png;base64,{encoded}"}})
    body = {
        "model": model,
        "messages": [{"role": "user", "content": content}],
        "max_tokens": 120,
    }
    request = urllib.request.Request(
        base_url.rstrip("/") + "/chat/completions",
        data=json.dumps(body).encode(),
        headers={"Authorization": f"Bearer {api_key}", "Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            payload = json.loads(response.read().decode())
    except urllib.error.HTTPError as error:
        detail = error.read().decode(errors="replace")[:200]
        return f"vision review failed: {error.code} {detail}", 0.0
    message = (payload["choices"][0]["message"].get("content") or "").strip() or "(vision returned no text)"
    usage = payload.get("usage") or {}
    cost = _estimate_cost(model, usage.get("prompt_tokens", 0), usage.get("completion_tokens", 0))
    return message.split("\n")[0][:240], cost


def review_failure(**kwargs) -> tuple[str, float]:
    """Backward-compatible alias."""
    return review_moment(moment_kind="failed_step", **kwargs)


def _estimate_cost(model: str, prompt: int, completion: int) -> float:
    # Rough OpenRouter-style rates for the default cheap vision model.
    if "gemini" in model:
        return prompt * 0.10 / 1_000_000 + completion * 0.40 / 1_000_000
    if "haiku" in model or "luna" in model:
        return prompt * 0.10 / 1_000_000 + completion * 0.50 / 1_000_000
    if "opus" in model:
        return prompt * 15.0 / 1_000_000 + completion * 75.0 / 1_000_000
    return prompt * 1.0 / 1_000_000 + completion * 5.0 / 1_000_000


def openrouter_settings(data_dir: Path) -> tuple[str | None, str]:
    key = os.environ.get("OPENROUTER_API_KEY")
    url = "https://openrouter.ai/api/v1"
    config = data_dir / "plugins" / "Minegoon" / "config.yml"
    if config.exists():
        text = config.read_text()
        for line in text.splitlines():
            if line.strip().startswith("api-key:") and not key:
                key = line.split(":", 1)[1].strip().strip('"')
            if line.strip().startswith("url:"):
                url = line.split(":", 1)[1].strip().strip('"')
    # lab-config.yml stores the full endpoint (.../api/v1/chat/completions); callers append
    # /chat/completions themselves, which gave HTTP 404 for vision and the premium judge.
    url = url.rstrip('/')
    if url.endswith('/chat/completions'):
        url = url[: -len('/chat/completions')]
    return key, url
