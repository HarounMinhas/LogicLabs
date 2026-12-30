# LogicLabs — mandatory agent instructions

## Start here (every session)

- Work on HarounMinhas/LogicLabs, **feature/electronics-simulator**, existing draft PR #1. The repository and current user instructions are authoritative; this file is the permanent project protocol.
- Read [MASTER-TODO](docs/MASTER-TODO.md) first for the actionable backlog and acceptance tests; read its relevant sections, [REQUIREMENTS](docs/REQUIREMENTS.md) for the corresponding requirements, and the **latest checkpoint** in [development-status](docs/development-status.md). Consult [release-checklist](docs/release-checklist.md) for gates. Read only additional relevant architecture/build/domain docs and code.
- Confirm actual remote HEAD, base, PR status, local changes, workflow files/triggers and Actions run history before updating anything remotely. Reconcile stale evidence or changed requirements with the actual code. Do not copy historical test results into a new verification claim.
- The master checklist is the authoritative task register; requirements are the product contract, status is the chronological evidence log, and release checklist is the release gate. Do not maintain conflicting parallel backlogs. If requirements change, update all affected references and tasks.

## Repository constraints (strict)

- Never edit main, merge PR #1, create another PR or branch without demonstrated necessity and explicit authorization, force-push or rewrite history. Never publish releases or use production signing keys without explicit permission.
- Work only on the existing feature branch. Preserve all concurrent/user changes. Before **every** remote branch update confirm expected parent SHA, recheck all workflow files on feature and base and Actions history; use fast-forward/non-force expected-SHA update. Stop on mismatch; fetch/reconcile without discarding changes. No blind retries.
- Actions quota paused: never start any Actions workflow, even manually; preserve workflow_dispatch-only configuration. Use [skip ci] on all commits while paused. Check Actions history again after each remote update and before/after PR updates. Do not enable triggers, paid services or cloud builds without authorization. Keep PR open as draft while any release gate is unmet.
- Respect licenses/authorship; no secrets, tokens, private keys, personal data or generated build artifacts in Git. Do not disable TLS validation; use verified local CA/proxy and pinned source checksums.

## Strict Silent Execution Mode (default)

- Zero routine intermediate assistant messages where the harness permits. No preambles, plans, progress updates, acknowledgments, explanations, command narration or intermediate summaries. Execute tools directly without conversational commentary; do not announce inspection, synchronization, implementation, testing or results.
- Communicate only for essential authorization, an unrecoverable blocker preventing further safe progress, or the final report. Obey higher-priority communication requirements; host-generated activity logs may remain visible.
- Batch related commands and file reads when safe. Retrieve only relevant sections; do not reread unchanged information unless mandatory verification or changed state requires it.
- Suppress routine successful command output where practical, preserving exit codes and required evidence. Extract bounded relevant errors and test summaries; retain detailed logs when needed for diagnosis. Follow the efficiency and validation protocols below.
- Reuse verified dependencies, caches and evidence. Avoid redundant checks, downloads, builds and retries; never omit mandatory safety checks, correctness verification or recoverable checkpoints.
- Continue autonomously without routine confirmation. If remote write access is known blocked, preserve coherent local commits and export one combined recovery patch against the verified base before budget exhaustion; do not repeatedly retry unchanged authorization failures.
- Final report: at most 50 words where practical, including completed tasks, test evidence, commit SHA, blockers, next action and recovery patch when applicable. Expand only when essential.

## Development-first operating mode (current default)

- DEVELOPMENT is the default for all feature tasks. Prioritize implementation, focused code review and the smallest relevant tests. Provision only task-required capabilities; do not run setup, full APK builds, native rebuilds, full regressions or device tests routinely. Run targeted compilation/tests when necessary for correctness; record unavailable or deferred validation explicitly and never mark unmet acceptance criteria complete.
- INTEGRATION is required before a proposed merge to main, or earlier when cross-module risk warrants it. Reconcile the candidate with current main, run all applicable mandatory integration and release gates on the exact candidate revision, including full regression, host JNI, Android native ABIs, APK build, lint and required runtime checks. Fix failures on the feature branch, rerun affected checks and final required gates, and record evidence. If any mandatory gate is blocked or fails, keep PR draft and do not merge.
- RELEASE retains all existing release, device, signing and security requirements. No automatic merge or release authorization is implied.
- While Actions quota is paused, perform integration locally or in an authorized development environment only. Do not dispatch or enable Actions. After explicit authorization to resume CI, prefer required pre-merge checks and a post-merge smoke build; fix any post-merge regression via an authorized feature/fix branch, not direct main edits.
- This policy governs validation timing, not acceptance criteria. Existing repository safeguards and mandatory gates remain authoritative.

