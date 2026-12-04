"""Runs a suite across lab machines over SSH and gathers the results into one run folder.

Scenarios are dealt out longest first to the machine that would finish
soonest, counting each machine's lanes. Every machine checks out the same
pushed commit, runs its share with `scripts/test-loop.sh run`, and its run
folder is copied back with rsync into one local folder, which is graded as
one run.
"""

from __future__ import annotations

import os
import shlex
import subprocess
import threading
from dataclasses import dataclass
from pathlib import Path

import yaml

from lab.scenes import DATA, Scenario

FLEET = DATA / "fleet.yaml"
ROOT = DATA.parent


@dataclass(frozen=True)
class Host:
    name: str
    ssh: str
    repo: str
    lanes: int = 3


def load(path: Path = FLEET) -> tuple[list[Host], list[str]]:
    raw = yaml.safe_load(path.read_text()) or {}
    return [Host(**host) for host in raw.get("hosts") or ()], list(raw.get("forward") or ())


def cost(scenario: Scenario, seeds: list[str] | None, repeats: int | None) -> int:
    """Seconds of lane time a scenario takes at most."""
    return scenario.limit * len(seeds or scenario.seeds) * (repeats or scenario.repeats)


def shard(scenarios: list[Scenario], hosts: list[Host], seeds: list[str] | None = None,
          repeats: int | None = None) -> dict[str, list[str]]:
    """Scenario ids per host, longest first to whichever host would be free soonest."""
    shares: dict[str, list[str]] = {host.name: [] for host in hosts}
    busy = {host.name: 0.0 for host in hosts}
    lanes = {host.name: max(1, host.lanes) for host in hosts}
    for scenario in sorted(scenarios, key=lambda one: -cost(one, seeds, repeats)):
        host = min(busy, key=lambda name: (busy[name] + cost(scenario, seeds, repeats) / lanes[name], name))
        shares[host].append(scenario.id)
        busy[host] += cost(scenario, seeds, repeats) / lanes[host]
    return {name: ids for name, ids in shares.items() if ids}


def remote_command(host: Host, revision: str, ids: list[str], name: str, seeds: list[str] | None,
                   repeats: int | None, forward: list[str]) -> str:
    """What the host runs: read forwarded variables from input, check out the revision, run its share."""
    run = ["scripts/test-loop.sh", "run", *ids, "--name", name]
    for seed in seeds or ():
        run += ["--seed", seed]
    if repeats:
        run += ["--repeats", str(repeats)]
    reads = "".join(f"IFS= read -r {variable}; export {variable}; " for variable in forward)
    return (f"{reads}cd {shlex.quote(host.repo)} && git fetch -q origin && git checkout -q {shlex.quote(revision)} "
            f"&& {' '.join(shlex.quote(part) for part in run)}")


def pushed_revision() -> str:
    """The commit to run, which must be clean and on the remote so every machine can check it out."""
    def git(*args: str) -> str:
        return subprocess.run(["git", *args], cwd=ROOT, text=True, capture_output=True).stdout.strip()

    if git("status", "--porcelain", "--untracked-files=no"):
        raise SystemExit("Commit first: every machine runs the same pushed commit.")
    revision = git("rev-parse", "HEAD")
    if not git("branch", "-r", "--contains", revision):
        raise SystemExit("Push first: the machines check the commit out from the remote.")
    return revision


def run(scenarios: list[Scenario], hosts: list[Host], forward: list[str], out: Path, seeds: list[str] | None,
        repeats: int | None, dry: bool = False) -> dict[str, int]:
    """Runs each host's share at once and copies its results into `out`. Returns each host's exit code."""
    revision = "HEAD" if dry else pushed_revision()
    shares = shard(scenarios, hosts, seeds, repeats)
    by_name = {host.name: host for host in hosts}
    secrets = "".join(os.environ.get(variable, "") + "\n" for variable in forward)
    codes: dict[str, int] = {}

    def one(name: str, ids: list[str]) -> None:
        host = by_name[name]
        share = f"{out.name}-{name}"
        command = remote_command(host, revision, ids, share, seeds, repeats, forward)
        copy = ["rsync", "-a", f"{host.ssh}:{host.repo}/scripts/results/test-loop/{share}/", f"{out}/"]
        if dry:
            print(f"[{name}] {len(ids)} scenarios: ssh {host.ssh} {command}\n[{name}] then: {' '.join(copy)}")
            codes[name] = 0
            return
        done = subprocess.run(["ssh", host.ssh, command], input=secrets, text=True)
        codes[name] = done.returncode
        out.mkdir(parents=True, exist_ok=True)
        subprocess.run(copy, check=False)

    threads = [threading.Thread(target=one, args=item) for item in shares.items()]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    return codes
