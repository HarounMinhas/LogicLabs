# Release checklist — draft only

No production release or signing-key use is authorized. This is a gate list,
not a statement that all gates pass. See [development status](development-status.md),
[master TODO](MASTER-TODO.md), [requirements](REQUIREMENTS.md) and [agent protocol](../AGENTS.md).
Checked gates below are historical evidence for the last verified code revision;
reopen any affected gate after relevant code changes.

Latest local verification at `130ffaa` (2026-12-26) covers 388 tests including
18 host JNI and seven worker tests, lint (62 warnings), both native targets and both debug
APKs. See [development status](development-status.md) for hashes and validation.
Legacy migration passed host fixtures. Android import, recovery, cancellation
and JNI runtime remain unverified. Worker resource limits passed on Linux.
Verify installed executable launch, limits and recovery on device before release.

- [x] Full current Gradle JVM and Android unit suite, with mandatory host JNI.
- [x] Current lint, debug APK and instrumentation APK build (warnings remain).
- [x] Rebuild ngspice 47 and JNI for arm64-v8a and x86_64 from checked source.
- [x] APK integrity, v2 signature, package/version/min/target SDK, manifest,
  absence of INTERNET, native dependency closure, 16 KB ELF and ZIP alignment.
- [ ] Android JNI smoke test on actual hardware/emulator; DC, transient, AC,
  digital regression, lifecycle, cancellation and repeated executions.
- [ ] Offline physical-editor interactions, accessibility, project
  save/import/recovery, migrations, and no loss of existing project.
- [ ] Shared circuit model, editable schematic, undo/redo and professional
  instruments integrated with actual results; unsupported features explicit.
- [ ] Validated bounded model import, mixed-signal scope and scientific tests;
  native untrusted-input isolation and memory/CPU stress verification.
- [ ] Full distribution license and corresponding-source review; verify
  included native notices for exact binaries.
- [x] Debug APK hash and delivery without public release.
- [x] PR #1 stays draft until release gates pass. Main unchanged; no merge.
- [x] Actions quota preserved, no automatic or manual run until authorized.
- [ ] Final readiness review (T-05): all essential master TODO acceptance
  criteria and device gates pass; defer only explicitly scoped nonessential
  features with documented limits. Do not equate this checklist with release authorization.

To reactivate automatic CI after explicit quota restoration, restore the
branch-specific push and pull_request filters under `on:` in
`.github/workflows/electronics-build.yml`, add full native and lint validation,
and omit [skip ci] on future commits. Do not dispatch it now.
