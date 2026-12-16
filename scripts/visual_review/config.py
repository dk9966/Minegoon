from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class ReviewConfig:
    enabled: bool
    snapshots_only: bool
    model: str
    frame_seconds: float
    clip_seconds: float
    sample_seconds: float
    max_moments: int
    max_vision_moments: int

    @staticmethod
    def from_env() -> ReviewConfig:
        enabled = os.environ.get("VISUAL_REVIEW", "").lower() in ("1", "true", "yes")
        snapshots_only = os.environ.get("VISUAL_REVIEW_SNAPSHOTS_ONLY", "").lower() in ("1", "true", "yes")
        model = os.environ.get("VISUAL_REVIEW_MODEL", "google/gemini-3.8-flash")
        frame_seconds = float(os.environ.get("VISUAL_REVIEW_FRAME_SECONDS", "2"))
        clip_seconds = float(os.environ.get("VISUAL_REVIEW_CLIP_SECONDS", "12"))
        sample_seconds = float(os.environ.get("VISUAL_REVIEW_SAMPLE_SECONDS", "60"))
        max_moments = int(os.environ.get("VISUAL_REVIEW_MAX_MOMENTS", "10"))
        max_vision_moments = int(os.environ.get("VISUAL_REVIEW_MAX_VISION_MOMENTS", "4"))
        return ReviewConfig(
            enabled,
            snapshots_only,
            model,
            frame_seconds,
            clip_seconds,
            sample_seconds,
            max_moments,
            max_vision_moments,
        )