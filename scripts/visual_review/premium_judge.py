from __future__ import annotations

import hashlib
import json
import os
import re
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from .vision import _estimate_cost, openrouter_settings


@dataclass(frozen=True)
class PremiumJudgeConfig:
    enabled: bool
    model: str
    budget_usd: float
    max_judgments: int
    max_images: int
    include_success_wasters: bool

    @staticmethod
    def from_env() -> PremiumJudgeConfig:
        enabled = os.environ.get("PREMIUM_JUDGE", "").lower() in ("1", "true", "yes")
        model = os.environ.get(
            "PREMIUM_JUDGE_MODEL",
            "anthropic/claude-opus-4.5",
        )
        budget = float(os.environ.get("PREMIUM_JUDGE_BUDGET_USD", "1.50"))
        max_judgments = int(os.environ.get("PREMIUM_JUDGE_MAX_JUDGMENTS", "6"))
        max_images = int(os.environ.get("PREMIUM_JUDGE_MAX_IMAGES", "2"))
        include_wasters = os.environ.get("PREMIUM_JUDGE_SUCCESS_WASTERS", "1").lower() in ("1", "true", "yes")
        return PremiumJudgeConfig(enabled, model, budget, max_judgments, max_images, include_wasters)


def api_key(data_dir: Path | None = None) -> tuple[str | None, str]:
    override = os.environ.get("PREMIUM_JUDGE_API_KEY") or os.environ.get("OPENROUTER_API_KEY")
    if data_dir is not None:
        key, url = openrouter_settings(data_dir)
        if override:
            key = override
        return key, url
    url = os.environ.get("OPENROUTER_API_URL", "https://openrouter.ai/api/v1")
    return override, url


_CACHE_VERSION = 2


def cache_path(root: Path | None = None) -> Path:
    base = root or Path(__file__).resolve().parents[1] / "results" / "task-tests"
    base.mkdir(parents=True, exist_ok=True)
    return base / "premium-judge-cache.json"


def _load_cache(path: Path) -> dict[str, Any]:
    if not path.exists():
        return {"version": _CACHE_VERSION, "entries": {}}
    data = json.loads(path.read_text())
    if data.get("version") != _CACHE_VERSION:
        return {"version": _CACHE_VERSION, "entries": {}}
    return data


def _save_cache(path: Path, data: dict[str, Any]) -> None:
    path.write_text(json.dumps(data, indent=2) + "\n")


def evidence_hash(model: str, packet: dict[str, Any]) -> str:
    canonical = json.dumps({"model": model, **packet}, sort_keys=True, ensure_ascii=True)
    return hashlib.sha256(canonical.encode()).hexdigest()


def _trip_key(record: dict) -> str:
    return f"{record.get('task') or record.get('task_id')}:r{record.get('repeat')}"


def select_candidates(records: list[dict], config: PremiumJudgeConfig) -> list[dict]:
    """Pick trips worth a premium judgment (failures + top time-wasters)."""
    candidates: list[dict] = []
    for record in records:
        if record.get("outcome") == "bad_setup":
            continue
        review = record.get("visual_review") or {}
        issues = review.get("issues") or review.get("failures") or []
        if not issues:
            continue
        top = max(issues, key=lambda row: float(row.get("waste_score", 0)))
        success = bool(record.get("success"))
        if not success:
            priority = 1000 + float(top.get("waste_score", 0))
        elif config.include_success_wasters and float(top.get("waste_score", 0)) >= 40:
            priority = float(top.get("waste_score", 0))
        else:
            continue
        candidates.append(
            {
                "trip_key": _trip_key(record),
                "record": record,
                "issue": top,
                "priority": priority,
            }
        )
    candidates.sort(key=lambda row: -row["priority"])
    seen: set[str] = set()
    unique: list[dict] = []
    for row in candidates:
        if row["trip_key"] in seen:
            continue
        seen.add(row["trip_key"])
        unique.append(row)
    return unique[: config.max_judgments]


