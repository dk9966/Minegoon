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

    @staticmethod
    def from_env() -> ReviewConfig:
        enabled = os.environ.get("VISUAL_REVIEW", "").lower() in ("1", "true", "yes")
        snapshots_only = os.environ.get("VISUAL_REVIEW_SNAPSHOTS_ONLY", "").lower() in ("1", "true", "yes")
        model = os.environ.get("VISUAL_REVIEW_MODEL", "google/gemini-3.8-flash")
        frame_seconds = float(os.environ.get("VISUAL_REVIEW_FRAME_SECONDS", "2"))
        clip_seconds = float(os.environ.get("VISUAL_REVIEW_CLIP_SECONDS", "12"))
        return ReviewConfig(enabled, snapshots_only, model, frame_seconds, clip_seconds)