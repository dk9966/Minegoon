from __future__ import annotations

import os
from pathlib import Path


def apply_full_stack_defaults() -> None:
    """Turn on visual review, inefficiency sampling, and related harness defaults."""
    os.environ["VISUAL_REVIEW"] = "1"
    os.environ.pop("VISUAL_REVIEW_SNAPSHOTS_ONLY", None)


def openrouter_configured(data_dir: Path | None = None) -> bool:
    if os.environ.get("OPENROUTER_API_KEY"):
        return True
    if data_dir is None:
        return False
    config = data_dir / "plugins" / "Minegoon" / "config.yml"
    if not config.exists():
        return False
    for line in config.read_text().splitlines():
        if line.strip().startswith("api-key:") and line.split(":", 1)[1].strip().strip('"'):
            return True
    return False


def warn_if_vision_unavailable(data_dir: Path | None, say) -> None:
    from visual_review.config import ReviewConfig

    review = ReviewConfig.from_env()
    if not review.enabled or review.snapshots_only:
        return
    if openrouter_configured(data_dir):
        return
    say(
        "WARNING: No OpenRouter API key — vision review will skip. "
        "Set OPENROUTER_API_KEY (or openrouter.api-key in lab config) for the full stack."
    )