def build_evidence_packet(record: dict, issue: dict, trip_dir: Path | None) -> dict[str, Any]:
    moment = issue.get("moment") or {}
    packet: dict[str, Any] = {
        "task": record.get("task") or record.get("task_id"),
        "repeat": record.get("repeat"),
        "outcome": record.get("outcome"),
        "success": record.get("success"),
        "seconds": record.get("seconds"),
        "reason": record.get("reason"),
        "moment_kind": moment.get("kind"),
        "moment_detail": moment.get("detail"),
        "cheap_summary": issue.get("summary"),
        "waste_score": issue.get("waste_score"),
        "first_wrong": record.get("first_wrong"),
        "top_waster": record.get("top_waster"),
    }
    snapshot_text = ""
    frame_paths: list[Path] = []
    if trip_dir:
        review_path = trip_dir / "review.json"
        if review_path.exists():
            packet["job_excerpt"] = _job_excerpt_from_review(review_path.parent.parent)
        moment_dirs = sorted((trip_dir / "review").glob("moment-*")) if (trip_dir / "review").is_dir() else []
        for moment_dir in moment_dirs:
            kind = moment_dir.name.split("-", 2)[-1] if "-" in moment_dir.name else ""
            if kind == moment.get("kind") or not snapshot_text:
                snap_txt = moment_dir / "snapshot.txt"
                if snap_txt.exists():
                    snapshot_text = snap_txt.read_text()[:4000]
                for name in ("map.png",):
                    path = moment_dir / name
                    if path.exists():
                        frame_paths.append(path)
                clips = sorted(moment_dir.glob("clip-*.png")) + sorted(moment_dir.glob("frame*.png"))
                frame_paths.extend(clips[:1])
                if moment.get("kind") and kind == moment.get("kind"):
                    break
    packet["snapshot_text"] = snapshot_text
    packet["frame_paths"] = [str(path) for path in frame_paths]
    events = record.get("events") or []
    packet["events_excerpt"] = [
        f"t+{event.get('at', '?')} {event['kind']}: {event['detail']}"
        for event in events[-25:]
    ]
    chat = record.get("chat") or []
    packet["chat_tail"] = chat[-12:]
    error_markers = (
        "don't know",
        "do not know",
        "unknown item",
        "no plan",
        "can't ",
        "cannot ",
        "couldn't",
        "failed",
        "refused",
        "error",
        "i don't ",
    )
    highlighted = [line for line in chat if any(marker in line.lower() for marker in error_markers)]
    packet["chat_errors"] = highlighted[-10:] if highlighted else []
    packet["chat_excerpt"] = list(dict.fromkeys([*packet["chat_errors"], *packet["chat_tail"]]))[:16]
    return packet


def _job_excerpt_from_review(trip_root: Path) -> str:
    trip_json = trip_root / "trip.json"
    if not trip_json.exists():
        return ""
    try:
        trip = json.loads(trip_json.read_text())
    except json.JSONDecodeError:
        return ""
    lines = [
        f"outcome={trip.get('outcome')} seconds={trip.get('seconds')} reason={trip.get('reason')}",
    ]
    for event in (trip.get("events") or [])[-30:]:
        lines.append(f"  {event.get('kind')}: {event.get('detail')}")
    return "\n".join(lines)[:5000]


def _parse_judgment(text: str) -> dict[str, Any]:
    text = text.strip()
    fence = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", text, re.DOTALL)
    if fence:
        text = fence.group(1)
    if text.startswith("{"):
        try:
            return json.loads(text)
        except json.JSONDecodeError:
            pass
    return {
        "quality_pass": "pass" in text.lower() and "fail" not in text.lower(),
        "research_notes": "",
        "sources": [],
        "root_cause": text[:400],
        "fix_proposal": "",
        "confidence": "low",
        "raw": text[:2000],
    }


RESEARCH_BEFORE_DECIDE = """
RESEARCH (required before root_cause or fix_proposal):
Recall or look up how skilled survival players and speedrunners complete this kind of task.
Use Minecraft Wiki mechanics (spawn rules, structures, mob AI, items), speedrun guides
(stronghold eye triangulation; nether fortress pie-ray / block-entity profiler tricks;
piglin barter in full gold; blaze spawner rooms), and reference bot strats when relevant
(e.g. RSG-style fortress finding: rotate/move while watching a spawner signal, default
travel on nether X). Cite what you used in research_notes and sources (titles or URLs).
Base root_cause and fix_proposal on that research plus the evidence below — do not guess.
You may propose changes to route-plans, estimates, caps, harness tasks, or code when justified.
"""