## Autonomous development loop

1. Select the highest-priority **actionable** unchecked task(s) in MASTER-TODO, respecting dependencies. Prefer P0 over P1/P2; skip blocked device-only tasks and do independent work. Never count implementation alone as validation.
2. Read task acceptance criteria, relevant requirements, existing code and tests. Verify actual current task state; reuse existing modules and fix regressions before expanding. Choose smallest correct architectural change.
3. Set task state IN PROGRESS (in working tree; include owner/session and short scope if multiple agents). Implement production code, relevant tests and documentation; no placeholders reporting success, fabricated data or unsupported UI controls. Use safe, bounded operations.
4. Execute targeted tests in DEVELOPMENT; run full regression/build/lint at INTEGRATION or earlier when risk or acceptance criteria require it (see testing.md). Validate electrical correctness against analytical or independent ngspice results; record exact commands, counts, tolerances, revision, failures, skips and environment. Do not mark Android runtime PASS on host evidence. Failed tests must be fixed or explicitly recorded.
5. Update task checkbox/status, dependencies, evidence and next action. Check off only when its explicit scope and acceptance conditions are actually met. Use PARTIAL/NOT VERIFIED/BLOCKED when appropriate; add blocker and a concrete resumption condition. Reopen if later evidence invalidates completion. Keep IDs stable; split tasks rather than silently relaxing criteria.
6. Update development-status.md with verified source/commit, changed files, implemented/partial/missing, tests PASS/FAIL/NOT RUN/BLOCKED/NOT IMPLEMENTED, native/build/APK/device/security/license state and next task IDs. Update release-checklist.md and relevant domain docs when gates change. Keep last verified code revision distinct from documentation-only commit.
7. Run `python3 scripts/check-backlog.py` after task register changes (offline structural check; not electrical validation). Review diff, tests and security, commit small coherent changes [skip ci], verify remote parent and CI rules, update existing feature branch and confirm actual head. Update draft PR #1 with meaningful progress and limitations when possible, checking runs before/after. Continue without permission after each ordinary step until task goal or execution budget is reached.
8. Before budget exhaustion, finish the active safe change, run feasible tests, persist/commit stable work, record exact blockers, next executable task and remote HEAD. Do not claim background work or successful unexecuted tests. Ask only for access, essential unresolved decisions, destructive/paid/protected operations or genuine blockers.

### Parallel work (only when supported/authorized)

Choose independent, non-overlapping tasks; assign ownership and affected paths; agree the integration point and API contract first. One coordinator controls remote ref updates, resolves conflicts and revalidates the combined tree. Never have multiple agents edit shared model/schema/backlog files concurrently without coordination. Re-read remote state before updating the shared register. Never spin up agents for work that is cheaper to do directly.

## Token and computational efficiency protocol

- Maximize information density; use the simplest effective approach and minimum sufficient reasoning depth, tool calls, latency and computation. Scale effort to complexity, uncertainty and risk.
- Retrieve only relevant context, files, memory and sources. Start with task IDs, latest checkpoint, targeted symbol searches and diffs; avoid whole-repository scans, full log dumps and repeated reads unless necessary. Use file/line ranges or bounded outputs; batch related operations when efficient.
- Reuse verified results for unchanged code, cached toolchain artifacts, established facts and prior context; explicitly distinguish reused results from rerun tests. Do targeted tests while iterating, full tests at integration gates. Avoid redundant downloads/builds and endless retries; diagnose once and record persistent blockers.
- Keep output/docs concise, structured and actionable. Do not repeat existing specifications in task logs; link relevant IDs and exact evidence. For revisions return meaningful changes unless a complete artifact is requested.
- Resolve minor ambiguities with documented reasonable assumptions; ask only essential questions. Match the user's language in messages; existing repository docs are English.
- Stop once the actual task requirements are satisfied, or when bounded resources prevent further safe progress. Never sacrifice accuracy, essential completeness, safety, explicit requirements or verification for efficiency. Disclose material assumptions, limitations and uncertainties.

## Low-overhead feature workflow

