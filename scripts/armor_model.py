#!/usr/bin/env python3
"""OpenRouter-shaped stand-in for one request: a full set of diamond armor.

The plugin calls this the way it calls OpenRouter. The planner model name is
treated as the big model and the desk name as the small one. Each call is
appended to scripts/armor-model/calls.jsonl before it is answered, so a run
still has the list if the plugin log is lost.

It never orders strip mining. It mines diamonds in sight until all 24 are
held, walking the caves whenever none are left in sight, then makes one of
each piece.
"""

from __future__ import annotations

import json
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent / "armor-model"
LOG = ROOT / "calls.jsonl"
PIECES = ("diamond_helmet", "diamond_chestplate", "diamond_leggings", "diamond_boots")
DIAMONDS = 24

PLAN = {
    "steps": [
        f"Get all {DIAMONDS} diamonds in one trip down, through caves. Do not strip mine.",
        "Craft one diamond helmet, one diamond chestplate, one diamond leggings, and one diamond boots.",
    ],
    "done_when": [{"kind": "have", "item": piece, "count": 1} for piece in PIECES],
}


def calls(briefing: str, tool: str, item: str) -> list[str]:
    """The briefing's lines for `tool` calls on `item`, oldest first."""
    return [line for line in briefing.splitlines() if line.startswith(f'{tool} {{"item":"{item}"')]


def last_call(briefing: str) -> str:
    so_far = re.search(r"^So far[^\n]*:\n(.*?)\nNow ", briefing, re.M | re.S)
    made = [line for line in so_far.group(1).splitlines() if not line.startswith("note: ")] if so_far else []
    return made[-1] if made else ""


def diamonds_held(briefing: str) -> int:
    mined = calls(briefing, "mine", "diamond")
    held = re.search(r"holding (\d+)\.", mined[-1]) if mined else None
    return int(held.group(1)) if held else 0


def choose(body: dict) -> dict:
    user = body["messages"][-1]["content"]
    names = [tool["function"]["name"] for tool in body["tools"]]
    if "start_mission" in names:
        said = user
        for line in user.splitlines():
            if " said: " in line:
                said = line.split(" said: ", 1)[1]
                break
        return {"tool": "start_mission", "arguments": {"request": said}}
    if "Plan: none yet" in user:
        return {"tool": "write_plan", "arguments": PLAN}
    held = diamonds_held(user)
    if held < DIAMONDS:
        last = last_call(user)
        if last.startswith('mine {"item":"diamond"') and " -> failed " in last:
            return {"tool": "explore", "arguments": {"for": "diamond", "way": "cave"}}
        return {"tool": "mine", "arguments": {"item": "diamond", "count": DIAMONDS - held}}
    for piece in PIECES:
        if not any(" -> ok " in line for line in calls(user, "make", piece)):
            return {"tool": "make", "arguments": {"item": piece, "count": 1}}
    return {"tool": "finish", "arguments": {"summary": "Holding a full set of diamond armor."}}


class Handler(BaseHTTPRequestHandler):

    def do_POST(self) -> None:
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        model = (body.get("models") or ["live"])[0]
        answer = choose(body)
        user = body["messages"][-1]["content"]
        size = "big" if model == "big" else "small"
        what = answer["tool"]
        record = {"size": size, "model": model, "what": what, "arguments": answer["arguments"]}
        ROOT.mkdir(parents=True, exist_ok=True)
        with LOG.open("a") as log:
            log.write(json.dumps(record) + "\n")
        print(f"model fire: {size} {model} {what}", flush=True)
        message = {"role": "assistant", "content": None, "tool_calls": [{
            "id": "call-1", "type": "function",
            "function": {"name": answer["tool"], "arguments": json.dumps(answer["arguments"])},
        }]}
        payload = {
            "model": model,
            "choices": [{"message": message}],
            "usage": {"prompt_tokens": max(1, len(user) // 4), "completion_tokens": 40, "cost": 0.0},
        }
        data = json.dumps(payload).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format: str, *args: object) -> None:
        pass


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    ROOT.mkdir(parents=True, exist_ok=True)
    print(f"armor model listening on {port}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