def call_premium_judge(
    *,
    model: str,
    packet: dict[str, Any],
    frame_paths: list[Path],
    api_key_value: str,
    base_url: str,
    max_images: int,
) -> tuple[dict[str, Any], float, dict[str, int]]:
    import base64

    text_block = (
        "You are the premium judge on a Minecraft helper-bot test harness. "
        "Cheap detectors and a small vision model already reviewed this trip. "
        "You only see their condensed evidence, not the full video. "
        "Owner rules are guidance; you may recommend revising tests, splits, estimates, caps, "
        "route-plans, or code when evidence supports it — no need to ask the owner.\n"
        f"{RESEARCH_BEFORE_DECIDE}\n"
        "Reply with JSON only:\n"
        '{"quality_pass": boolean, '
        '"research_notes": "how players/speedrunners do this; what you relied on", '
        '"sources": ["Minecraft Wiki …", "https://…", "…"], '
        '"root_cause": "first thing that went wrong (tied to research + evidence)", '
        '"fix_proposal": "concrete harness/plan/code change", '
        '"confidence": "low|medium|high"}\n\n'
        f"TRIP: {packet.get('task')} repeat {packet.get('repeat')} outcome {packet.get('outcome')} "
        f"success={packet.get('success')} seconds={packet.get('seconds')}\n"
        f"CHEAP VISION NOTE: {packet.get('cheap_summary')}\n"
        f"MOMENT: {packet.get('moment_kind')} — {packet.get('moment_detail')}\n"
        f"WASTE SCORE: {packet.get('waste_score')}\n"
        f"SNAPSHOT TEXT:\n{packet.get('snapshot_text') or '(none)'}\n\n"
        f"HELPER CHAT (errors first — failures often appear only here):\n"
        + "\n".join(packet.get("chat_excerpt") or ["(none)"])
        + "\n\n"
        f"EVENTS:\n" + "\n".join(packet.get("events_excerpt") or []) + "\n\n"
        f"JOB LOG:\n{packet.get('job_excerpt') or ''}\n"
    )
    content: list[dict] = [{"type": "text", "text": text_block}]
    for path in frame_paths[:max_images]:
        if path.exists():
            content.append(
                {
                    "type": "image_url",
                    "image_url": {"url": f"data:image/png;base64,{base64.b64encode(path.read_bytes()).decode()}"},
                }
            )
    body = {
        "model": model,
        "messages": [{"role": "user", "content": content}],
        "max_tokens": 900,
        "temperature": 0.2,
    }
    request = urllib.request.Request(
        base_url.rstrip("/") + "/chat/completions",
        data=json.dumps(body).encode(),
        headers={"Authorization": f"Bearer {api_key_value}", "Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=180) as response:
        payload = json.loads(response.read().decode())
    message = payload["choices"][0]["message"]["content"]
    usage = payload.get("usage") or {}
    tokens = {
        "prompt": int(usage.get("prompt_tokens", 0)),
        "completion": int(usage.get("completion_tokens", 0)),
    }
    cost = _estimate_cost(model, tokens["prompt"], tokens["completion"])
    return _parse_judgment(message), cost, tokens


def run_pass_judge(
    *,
    records: list[dict],
    pass_dir: Path,
    data_dir: Path | None,
    cache_root: Path | None = None,
    say=print,
) -> dict[str, Any]:
    config = PremiumJudgeConfig.from_env()
    if not config.enabled:
        return {"enabled": False, "cost_usd": 0.0}

    key, base_url = api_key(data_dir)
    if not key:
        say("PREMIUM_JUDGE=1 but no OPENROUTER_API_KEY / PREMIUM_JUDGE_API_KEY — skipped")
        return {"enabled": True, "skipped": "no_api_key", "cost_usd": 0.0}

    candidates = select_candidates(records, config)
    if not candidates:
        return {"enabled": True, "judgments": [], "cost_usd": 0.0}

    cache_file = cache_path(cache_root)
    cache = _load_cache(cache_file)
    entries = cache.setdefault("entries", {})

    out_dir = pass_dir / "premium-judge"
    out_dir.mkdir(parents=True, exist_ok=True)
    judgments: list[dict] = []
    spent = 0.0
    budget = config.budget_usd

    for candidate in candidates:
        if spent >= budget:
            say(f"[premium-judge] budget cap ${budget:.2f} reached — stopping")
            break
        record = candidate["record"]
        issue = candidate["issue"]
        trip_dir = _resolve_trip_dir(pass_dir, record)
        packet = build_evidence_packet(record, issue, trip_dir)
        packet_for_hash = {k: v for k, v in packet.items() if k != "frame_paths"}
        digest = evidence_hash(config.model, packet_for_hash)

        if digest in entries:
            judgment = {**entries[digest]["judgment"], "cached": True, "evidence_hash": digest}
            cost = 0.0
            tokens = {"prompt": 0, "completion": 0}
        else:
            frames = [Path(path) for path in packet.get("frame_paths") or []]
            try:
                parsed, cost, tokens = call_premium_judge(
                    model=config.model,
                    packet=packet,
                    frame_paths=frames,
                    api_key_value=key,
                    base_url=base_url,
                    max_images=config.max_images,
                )
            except urllib.error.HTTPError as error:
                detail = error.read().decode(errors="replace")[:200]
                say(f"[premium-judge] HTTP {error.code}: {detail}")
                break
            except OSError as error:
                say(f"[premium-judge] {error}")
                break
            if spent + cost > budget:
                say(f"[premium-judge] next call ${cost:.3f} would exceed budget — stopping")
                break
            judgment = {**parsed, "cached": False, "evidence_hash": digest}
            entries[digest] = {
                "judgment": parsed,
                "model": config.model,
                "trip_key": candidate["trip_key"],
            }
            spent += cost

        row = {
            "trip_key": candidate["trip_key"],
            "task": packet.get("task"),
            "repeat": packet.get("repeat"),
            "outcome": packet.get("outcome"),
            "waste_score": packet.get("waste_score"),
            "cheap_summary": packet.get("cheap_summary"),
            "premium": judgment,
            "cost_usd": cost,
            "tokens": tokens,
            "model": config.model,
        }
        judgments.append(row)
        record["premium_judge"] = row["premium"]
        record["premium_judge_cost_usd"] = cost

    _save_cache(cache_file, cache)

    summary = build_pass_summary(judgments)
    cost_payload = {
        "model": config.model,
        "budget_usd": budget,
        "spent_usd": round(spent, 5),
        "calls": len([row for row in judgments if not row["premium"].get("cached")]),
        "cached": len([row for row in judgments if row["premium"].get("cached")]),
    }
    (out_dir / "judgments.json").write_text(json.dumps(judgments, indent=2) + "\n")
    (out_dir / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    (out_dir / "cost.json").write_text(json.dumps(cost_payload, indent=2) + "\n")
    (out_dir / "summary.md").write_text(render_summary_md(summary, cost_payload) + "\n")
    say(
        f"[premium-judge] {len(judgments)} judgments "
        f"(${spent:.3f} / ${budget:.2f} budget) -> {out_dir}/summary.md"
    )
    return {"enabled": True, "judgments": judgments, "summary": summary, "cost_usd": spent, **cost_payload}


def build_pass_summary(judgments: list[dict]) -> dict[str, Any]:
    buckets: dict[str, dict] = {}
    for row in judgments:
        premium = row.get("premium") or {}
        cause = (premium.get("root_cause") or "unknown").strip()
        key = cause.lower()[:120]
        bucket = buckets.setdefault(
            key,
            {
                "root_cause": cause,
                "count": 0,
                "trips": [],
                "fixes": [],
                "research_notes": [],
                "sources": [],
                "quality_failures": 0,
            },
        )
        bucket["count"] += 1
        bucket["trips"].append(row.get("trip_key"))
        fix = (premium.get("fix_proposal") or "").strip()
        if fix and fix not in bucket["fixes"]:
            bucket["fixes"].append(fix)
        note = (premium.get("research_notes") or "").strip()
        if note and note not in bucket["research_notes"]:
            bucket["research_notes"].append(note)
        for src in premium.get("sources") or []:
            s = str(src).strip()
            if s and s not in bucket["sources"]:
                bucket["sources"].append(s)
        if premium.get("quality_pass") is False:
            bucket["quality_failures"] += 1
    ranked = sorted(
        buckets.values(),
        key=lambda item: (-item["quality_failures"], -item["count"]),
    )
    return {"recurring_issues": ranked, "total_judgments": len(judgments)}


def render_summary_md(summary: dict[str, Any], cost: dict[str, Any]) -> str:
    lines = [
        "# Premium judge (this pass)",
        "",
        f"Model: `{cost.get('model')}` — spent **${cost.get('spent_usd', 0):.3f}** "
        f"of ${cost.get('budget_usd', 0):.2f} budget "
        f"({cost.get('calls', 0)} API calls, {cost.get('cached', 0)} cache hits).",
        "",
        "## Fix next (recurring)",
        "",
    ]
    for index, bucket in enumerate(summary.get("recurring_issues") or [], start=1):
        lines.append(f"{index}. **{bucket.get('root_cause')}** — {bucket['count']} trip(s)")
        for note in bucket.get("research_notes") or []:
            lines.append(f"   - Research: {note}")
        for src in bucket.get("sources") or []:
            lines.append(f"   - Source: {src}")
        for fix in bucket.get("fixes") or []:
            lines.append(f"   - Fix: {fix}")
        lines.append("")
    if len(lines) <= 6:
        lines.append("_No premium judgments this pass._")
    return "\n".join(lines)


def _resolve_trip_dir(pass_dir: Path, record: dict) -> Path | None:
    catalog_task = record.get("task_id")
    run_task = record.get("task")
    step_id = record.get("step_id")
    repeat = record.get("repeat")
    if not run_task:
        return None
    if catalog_task and step_id:
        base = pass_dir / str(catalog_task) / "steps" / str(step_id)
    elif catalog_task:
        base = pass_dir / str(catalog_task)
    else:
        base = pass_dir / str(run_task).split(":")[0]
    for folder in (base / f"{run_task}-r{repeat}", base):
        if folder.is_dir() and (folder / "review.json").exists():
            return folder
        trip_json = folder / f"{run_task}-r{repeat}" / "trip.json"
        if trip_json.exists():
            return trip_json.parent
    return base if base.is_dir() else None