"""Headless visual review for the long-task harness."""

from .config import ReviewConfig
from .pipeline import finish_trip, start_trip

__all__ = ["ReviewConfig", "start_trip", "finish_trip"]