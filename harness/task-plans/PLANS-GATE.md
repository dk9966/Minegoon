# Plans-before-loop gate

**Owner rule:** task list, harness plans, and **time estimates** from the plans agent are merged **before** the autonomous test fix loop runs.

While `plans_status.ready` is `false` in `catalog.yaml`:

- OK: `task-tests.sh validate`, harness/judge/plugin development, unit tests.
- Blocked: `task-tests.sh quick`, `task-tests.sh <pass-id>`, `infra/agents/run-task-pass.sh`.

After merge, set:

```yaml
plans_status:
  ready: true
```

Override one run: `TASK_TEST_LOOP_ALLOWED=1` (owner only).

Loop uses merged **`expected_sec`**, activity boundaries, **peaceful** setup, **generous caps** (`caps.py`), then tightens from trip history.