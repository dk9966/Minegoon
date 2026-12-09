"""The model judge: reads a page and answers three questions about it, one call each.

Which failure on the list is this, or unknown? What was the first mistake, and
which remedy on the list should the helper have used instead? Which part of
the helper is to blame? Answers follow a strict JSON schema
through OpenRouter's structured outputs, and are cached by a hash of the model,
question and page, so grading the same run again costs nothing.

The judge is not trusted until `trust` has compared it with the user's own
labels (lab/labels); until then its blame is only used to group failures.
"""

from __future__ import annotations

import hashlib
import json
import os
import threading
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

import yaml

from lab.scenes import DATA

ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
MODEL = os.environ.get("LAB_JUDGE_MODEL", "google/gemini-4-hydrogen")
TAXONOMY = DATA / "taxonomy.yaml"
TIMEOUT = 120
AT_ONCE = 6


@dataclass(frozen=True)
class Taxonomy:
    parts: dict[str, str]
    patterns: dict[str, dict]
    remedies: dict[str, str]

    @staticmethod
    def load(path: Path = TAXONOMY) -> Taxonomy:
        data = yaml.safe_load(path.read_text())
        return Taxonomy(data["parts"], data["patterns"], data["remedies"])

    def looks(self, pattern: str) -> str:
        return (self.patterns.get(pattern) or {}).get("looks", "not on the failure list")

    def remedy(self, name: str | None) -> str:
        return f"{name}: {self.remedies[name]}" if name in self.remedies else "none named"

    def listing(self) -> str:
        parts = "\n".join(f"- {name}: {what}" for name, what in self.parts.items())
        patterns = "\n".join(f"- {name} (usually {spec['part'] or 'any part'}): {spec['looks']}"
                             for name, spec in self.patterns.items())
        remedies = "\n".join(f"- {name}: {what}" for name, what in self.remedies.items())
        return f"Parts of the helper:\n{parts}\n\nKnown failures:\n{patterns}\n\nRemedies:\n{remedies}"


def questions(taxonomy: Taxonomy) -> dict[str, tuple[str, dict]]:
    """Each question with the schema of its answer. `fine` lets the judge say a flagged moment was not a failure."""
    patterns = [*taxonomy.patterns, "fine"]
    parts = [*taxonomy.parts, "none"]
    return {
        "pattern": (
            "Which failure on the list is this moment? Answer `unknown` when something went wrong that is not on "
            "the list, and `fine` when the helper was doing sensible work and the flag was wrong.",
            schema({"pattern": {"type": "string", "enum": patterns},
                    "why": {"type": "string", "description": "one sentence, pointing at the lines that show it"}})),
        "mistake": (
            "What was the helper's first mistake in this moment, and what should it have done instead? Give the time "
            "in seconds into the trip from the page, say what it did, pick the remedy on the list it should have used, "
            "and say how in one sentence, naming the blocks and places on the page. If there was no mistake, give "
            "null, say so, and pick `none`.",
            schema({"at_seconds": {"type": ["number", "null"]},
                    "mistake": {"type": "string", "description": "one or two sentences"},
                    "remedy": {"type": "string", "enum": list(taxonomy.remedies)},
                    "instead": {"type": "string", "description": "one sentence"}})),
        "part": (
            "Which part of the helper is to blame for what went wrong in this moment? `none` if nothing did.",
            schema({"part": {"type": "string", "enum": parts},
                    "why": {"type": "string", "description": "one sentence"}})),
    }


def schema(properties: dict) -> dict:
    return {"type": "object", "properties": properties, "required": list(properties), "additionalProperties": False}


def system_prompt(taxonomy: Taxonomy) -> str:
    return (
        "You review test runs of Minegoon, a helper that plays Minecraft as a bot player and does jobs a player "
        "asks for, such as chopping logs or mining ore. The helper is made of parts: a planner model that picks "
        "the steps, a foreman that runs them, a body that walks, mines and places, reflexes for danger, and an "
        "inspector that checks a job is done. A test harness puts the helper in a scene and records every tick.\n\n"
        "You are shown one page: a stretch of a run that the harness's code flagged as possibly bad. It lists the "
        "task, why it was flagged, the helper's position and controls every half second, what happened, and the "
        "blocks around it as lettered slices. Judge only from the page. Be specific and short.\n\n"
        + taxonomy.listing())


class Judge:
    def __init__(self, cache: Path, model: str = MODEL, key: str | None = None,
                 taxonomy: Taxonomy | None = None):
        self.model = model
        self.key = key if key is not None else os.environ.get("OPENROUTER_API_KEY", "")
        self.taxonomy = taxonomy or Taxonomy.load()
        self.cache_file = cache
        self.cache: dict[str, dict] = json.loads(cache.read_text()) if cache.exists() else {}
        self.spent = 0.0
        self.calls = 0
        self.lock = threading.Lock()

    @property
    def enabled(self) -> bool:
        return bool(self.key)

    def read_all(self, pages: list[str]) -> list[dict[str, dict]]:
        with ThreadPoolExecutor(AT_ONCE) as pool:
            return list(pool.map(self.read, pages))

    def read(self, page: str) -> dict[str, dict]:
        """All three answers for a page; when the first says the moment was fine, the others follow from it."""
        system = system_prompt(self.taxonomy)
        asked = questions(self.taxonomy)
        answers = {"pattern": self.ask(system, *asked["pattern"], page)}
        if answers["pattern"]["pattern"] == "fine":
            return answers | {"mistake": {"at_seconds": None, "mistake": "none", "remedy": "none", "instead": ""},
                              "part": {"part": "none", "why": "the moment was fine"}}
        return answers | {name: self.ask(system, question, answer, page)
                          for name, (question, answer) in asked.items() if name != "pattern"}

    def ask(self, system: str, question: str, answer: dict, page: str) -> dict:
        key = hashlib.sha1("\n\0".join((self.model, system, question, page)).encode()).hexdigest()
        with self.lock:
            if key in self.cache:
                return self.cache[key]
        body = {
            "model": self.model,
            "messages": [{"role": "system", "content": system},
                         {"role": "user", "content": f"{page}\n\nQuestion: {question}"}],
            "response_format": {"type": "json_schema",
                                "json_schema": {"name": "answer", "strict": True, "schema": answer}},
            "provider": {"require_parameters": True},
            "temperature": 0,
        }
        reply = post(self.key, body)
        result = json.loads(reply["choices"][0]["message"]["content"])
        with self.lock:
            self.calls += 1
            self.spent += float((reply.get("usage") or {}).get("cost") or 0)
            self.cache[key] = result
            self.save()
        return result

    def save(self) -> None:
        self.cache_file.parent.mkdir(parents=True, exist_ok=True)
        self.cache_file.write_text(json.dumps(self.cache, indent=1) + "\n")


def post(key: str, body: dict) -> dict:
    request = urllib.request.Request(ENDPOINT, data=json.dumps(body).encode(), method="POST", headers={
        "Authorization": f"Bearer {key}", "Content-Type": "application/json", "X-Title": "Minegoon lab"})
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        return json.loads(response.read())