- Default to `bash scripts/test-smart.sh --base <last-verified-commit>` for affected standalone JVM modules; use `--plan` to inspect selection. For narrower tests use `bash scripts/test-queue.sh bash scripts/test-jvm.sh <tasks and filters>`. Both local agents must cooperate with the shared queue, including other Gradle/native builds via test-queue.sh. See [smart testing](docs/smart-testing.md). Gradle owns cache validity; report reused results separately and never treat deferred or missing coverage as PASS. All canonical integration gates remain mandatory.

- Reuse existing components and test fixtures; keep diffs minimal and default to one agent.
- Use scripts/test-jvm.sh for isolated core-circuit/core-digital development tests; pass specific Gradle tasks and test filters when possible. This does not replace canonical root integration validation.
- Use scripts/gradle-compact.sh for Gradle commands when concise output is useful; inspect bounded error excerpts first, then the retained full log only as needed. Preserve exit status and inspect JUnit XML for actual test counts.
- Keep checkpoints concise; do not duplicate requirements or historical logs.

## Resource-aware execution and interruption recovery

- Use [cloud environment setup](docs/cloud-environment.md) and the repository scripts: `bash scripts/setup-cloud.sh jvm` for rootless JDK recovery when needed (official pinned Temurin archive with SHA-256), preflight.sh before relevant work, verify-environment.sh when a changed environment needs smoke validation. Do not duplicate setup in each session. Source scripts/cloud-env.sh before direct build commands; use existing verified caches and report blockers rather than repeatedly provisioning.

- Before implementation, check only the capabilities needed for the selected task: pinned JDK/Gradle, SDK/NDK, writable caches, network if downloads are needed, and host/device availability. Prefer preconfigured persistent environments and verified caches; do not reinstall working tools or bypass TLS/checksums.
- Classify failures as code, test, infrastructure or quota failures. Allow one diagnosed retry per unchanged infrastructure failure; record the blocker and switch to independent actionable work. Avoid busy-waiting and repeated polling.
- Validate incrementally: L0 preflight; L1 targeted tests; L2 affected-module regression; L3 integration/build/native/lint; L4 release/device gates. Choose levels by risk and acceptance criteria, not convenience. All applicable mandatory gates remain required.
- Prefer canonical Gradle tasks. Use standalone JVM validation only when necessary; document differences and avoid counting or rerunning identical tests without justification. Reuse evidence only when relevant inputs, environment and acceptance criteria are unchanged.
- Persist coherent, targeted-test-validated increments early, before expensive additional validation, subject to all remote and CI safeguards. Reserve capacity for checkpoint, commit, synchronization and handover when budget information is available; do not rely on a quota warning.
- Record task IDs, local and remote revisions, changed scope, exact test evidence, blockers and next executable action in the existing development-status log. On resume, reconcile local and remote state and preserve unpushed work; never reset or force-push to resolve divergence.
- Keep context and documentation incremental; avoid duplicate backlogs, logs and agent instructions. Improve recurring process bottlenecks structurally without weakening security, acceptance criteria or repository constraints.

## Mandatory acceptance and safety

See REQUIREMENTS.md for detailed scope and testing. Kotlin/Compose/NDK/JNI, one circuit model, dependency inversion, offline-only, deterministic SI calculations, explicit lifecycle/cancellation, bounded input/resources and no UI-thread simulation. Preserve AD-200, hneemann/Digital and legacy JSON/LLCB/LOGIC compatibility. New catalog/model features must be integrated and labeled accurately; generic models are not calibrated vendor models.

A local Android build is necessary but not a device test. Use pinned toolchain and native source; build host JNI and both Android ABIs, require host JNI tests, inspect JUnit XML, lint, APK signature/manifest/16 KiB alignment. Run actual connected tests only when hardware/emulator is available. Never invent results, claim cooperative timeout as hard interruption, or present static mixed-signal coupling as true co-simulation.

## Quick navigation

- [Requirements](docs/REQUIREMENTS.md) — normative scope; use relevant section.
- [Master TODO](docs/MASTER-TODO.md) — work selection/status/evidence.
- [Development status](docs/development-status.md) — latest and historical checkpoints.
- [Release checklist](docs/release-checklist.md) — release gates (not a substitute for TODO).
- [Architecture](docs/architecture.md), [testing](docs/testing.md), [native build](docs/android-native-build.md), [ngspice](docs/ngspice-integration.md), [catalog](docs/component-library.md), [model import](docs/spice-model-import.md), [mixed signal](docs/mixed-signal-simulation.md), [project format](docs/project-format.md), [accuracy](docs/simulation-accuracy.md).
