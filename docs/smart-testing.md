# Local smart testing

Run from either clone: `bash scripts/test-smart.sh --base <last-verified-commit>`.
Use `--plan` to preview, or `--all` for all standalone JVM modules.
The baseline must be chosen by the agent from valid evidence, not assumed to be HEAD.
Committed, staged, unstaged and untracked changes are considered. Unknown paths
conservatively select all JVM modules and report deferred coverage. Core changes
select downstream modules. Android-only and excluded source coverage is not proven.

Both clones share a per-user flock lock. Use `bash scripts/test-queue.sh bash scripts/test-jvm.sh :core-circuit:test --tests '*ExampleTest'`
for an explicitly targeted test. All cooperating agents must use the queue.
The default lock wait is 900 seconds; timeout is a blocker, not a test failure.
Gradle handles up-to-date and build-cache decisions; no custom PASS cache.
The XML summary applies only after successful unfiltered selected tasks; counts
may include reused results and skips, not necessarily fresh executions.
Inspect the retained Gradle log for task execution status when needed.
Never use a stale XML report after a failed build or as Android acceptance.

This is a development aid, not a replacement for canonical integration, host JNI,
Android compilation, device tests, lint, security or release gates.
Do not run GitHub Actions while paused. Measure actual wall time before claiming savings.
