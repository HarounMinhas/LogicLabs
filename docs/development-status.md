# Development status — 2026-12-24

Current task register: [MASTER-TODO.md](MASTER-TODO.md). Requirements: [REQUIREMENTS.md](REQUIREMENTS.md). Agent workflow: [AGENTS.md](../AGENTS.md). Read the latest checkpoint below rather than treating historical statuses as current.

Branch: `feature/electronics-simulator`, PR #1 (draft). Audited original HEAD
`745ccf8220c07d4eae3b88ba5007bfc68568bfda`, 25 commits ahead of main
`78b6bca1512002d58c6d95278a18617ddbb05c30`. Existing modules: app, core-digital,
core-bridge, core-data, core-designsystem, core-testing, feature-breadboard,
feature-instruments and feature-tools. All 14 changed paths were retrieved and
reviewed, including the solver, component model, gestures, painter and codecs.

## Phase 0 — baseline stabilization

- Existing educational R/C/LED/diode/battery/switch/potentiometer and 74xx engine
  retained. The resistor is never unioned in DSU; closed ideal switches are.
- Explicit deterministic timestep overload for the educational engine. Editor
  topology/value changes invalidate analog results and reset capacitor history;
  intentional switch operation preserves capacitor charge. Failed relaxation
  does not commit charge. The legacy wall-clock loop is still approximate.
- Invalid component/driver inputs rejected; explicit reference for analog
  drivers; limits on DC component count. The dense educational matrix and
  piecewise-linear diode remain approximations.
- JSON preflight before replacing active board: versions 1–3, full DIP
  footprint, finite clock, socket bounds, duplicate IDs and component validity.
  New electronics JSON and LLCB use version 3; v1/v2 remain readable. Encoded
  and inflated share sizes are bounded; corrupt trailing data is rejected.
- Canvas fit includes all passive pins, including wiper; socket ranges use
  topology constants. UI and gestures still require Android/manual validation.
- License: upstream LICENSE GPLv3; README identifies the combined app as
  GPL-3.0-only due to the hneemann/Digital derivative. Notices are retained.

### Verification

| Check | Status | Evidence |
|---|---|---|
| Original JVM regression suite | PASS | 104 JUnit tests, actual Kotlin 2.0.21 + JDK 17 build |
| Stabilized JVM suite | PASS | 111 JUnit tests; digital, bridge, persistence/share |
| Android Gradle project configuration | FAIL | AGP 8.5.2 resolution; Java network to proxy unreachable |
| Android compilation/unit tests/lint/emulator | NOT RUN | Gradle configuration blocked |
| Debug APK | NOT BUILT | Same blocker |
| Native engine | NOT IMPLEMENTED | Phase 2 follows |

JVM test scope: all core-digital Java/Kotlin production/test sources, all
core-bridge sources/tests, ProjectPersistence and CircuitShareBytecode and
their persistence tests. Other Android-dependent core-data tests and Compose
tests are excluded. The initial standalone compiler attempt included unrelated
Android-dependent tests and failed to resolve their omitted dependencies;
the corrected scope compiled and passed.

### Environment

Git, Python 3, GCC/G++, Make, JDK 17.0.21.1+2, Kotlin compiler 2.0.21,
Gradle 8.14, Android SDK 35 (platform r02/build-tools 35.0.0), NDK r27c
(27.2.12479018), CMake 3.22.1, Ninja (bundled with CMake), and platform-tools
ADB obtained locally. No emulator/device was configured. sdkmanager manifest
download failed; official SDK archives were installed after checking manifest
SHA-1 values. Git clone failed TLS; exact original commit archive downloaded
from GitHub codeload. GitHub connector used for actual commits. No paid service.

### CI quota

Commit `8076f988efc9fcd8553e0829ee8c30c18d64bb89` changed the only branch
workflow to `workflow_dispatch` only. Main has no workflow files.
Both push and pull_request run queries for that commit returned zero runs.
Do not dispatch CI while the quota is exhausted. After quota restoration,
restore the `push` branch filter and `pull_request` main filter under `on:`
in .github/workflows/electronics-build.yml and omit [skip ci] on future commits.

## Next phases

P0: independent circuit model, compiler, simulation contract and native
ngspice. Professional analysis/UI, true mixed-signal co-simulation,
local model import, instruments, schematic, general breadboards, undo/redo,
migration and performance work remain outstanding. PR stays draft.

## Phase 1 / 3 / 4 — independent foundation

- `:core-circuit` added as a JVM Gradle module; reusable validated circuit model,
  catalog, human SI parser, SPICE numeric formatting, engine interface/controller,
  OP/transient/AC/DC sweep netlist compiler and output-vector mapping.
- AD-200 adapter and net connectivity; digital circuits and unsupported console
  signals rejected explicitly. Existing storage/UI continue to use legacy model.
- PASS: 118 host JVM tests (111 stabilization + 7 compiler/adapter tests).
- NOT RUN: Android Gradle configuration/build; UI binding, native simulation and
  schematic/persistence migration remain unfinished at this checkpoint.

## Phase 2 / 3 / 5 — native integration checkpoint

- Added `:core-spice`, pinned ngspice 47 checksum and source patch, JNI and
  serialized coroutine engine, optional Android ABI packaging, host-native tests.
- PASS: host shared library build and JNI smoke suite (7 tests), including
  divider, source current, RC/RL transients, AC complex cutoff, DC sweep and
  sample-budget cleanup. Earlier unpatched startup generated an actual SIGSEGV;
  patched code passes the independent startup probe and full smoke suite.
- PASS: cross-compiled Android arm64-v8a and x86_64 ngspice/JNI libraries, correct
  unversioned SONAME, linked dependencies and 16 KB ELF segment alignment.
  Device execution and process-isolation validation NOT RUN.
- Explicit analog-only SPICE UI path with ground selection, OP/transient/AC/DC
  sweep, analysis-only AC excitation and actual result-vector preview. Legacy
  interactive digital/mixed solver retained; no professional co-simulation claim.
- Android SDK 34.0.0 build-tools additionally installed (AGP default).
  Gradle proxy routing corrected; core-circuit, core-digital, core-bridge and
  core-data Gradle tests reached a successful task status before a stale project
  configuration (feature dependency added during build) failed feature compilation.
  Full final Android build is being rerun; see final verification section.

The next Gradle JNI run exposed a real JVM SIGSEGV after ngspice changed the
process signal handler. Patched embedded initialization to leave host signal
handlers alone; enforce all native calls on one dedicated OS thread. Both
standalone and Gradle host JNI suites now PASS (7 tests, 0 skipped); rebuilt
both Android ABI libraries after the patch. Full Android build continues.

## Phase 8 — restricted import and full build checkpoint

- Added bounded, strict R/C/L, independent DC/AC V/I, E/G netlist parsing and
  canonical recompilation, one supported analysis, Android SAF document picker
  and independent result preview. Rejects any unknown directive, external
  model, include, raw expression or executable control block. No model library
  or schematic import. Four example netlists added.
- PASS: `gradle :core-circuit:test :core-digital:test testDebugUnitTest :app:assembleDebug`.
  330 tests in the Gradle XML results, zero failed/errors/skipped (including
  5 restricted-import tests and all 7 host JNI tests). Debug APK built.
- Prior complete APK: v2 signature and 16 KB zipalign check passed, arm64-v8a
  and x86_64 libraries and license assets present. Device/emulator NOT RUN.

## 2026-12-25 — continuation audit and circuit-core hardening

Last verified code commit: `f4f0e53eef7ccc3d7e248e33cd7e4aead8d068ad` (parent
`019a55174090b8a7b9106b0a7511b0c4307b59f1`, unchanged since the previous handoff).
Phase: P0 / A, C, D, I, L, P (partial). Status: development; not release-ready.

Implemented in core-circuit:
- Independent ideal voltage-source cycles rejected before native invocation,
  including equal-voltage parallel sources (underdetermined branch current).
  Finite series-resistor sources remain permitted. Dependent-source and
  inductor loops are not comprehensively diagnosed.
- DC sweep bounds follow the actual source's SI parameter range (current and
  voltage differ); reject non-representable increments and excessive samples.
  AC sweep starts below 1 pHz are rejected.
- Controller prevents overlapping analyses during cancellation cleanup, handles
  cancelled caller scopes, and exposes explicit result invalidation.
- Time-weighted real average power, energy and apparent power use the exact
  product of piecewise-linear voltage/current traces. Signed power follows
  passive convention; not a new physical meter or reactive-power implementation.

Tests executed: fresh standalone Kotlin 2.0.21/JDK 17/JUnit runs.
- PASS: 15 original core-circuit tests against the handoff source archive.
- PASS: 24 current core-circuit tests (9 new regressions).
- PASS: 139 standalone JVM regression tests in total, including the 24
  core-circuit tests, all core-digital and core-bridge Kotlin tests, and pure
  project persistence/share/file IO tests; zero failures. This is not a full
  Gradle or Android test run. The older intermediate 18/22/137 test counts
  overlap and must not be added.
- Historical full Gradle count of 338 and eight host JNI tests is not a
  current verification result. See the latest testing checkpoint below.

Environment reconstructed: JDK 17.0.21.1+2, Kotlin 2.0.21, Gradle 8.14,
AGP 8.5.2, SDK 35, build-tools 34/35, NDK r27c, ADB 37.0.4,
GCC/G++, Make, Python. Official SDK/NDK archives checked against repository
manifest checksums; Gradle and JDK archives SHA-256 verified. ngspice 47
source SHA-256 exactly matches the pinned recipe. Git clone succeeded using
the environment's supplied CA bundle (no TLS validation disabled).
Gradle initially failed AGP resolution due to a per-session proxy and missing
CA trust; importing both supplied certificates into a local Java truststore
and using the current session proxy restored artifact downloads.

Device validation: NOT RUN — ADB devices list empty; /dev/kvm absent.
Source manifest declares VIBRATE, no INTERNET; merged APK manifest still
requires verification. The existing Android JNI test is not a host test.
No new modules, dependencies, licenses, signing keys, or releases.

CI: main remains `78b6bca1512002d58c6d95278a18617ddbb05c30`, with no
workflow files. Feature branch contains only the workflow_dispatch workflow.
Actions API reported four historical runs (two push, two pull_request) from
2026-12-23 before CI was paused, and the same four after the hardening commit.
PR #1 remains open and draft. Keep quota restrictions and [skip ci].

Next action: finish local Gradle/native verification and run actual Android
JNI instrumentation on a compatible device. Then connect the shared engine
controller and result measurements to the UI; extend shared-model persistence
and editable schematic layout. No true transient mixed-signal co-simulation,
manufacturer model import, full instrumentation or professional release claim.

### Native host checkpoint
- PASS: Rebuilt the pinned ngspice 47 Linux shared engine and JNI against JDK
  17 with the existing source patch. The linked dependency resolves to the
  freshly compiled `libngspice.so.0`.
- PASS: all **12** host JNI JUnit tests, including the eight historical
  regressions and four newly executed scientific references: DC current
  sweep in amperes, RC discharge, generic LED KCL and model equation, and
  series RLC unity resistor gain/zero phase at resonance.
- The standalone 139-test JVM suite does not include these 12 host tests.
  They are distinct in this checkpoint (151 tests across the two suites).
- Device JNI remains NOT RUN.

Native reference commit: `c4730758e081eebcf15e5720b8316c32005ea08b`.
PASS: arm64-v8a cross-compilation using NDK r27c. All three native libraries
have AArch64 machine type, correct unversioned SONAME/NEEDED and 0x4000
(16 KiB) LOAD alignment. The x86_64 build and final APK packaging need a
separate completed verification. Gradle project configuration and task
enumeration now PASS; full unit tests, lint and APK tasks are separate gates.

### UI integration checkpoint
Implemented in app and feature-breadboard: app composition root injects the
SimulationEngine interface; analysis/import requests use the shared
SimulationController and await cancellation cleanup. The direct dependency
from feature-breadboard to core-spice was removed. UI exposes linear,
decade and octave AC requests; transient output and maximum step separately,
and optional initial conditions; changing analysis inputs clears prior
results. Actual Compose compilation, lint and device interactions still need
their final verification. The physical editor continues to use the legacy
circuit for project storage and live educational instrumentation.

Added mixed-signal and accuracy scope documentation. The current checked-in
ngspice COPYING and AUTHORS match the verified upstream archive byte-for-byte.

PASS: all eight example SPICE files loaded through RestrictedSpiceImport
and the real host ngspice JNI, including four added files for RC discharge,
RLC resonance, current sweep and controlled voltage. The probe checked the
divider, RC charge/discharge, current sweep and controlled-source endpoint
voltages against analytical references. Other example response shape
checks are covered separately by native unit tests; Android import NOT RUN.

### Full Gradle and dual-ABI checkpoint — 2026-12-25

Last verified code commit: `b0d7118bd6159ca2e34332103a75f331dcaa849e`.
Phase: P0 baseline and selected A–E/I/L/P/R improvements; draft, not release-ready.

- PASS: Gradle `:core-circuit:test :core-digital:test testDebugUnitTest`
  produced 351 tests in XML, 339 passing, zero failures/errors, 12 skipped
  (the native tests when the required host library variable was unset).
  The same 12 tests passed separately with the freshly built host JNI, so
  do not sum overlapping counts. The standalone 139 JVM tests also overlap.
- PASS: app and feature-breadboard Kotlin/Compose compilation.
- PASS: both Android ABIs rebuilt from pinned ngspice 47 source, retaining
  the existing patch. All six SPICE-related ELF files have 16 KiB LOAD
  alignment, correct machine/SONAME/dependencies and six JNI exports per ABI.
  The merged native files are present for both supported SPICE ABIs.
- PASS: merged debug manifest inspected; no INTERNET permission.
- NOT RUN: Android JNI and all connected tests; ADB reports no attached
  device, no /dev/kvm or emulator is available in this environment.
  Software-only emulator setup was not attempted; no runtime claim.
- Security: restricted typed import remains in place; no arbitrary commands,
  unsafe vendor model support, or new dependencies. Native execution is
  serialized; true interruption and hard process limits still require work.
- License: existing upstream notices and the ngspice source license retained;
  final complete distribution and corresponding-source audit remains open.
- No new Gradle modules. Changes to core-circuit, core-spice, app,
  feature-breadboard, documentation, and example circuits.
- Next: run mandatory JNI under Gradle, finish APK/lint/test packaging gates,
  then execute connectedDebugAndroidTest on actual hardware and expand
  shared project persistence, schematic and instrument integration.

Debug APK: PASS (`:app:assembleDebug`).
- Package com.logiclabs.app, version 1.1.2 (4), min SDK 26, target SDK 35.
- 31,851,717 bytes; SHA-256
  `583ab5be1df1ee9b42e0de8df847860962bf1e66cb8a60a2eb60865ba3c250ce`.
- ZIP integrity, v2 debug signing, 16 KiB zipalign PASS; native SPICE
  libraries for arm64-v8a and x86_64 and all three native notices included.
  DataStore packages its own other ABI binaries; that does not establish
  32-bit SPICE support. No INTERNET permission; VIBRATE and application's
  internal dynamic receiver permission are present.
- AGP reported it could not strip native debug symbols and kept the files
  as built; not a packaging failure. Private APK, no public release.

### Mandatory Gradle JNI and lint remediation

- PASS: `:core-spice:testDebugUnitTest --rerun` with
  LOGICLABS_HOST_JNI set to the freshly built host library directory;
  12 tests, zero failures/errors/skips. Combined with the preceding Gradle
  XML, 351 distinct tests passed across the two invocations, none untested.
- FAIL: initial complete lint invocation reported two MissingPermission
  findings in feature-instruments PanelHaptics. The app already declares
  VIBRATE; now the library manifest declares the same required permission,
  without expanding the merged app permission set. Initial build sequence
  stopped before instrumentation APK completion. Revalidation required.
- PASS: `:app:assembleDebugAndroidTest` after the permission correction;
  instrumented test source compiled and test APK packaged, ZIP and v2
  debug-signature verified. Android test APK SHA-256
  `d15efbc67b2bda7d16db7fbd1b79678d63acdc861f6d47ba66656ca8d5ecf8d6`.
  No connected test was executed.
- PASS: revalidated `:app:assembleDebug` after the manifest correction;
  merged app manifest/binary unchanged, exact previous APK hash retained.
- PASS: rerun feature-instruments lint, 0 errors and 6 warnings.
- FAIL: feature-tools lint exposed two analogous MissingPermission findings
  in Haptics; the feature-tools library now declares the existing VIBRATE
  permission. The only direct vibrator calls are in these two modules.
  Targeted tools and app lint revalidation required.
- FAIL: application lint identified two ResourceCycle diagnostics involving
  the inherited name LogicLabs.Theme.Base in base and API-27 theme resources.
  Renamed the common parent to LogicLabsBaseTheme (no dotted implicit parent),
  preserving its explicit framework parent and all window attributes.
  The API-27 attribute remains restricted to its versioned resource.

### Final local packaging and lint checkpoint

Last verified code commit: `fe1fcbe58dad2dde5ced7261a12d4da6eb2807bb`.
- PASS: targeted `:feature-tools:lintDebug :app:lintDebug :app:assembleDebug`
  completed successfully using the offline Gradle cache.
- PASS: every module's current lint report has zero errors. App has 16
  warnings, tools 7, instruments 6, breadboard 2, design system 2; other
  reports have no issues. Warnings include dependency-version suggestions,
  API attribute compatibility and Compose conventions; not clean-zero-warning.
- PASS: rebuilt debug APK after removing the potential theme cycle.
  Final SHA-256 `11e70a474268af7be6f5e93d46277bcf91bb7fd4d95e16f796995651420ae6a2`
  (31,865,785 bytes). This supersedes the earlier APK hash. ZIP, V2 debug
  signature, 16 KiB zipalign, manifest and native notices reverified. All
  ten packaged libraries are byte-identical to the earlier ELF-checked
  APK. Package name/version/min/target SDK and permissions unchanged.
- Device validation remains NOT RUN: no ADB device or hypervisor.
- Next action: run actual Android instrumented tests on arm64 or x86_64,
  followed by native lifecycle/analysis UI checks, shared project-model
  persistence and schematic/instrument integration. No public release.
- PASS: final offline Gradle regression command with mandatory host JNI
  environment, both pure module test tasks, testDebugUnitTest and
  assembleDebugAndroidTest. BUILD SUCCESSFUL, app unit tests re-executed,
  unchanged tasks up-to-date; aggregate XML still 351 tests, zero
  failures/errors/skips. Test APK remains byte-identical to the verified
  instrumentation APK hash above. No device tests run.


## 2026-12-25 — permanent agent handoff and backlog

Documentation-only continuation from remote `e6319b1393c5cc7c880cf396ee7a7241101a3b71`;
last verified production code remains `fe1fcbe58dad2dde5ced7261a12d4da6eb2807bb`.
Added AGENTS.md (autonomous workflow, Git/CI, token/computational efficiency,
acceptance and handoff), MASTER-TODO.md (stable task IDs, priorities, prerequisites,
checkboxes, acceptance criteria and historical evidence), REQUIREMENTS.md (A–T
product contract), and scripts/check-backlog.py (local document integrity check).
Linked them from README and release checklist; preserved earlier checkpoints.
PASS: `python3 scripts/check-backlog.py`: 150 task IDs (28 DONE, 62 PARTIAL,
56 TODO, 4 BLOCKED), valid dependency references and no cycles. DONE scopes
are narrow and evidence-based; T-04 remains recurring.
No production or test code changed; no new Android/native build or runtime
verification claimed. Historical 351 unique Gradle tests and 12 included host JNI
tests, lint zero errors and both APK builds retain their prior scope only.
Device remains NOT RUN (no device/emulator in the preceding validation).

Next actionable work: A-04/A-05/A-06, then A-07/M-01/M-04; independent B-04/B-06/B-07
and controller/UI improvements as dependencies permit. B-09/S-04/S-05/S-06 are
blocked on a supported Android runtime. Keep PR #1 draft, workflow_dispatch-only,
[skip ci], never dispatch Actions and preserve main. Use the master register
for completion evidence; append exact verified code/commit, tests and blockers
each session. This documentation commit is not a new verification of the APK.

## 2026-12-26 — shared model, wiring and project payload

Verified production code `5379245db35e2851335f009f42fca6ba4ec1e365` on
`feature/electronics-simulator`, from remote `f17c76f64db780c5641f74a22465b1252365d933`.
The following checklist commit is documentation only.
The Cloud Git push returned 403. The owner connector staged identical code trees
with new commit IDs. Verified code tree `aaa0b9c245903cdaa91a7e99385fa75ba96c8117`
matches local build commit `a8d286eebce42c59af75a49415e60026e59d5fcd`.

- A-04/A-05 (56d1ccf) — CircuitModel, ComponentCatalog and compiler metadata,
  SI transconductance, optional ratings, independent physical/schematic placements.
  No invented ratings or digital capabilities for generic analog parts.
- A-06 (a51fc1a) — CircuitValidation and shared compiler checks. Typed local
  subcircuits have versioned references and bounded acyclic interfaces. Libraries
  cannot reach native execution (D-07 pending).
- A-07 (f8f5255) — CircuitTopology, Ad200CircuitAdapter and compiler share wire
  continuity. Wiring snapshots include digital packages and console terminals.
  SPICE rejects unsupported terminals and ICs. No co-simulation claim.
- M-01 (5379245) — core-data dependency and CircuitProjectCodec, bounded LLCP v1
  payload separate from legacy storage. See project format, component library,
  architecture and the five new/extended test files in the commits above.

### Local verification

Linux x86_64, Temurin 17.0.21.1, Gradle 8.14, Kotlin 2.0.21, SDK 35,
build-tools 34/35 and NDK 27.2.12479018. Wrapper distribution connection
failed, then Android SDK was absent. Recovered with verified Gradle distribution,
SDK/NDK archives and environment HTTPS proxy. Initial standalone JUnit discovery
found zero tests due to missing jar on PATH (discarded). Explicit JDK jar tool
and Kotlin/JUnit fallback passed 40 then 44 tests, superseded by Gradle.

```sh
export JAVA_HOME=/tmp/ll/jdk ANDROID_HOME=/tmp/ll/sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
bash core-spice/scripts/build-ngspice.sh host
export LOGICLABS_HOST_JNI="$PWD/core-spice/.native-build/host-jni"
bash core-spice/scripts/build-ngspice.sh android
/tmp/ll/gradle-8.14/bin/gradle --no-daemon --max-workers=3 -Dhttps.proxyHost=proxy -Dhttps.proxyPort=8080 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts :core-circuit:test :core-bridge:testDebugUnitTest :core-spice:testDebugUnitTest
/tmp/ll/gradle-8.14/bin/gradle --no-daemon --max-workers=3 -Dhttps.proxyHost=proxy -Dhttps.proxyPort=8080 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts :core-circuit:test :core-digital:test testDebugUnitTest :app:assembleDebug lintDebug :app:assembleDebugAndroidTest
python3 scripts/check-backlog.py
```

- PASS pinned ngspice 47 SHA-256, host JNI and both Android ABIs.
  PASS integrated Gradle build (297 executed, 160 up-to-date). JUnit XML:
  369 distinct tests, 0 failures/errors/skips including 12 mandatory JNI.
  Final build reused unchanged focused circuit/bridge/JNI test outputs.
  Analytical checks include divider 5 V ±1e-8 V, RC at τ ±0.015 V,
  RL at τ ±0.0002 A, AC cutoff magnitude ±0.002. Lint XML across 9 reports:
  0 errors, 62 warnings (45 app), 11 informational. No findings in changed files.
- PASS both APKs: `unzip -tq`, `apksigner verify --verbose` (v2 debug),
  `zipalign -c -P 16 4`, `aapt dump badging` (com.logiclabs.app 1.1.2/4,
  min 26, target 35, no INTERNET). AGP packaged unstripped libraries.
  Compared three packaged license/author assets with source via `cmp`.
  `readelf -h -lW -d --dyn-syms` on extracted SPICE libraries confirmed six
  ELF files, expected machines, SONAME/NEEDED closure, 0x4000 LOAD alignment
  and six JNI exports per bridge. No new vendor assets, production signing
  or release. Distribution review and isolation remain open.
- SHA-256 debug `a3aa44dac1cb3769cbe33fb0c116368d347e07881dea09c96719ac5e1e3311a6`,
  instrumentation `787f99a78b856772d7a190da49445945b285d7e28961d693670eddee55b85ec5`.
- NOT RUN connected tests. Initial sandbox ADB listener denied, then
  `adb devices` succeeded with no attached devices. Resume B-09/S-04–06
  on a supported runtime. PASS backlog structure (150 tasks, 33 DONE).
- T-04 preflight: draft PR #1 open, main `78b6bca1512002d58c6d95278a18617ddbb05c30`
  without workflows, feature dispatch-only, four historical runs. No dispatch.
  Next M-04: preserve legacy digital, switch, wire and console state before
  migrating fixtures. Do not persist a lossy SPICE projection. Independent
  B-04/B-06/B-07 and C-03/C-05 remain open.

## 2026-12-26 — legacy migration and native lifecycle

From feature head `b4771eb39db7af185a23c381c2b0b8a2c1b7f0d7`. Last verified
code `b31686d53291373753b6057ba342e91f2c59d067` (tree
`739f85125bc54047536ae5496ee4b97b8bfcc8a9`, identical to local `e13e42d`).
GitHub owner connector commits were checked by tree ID against the tested
checkout. The next checklist commit contains documentation only.

- M-04 PASS (`c24c648`). CircuitModel, validation, topology and compiler
  guard, CircuitProjectCodec, CircuitShareBytecode, ProjectsRepository and
  LegacyProjectMigration. JSON, raw LLCB and LOGIC v1–3 fixtures pass through
  the shared schema. Missing share IDs are assigned by record position.
  Lossy reverse conversion fails before saving. Default editor saves unchanged.
- B-04/B-06 PASS on host. NgSpiceEngine, spice_jni.cpp and pinned source
  patch implement serialized reset/close, interrupt at solver pause checks
  and worker join before copying or cleanup. NgSpiceEngineTest includes
  30 invalid-load/reset cycles, three close/reinitialize cycles, ten live
  long-deck cancellations followed by recovery, and coroutine cancellation.
  Recovery divider 5 V ±1e-8 V. No partial vector returned as success.
- B-07 PARTIAL. Bounded input, copy and callback tests include oversized
  decks/vector sets, delayed polling with a five-point cap (sixth point trips
  the guard), a 2 ms test deadline and two million copied doubles. No hard
  process memory or wall-clock guarantee during stalled native calls.
  Next B-07: bound the entire solver and verify non-returning calls and
  allocation failures in a disposable process before unsafe workloads.
  P-08 still needs device stress. B-05/C-03/C-05 can progress independently.

### Reproduction and evidence

Linux x86_64, Temurin 17.0.21.1, Gradle 8.14, Kotlin 2.0.21, SDK 35,
build-tools 34/35 and NDK r27c. Local commands from repo root:

```sh
export JAVA_HOME=/tmp/ll/jdk ANDROID_HOME=/tmp/ll/sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
export LOGICLABS_HOST_JNI="$PWD/core-spice/.native-build/host-jni"
/tmp/ll/gradle-8.14/bin/gradle --offline --no-daemon --max-workers=3 :core-circuit:test :core-data:testDebugUnitTest :core-bridge:testDebugUnitTest
bash core-spice/scripts/build-ngspice.sh host
JOBS=3 bash core-spice/scripts/build-ngspice.sh android
/tmp/ll/gradle-8.14/bin/gradle --offline --no-daemon --max-workers=3 :core-spice:testDebugUnitTest --rerun-tasks
/tmp/ll/gradle-8.14/bin/gradle --offline --no-daemon --max-workers=3 :core-circuit:test :core-digital:test testDebugUnitTest :app:assembleDebug lintDebug :app:assembleDebugAndroidTest
"$JAVA_HOME/bin/java" -Xcheck:jni -Dlogiclabs.requireNative=true -Djava.library.path="$LOGICLABS_HOST_JNI" -cp "core-circuit/build/classes/kotlin/main:core-spice/build/tmp/kotlin-classes/debug:core-spice/build/tmp/kotlin-classes/debugUnitTest:/tmp/ll/jars/*" org.junit.runner.JUnitCore com.logiclabs.core.spice.NgSpiceEngineTest{,,,,}
python3 scripts/check-backlog.py
```

- Initial patch context and changed build-cache hash required fresh source
  directories. Final checksum-verified ngspice 47 builds PASS on host and
  both Android ABIs. Patch SHA-256 `086b39826c73c5fac84418d5536d40e3cfb2bca167021b17323c9c402b298a5b`.
- Initial stress suite FAIL (1/17). ngspice warned and ignored an incomplete
  resistor. JNI now treats ignored instance lines as errors. Checked JVM also
  detected SIGILL replacement in evaluate.c. Embedded build now leaves it alone.
  Final focused tests PASS (132 migration-related suite tests, 18 mandatory
  native). Checked JVM PASS 90 executions in one process with no warnings.
  Additional JNI-only GCC address/undefined sanitizer run PASS 18, leak
  detection disabled. No full heap-leak or race-detector claim.
- Integrated offline Gradle PASS (120 executed, 337 up-to-date including
  unchanged focused tests). Inspected JUnit XML: 379 distinct tests, zero
  errors/failures/skips. Nine lint XML reports, 0 errors, 62 warnings, 11
  informational, none in changed files. PASS backlog structure 150 tasks,
  36 DONE. No distribution or production signing.
- Both debug APKs PASS `unzip -tq`, `apksigner verify --verbose` v2,
  `zipalign -c -P 16 4`, `aapt dump badging` (app com.logiclabs.app
  1.1.2/4, min 26 target 35, no INTERNET). AGP packaged unstripped SPICE
  binaries. Checked six packaged SPICE ELF files with `readelf -h -lW -d
  --dyn-syms` for machines, LOAD 0x4000, SONAME/NEEDED and eight JNI exports
  per bridge. Three packaged notices match generated assets via `cmp`.
  Debug SHA-256 `6497bc032609b59864b84cc0cd79ea795fb0ad305c48602d5edca024d5ed559a`,
  test SHA-256 `eb462d89a62e1c743ab871af0e2369857e30ac5ead718691b5c6a7e073ee9ad9`.
- NOT RUN connected tests. `adb devices` returned no devices. Resume
  B-09/S-04–06 with arm64-v8a or x86_64 runtime. T-04 preflight confirmed
  open draft #1, main `78b6bca` without workflows, feature dispatch-only
  and four historical runs. No workflow dispatched.

## 2026-12-26 — B-07 and B-08 process containment

Verified code `26300b918c7e87318d2ae9c8bf52dae98367d13c`, tree
`683678b298a4d44d4f1da9542bbf2adca48a5e4d` identical to local `ca23467`,
from remote `f170409d5577b5f23617d67922f32773eab50bf3`. Checklist commit
is documentation only. See [isolation ADR](adr-spice-isolation.md).

AppContainer now uses IsolatedSpiceEngine and spice_worker.cpp for every app
analysis. Updated build-ngspice.sh, app packaging, NgSpiceDeviceSmokeTest,
IsolatedSpiceEngineTest, architecture and native docs. Only compiler output
is submitted. Worker shares the app UID. The process boundary protects the
editor from solver stalls, allocation failure and crashes, without granting
permission to execute raw imported decks. JNI remains a separate test path.

### Local evidence

Linux x86_64, JDK 17, Gradle 8.14, SDK 35, NDK r27c, verified ngspice 47
archive and existing patch. Reused the pinned local toolchain and source.

```sh
export JAVA_HOME=/tmp/ll/jdk ANDROID_HOME=/tmp/ll/sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
export LOGICLABS_HOST_JNI="$PWD/core-spice/.native-build/host-jni"
bash core-spice/scripts/build-ngspice.sh host
bash core-spice/scripts/build-ngspice.sh android
/tmp/ll/gradle-8.14/bin/gradle --offline --no-daemon --max-workers=3 :core-spice:testDebugUnitTest
/tmp/ll/gradle-8.14/bin/gradle --offline --no-daemon --max-workers=3 :core-circuit:test :core-digital:test testDebugUnitTest :app:assembleDebug lintDebug :app:assembleDebugAndroidTest
python3 scripts/check-backlog.py
```

- Initial focused test discovery failed five worker preconditions because
  Gradle prepended native search directories. Fixed lookup using
  LOGICLABS_HOST_JNI. Focused rerun passed. Relinked workers with the same
  script compiler commands after adding directive checks. Integrated run
  PASS 57 tasks executed, 400 up-to-date. Inspected JUnit XML: 385 distinct,
  0 failures/errors/skips including 18 mandatory JNI and six worker tests.
  Lint XML: 9 reports, 62 warnings, 11 informational, 0 errors.
- PASS divider 5 V and −5 mA ±1e-8, sweep endpoint 5 V ±1e-8,
  complex AC gain 0.5 + 0j ±1e-8, RC at τ ±0.015 V. Repeated 150 ms
  watchdog kills, 512 MiB allocation rejected, abort, cancellation,
  excess points and control directive rejection with subsequent recovery.
  Independently launched host worker-1 without the Kotlin watchdog.
  Python resource.prlimit confirmed soft/hard AS 268435456 bytes, CPU
  30 s. SIGALRM terminated the stalled child after 30.004 s.
- Both debug APKs PASS unzip -tq, apksigner verify --verbose (v2),
  zipalign -c -P 16 4, aapt dump badging and xmltree (app 1.1.2/4,
  min 26 target 35, extraction enabled, no INTERNET). readelf confirmed
  both PIE workers, linker64, origin RUNPATH, expected native dependencies,
  eight JNI exports per bridge and 16 KiB LOAD alignment for all eight
  SPICE-related ELF files. Three packaged notices matched assets via cmp.
  Debug SHA-256 `c0f986af2142c5d7852f6451ad47183a6be10f876a0f939b5f9936ee92b6c86f`,
  test SHA-256 `5292bea2909978e4df75b2882f165e3a83f0609e006683a0258164d487485d13`.
  No production signing, release or change in model licenses.
- PASS backlog structure 150 tasks, 38 DONE. T-04 preflight confirmed
  draft PR #1, main 78b6bca with no workflows, feature dispatch-only,
  four historical runs. No dispatch. NOT RUN Android runtime (adb devices
  empty). Resume B-09/P-08/S-04–06 on a supported device, including
  executable extraction, allocator headroom and fault recovery. Next
  independent work B-05 diagnostics and C-03 routing.

## 2026-12-26 — B-05 worker diagnostics and progress (E8)

Verified code `130ffaa4735d96e0d2a827a6579c71c52298e2cc` from `9f688f6`,
tree `2265c60c1763086c4901e28a2802440dbe313bae` identical to local
`a48623c`. Checklist commit is documentation only. Updated spice_worker.cpp,
IsolatedSpiceEngine, build-ngspice.sh, SpiceAnalysisDialog, worker and
presentation tests, isolation ADR and native build notes. The UI shows
elapsed time and distinct failure remedies. Classification depends on known
ngspice 47 diagnostics. Unknown failures remain generic. No raw messages,
new permissions, production signing, license changes or release.

- Same Linux environment and exports as E7. Reused verified ngspice and JNI.
  Relinked workers with the host and both Android compiler commands from
  build-ngspice.sh (fault IDs 0–6 host only). Gradle native service initially
  unavailable in sandbox. Retried with existing cache. Focused offline
  `:core-spice:testDebugUnitTest :feature-breadboard:testDebugUnitTest`
  found the 1e-8 s transient hit allocation before sample limits. Changed
  fixture to 1e-3 s with five-point cap. Integrated rerun PASS using
  `/tmp/ll/gradle-8.14/bin/gradle --offline --no-daemon --max-workers=3 :core-circuit:test :core-digital:test testDebugUnitTest :app:assembleDebug lintDebug :app:assembleDebugAndroidTest`.
  58 executed, 399 up-to-date. XML 388 distinct, 18 JNI, seven worker,
  zero failures/errors/skips. Nine lint reports, 62 warnings, 11 info, no errors.
- PASS real conflicting sources vs bad resistor, controlled exit fixture,
  time, allocation and sample limits, recovery at 5 V and −5 mA ±1e-8,
  AC gain and DC endpoint ±1e-8, RC at τ ±0.015 V. UI formatting tested on JVM.
- PASS both APKs unzip, apksigner v2, zipalign -P 16, aapt manifest,
  packaged notices and readelf checks as E7. Debug SHA-256
  `270a654c7ce59d6fc0bdda32b4a51ff415afc10dbf10351ba6ab68bf9620d031`,
  test APK unchanged from E7. Android runtime NOT RUN (adb devices empty).
  Resume B-09/P-08/S-04–06 on device. Next C-03/C-04. Backlog check
  PASS 39/150 DONE. T-04 preflight draft #1, main unchanged, feature
  dispatch-only, four historical runs. No workflow dispatched.


## 2026-12-26 — C-03 routing checkpoint

Based on remote `f30b4cf5416d97fe50371a641e5fefda67169cd3`. The previous
local C-03 commit was absent from this fresh checkout's reflog and unreachable
objects. Added explicit registered-engine selection to SimulationController;
ambiguous selection and unsupported/unavailable selected engines fail without
fallback. Added focused routing tests. Educational/digital adapters and lifecycle
integration remain missing; C-03 remains partial.

- BLOCKED: `source scripts/cloud-env.sh && bash scripts/test-jvm.sh
  :core-circuit:test --tests '*SimulationControllerTest'`: JDK 17/javac absent,
  default Gradle cache unwritable. Diagnosed retry with writable workspace cache
  and installed Java 21 also failed preflight: runtime has no javac and is not
  JDK 17. Non-root environment has no sudo; prior `/tmp/ll` cache is absent.
  No tests or compilation ran for this change. Android, native, APK and device
  checks NOT RUN; security/license/release state unchanged.
- Next: provision project-supported JDK 17 and Gradle dependencies, run the
  focused test above and inspect JUnit XML; fix any failures before extending
  C-03 to educational/digital engines and lifecycle.

## 2026-12-26 — rootless JVM recovery

Based on `7c48b2d`. Rootless setup now reuses a complete JDK 17 or installs
Temurin 17.0.12+7 into an agent-writable tools directory after checking the
pinned SHA-256 against the official Adoptium API and release checksum.
Cloud shell initialization repairs invalid JDK/cache settings. No privileged
commands, production signing, license or release changes.

- PASS as uid 1000: recovery from absent JDK with invalid JAVA_HOME and
  unwritable GRADLE_USER_HOME; archive checksum, `java -version`,
  `javac -version`, and `bash scripts/preflight.sh jvm`. Repeated
  `bash scripts/setup-cloud.sh jvm` reused the installation without download.
- C-03 remains PARTIAL. Initial focused JVM test could not download Gradle:
  the Java process did not inherit the HTTP proxy; no test ran in that attempt.
  Android/native/APK/device validation not run. Next: focused C-03 test using
  the environment proxy and trusted system CA, then engine integration.

## 2026-12-26 — C-03 focused verification

Code `5ed14b0` (routing inherited from `3bd674b`): PASS isolated JVM
`bash scripts/test-jvm.sh :core-circuit:test --tests '*SimulationControllerTest'`
(5 tests, 0 failures/errors/skips), and `bash scripts/test-jvm.sh
:core-digital:test --tests '*SimulationActorTest'` (2 tests, 0
failures/errors/skips). Both used JDK 17.0.12, `/workspace/.gradle`, JVM
proxy settings and the system Java CA store. These cover registered-engine
routing and digital actor lifecycle, not end-to-end engine integration or the
old Android bench. Educational/digital common-engine adapters remain missing;
C-03 stays PARTIAL. Android/native/APK/device tests NOT RUN. Backlog structural
check PASS 150 tasks. Next: implement explicit adapters and lifecycle with
focused tests; integrate with the existing bench without approximation.

The push of `5ed14b0` to feature/electronics-simulator was rejected HTTP 403;
remote remains `7c48b2d` as last checked. No retry; access could not be verified.

## 2026-12-27 — C-03 controller lifecycle increment

Based on feature HEAD `f5cf539cf9f0af9a528f27d19f6eab60d27079e4`.
Controller close now prevents new analyses, waits for cancellation cleanup even
if its caller is cancelled, clears status and leaves shared engines caller-owned.
C-03 remains PARTIAL: educational/digital adapters and owner integration are
not implemented; no change to the existing digital bench.

- PASS focused `bash scripts/test-jvm.sh :core-circuit:test --tests
  '*SimulationControllerTest'`: 6 tests, 0 failures/errors/skips, JDK 17.0.12.
  Initial preflight lacked JDK; repository rootless setup recovered it. Initial
  Gradle download lacked JVM proxy; retry used proxy and system Java trust store.
- Android/native/APK/device tests NOT RUN; SDK 35 absent. Security, license and
  release gates unchanged. GitHub push dry-run rejected HTTP 403 for
  harounminhasindonesian-collab; access verification service failed. No remote
  update or Actions run initiated. Next: C-03 adapters and lifecycle integration,
  with focused tests and old-bench verification; restore GitHub write access.

## 2026-12-27 — C-03 analysis owner disposal

Based on feature HEAD `31f3716b006afb70b4ac9706879861dce5f9d2ff`.
The analysis dialog now requests controller cancellation immediately on disposal
and awaits cleanup in a separate coroutine; new starts are rejected immediately.
C-03 remains PARTIAL: educational and digital common-engine adapters, lossless
mapping and broader owner integration are not implemented. The digital bench is
unchanged.

- PASS `source scripts/cloud-env.sh && bash scripts/test-jvm.sh :core-circuit:test
  --tests '*SimulationControllerTest'` with JVM proxy and system trust store:
  7 tests, 0 failures/errors/skips (JUnit XML). Initial attempt could not resolve
  Gradle without JVM proxy; the diagnosed retry passed. Backlog structural check
  PASS 150 tasks.
- Android dialog compilation and device lifecycle tests NOT RUN (SDK 35 absent);
  native/APK/device/security/license/release gates unchanged. Last verified code
  is this local increment; prior verification applies only to its original revision.
  Remote feature HEAD remains `31f3716`; earlier push was denied HTTP 403 and
  access verification failed. Next: implement explicit educational/digital
  adapters with lossless model mapping, focused routing tests, and verify dialog
  lifecycle on Android when the SDK/runtime is available.


## 2026-12-27 — C-03 adapter development increment

- Base 28055a9; local development only. Added checked AD-200 mapping to fresh,
  unstepped boards and explicit educational transient and digital step engines.
  The educational adapter requires fixed steps and uncharged initial conditions,
  labels its approximation and omits unavailable voltages with diagnostics.
  Digital steps carry explicit level codes and no physical time; running clocks
  and analog components are rejected. No implicit engine substitution.
- Focused JVM build: `scripts/test-jvm.sh :jvm-data:test --tests
  '*Ad200SimulationMappingTest' --tests '*EducationalSimulationEngineTest'
  --tests '*DigitalSimulationEngineTest' :core-circuit:test --tests
  '*SimulationControllerTest'` with environment proxy and system Java CA:
  PASS, 16 tests, 0 failures/skips (9 adapter/mapping, 7 controller). Initial
  fixture used a console socket for a passive and failed; corrected fixture passed.
  JVM-only build uses canonical sources with dedicated module scripts. JDK was
  provisioned by checksum-verified setup; Android SDK absent. Android compilation,
  native/APK/device/security/license integration gates NOT RUN; earlier results
  are not new evidence. No Actions or remote branch update initiated.
- C-03 remains PARTIAL: integrate engine ownership and UI selection, add broader
  digital and transient reference cases and run Android/integration gates. Next:
  integrate adapters without changing the existing live digital bench.

## 2026-12-27 — Controller invalidation increment

- Based on remote feature checkpoint `93cf61c18242a5439e51ab87a4510a37abf706d0`.
  C-05 remains PARTIAL: invalidation now clears status before waiting for
  cleanup and prevents the invalidated job from publishing afterward. New starts
  remain blocked until cleanup completes. Editor-driven invalidation and debounce
  are not implemented. C-03 engine ownership/UI selection and C-04 remain open.
- PASS focused JVM `source scripts/cloud-env.sh && bash scripts/test-jvm.sh
  :core-circuit:test --tests '*SimulationControllerTest'`: 8 tests, zero
  failures/errors/skips (JUnit XML), JDK 17.0.12. Fresh environment required
  checksum-verified JDK setup and Gradle download through the configured proxy.
  Initial direct Gradle download failed DNS; proxy retry passed.
- Android compilation and runtime NOT RUN; native, APK, device, security, license
  and release gates unchanged. Resume C-03 ownership/selection while preserving
  the live bench, then C-04 and remaining C-05 editor integration. No GitHub
  update or Actions run initiated in this session.

## 2026-12-27 — C-03 explicit snapshot engine ownership

- Based on `a484365820cf24e1266873a89f20ab9cf505ce55`. The app owns
  educational and digital adapters; the component panel offers explicit snapshot
  analyses through separate controllers. Each copies the current project into a
  fresh unstepped board, labels approximation and digital time limits, and closes
  the controller on disposal. The live digital bench remains separate. Generic
  engine failures no longer incorrectly identify every solver as native.
- PASS Android SDK preflight using `/workspace/android-sdk`; PASS targeted offline
  Gradle `:feature-breadboard:compileDebugKotlin :app:compileDebugKotlin
  :feature-breadboard:testDebugUnitTest --tests '*AnalysisStatusTest'` with
  writable `ANDROID_USER_HOME`: two UI status unit tests, zero failures/skips.
  First compile attempt failed because the default Android settings directory was
  read-only; the configured retry passed. These checks do not establish device
  behavior or integration/release readiness.
- PASS focused JVM Gradle `-p jvm-build :jvm-data:test --tests '*DigitalSimulationEngineTest' --tests '*EducationalSimulationEngineTest' :core-circuit:test --tests '*SimulationControllerTest'`: 15 tests, zero failures/errors/skips (JUnit XML). Offline attempt lacked cached Gson; proxy and system trust store retry passed.
- C-03 and C-04 remain PARTIAL. C-05 editor invalidation and debounce remain
  unimplemented. Android runtime, full regression, native/APK, security, license
  and release gates NOT RUN. The previously documented remote push denial remains;
  no push or Actions run was attempted. Next: validate snapshot UI/lifecycle on a
  device and integrate editor-driven result invalidation/debounce.

## 2026-12-27 — M-05 project metadata increment

- Based on `a484365820cf24e1266873a89f20ab9cf505ce55`. Added an in-memory
  versioned LLPR envelope containing bounded UTF-8 title and description plus a
  validated LLCP circuit. Legacy and LLCP formats remain unchanged. M-05 remains
  PARTIAL: editor/file integration, analysis/instrument settings and local model
  contents/provenance remain open. No simulation controller or engine changes.
- Focused JVM validation PASS: `/workspace/toolchains/gradle-8.14/bin/gradle -p
  jvm-build --console=plain --max-workers=2 :jvm-data:test --tests
  '*SharedProjectCodecTest' --tests '*CircuitProjectCodecTest'`, JDK 17.0.12,
  proxy and system trust store; 6 tests, zero failures/errors/skips (JUnit XML).
  Offline attempt failed because Gson 2.8.9 was not cached; proxy retry passed.
  Kotlin daemon startup reported a transient error before successful compilation.
  Backlog structural check PASS (150 tasks).
  Android/native/APK/device/security/license/release gates NOT RUN. Next: finish
  focused tests and implement remaining M-05 fields and integration.


## 2026-12-27 — C-05 synchronous invalidation increment

- Integrated remote checkpoint `42b53cc015eefe35ff8476d941a3de4cef482faf`
  with the earlier local metadata commit, preserving both histories. Snapshot
  count/step changes now synchronously invalidate controller results and request
  cancellation; cleanup remains serialized. Controller stop reads the active job
  under the same lock as start. C-05 remains PARTIAL: automatic topology, project
  and instrument invalidation and debounce remain open; C-03 and C-04 remain
  PARTIAL. No device or full integration validation claimed.
- PASS focused JVM: `/workspace/toolchains/gradle-8.14/bin/gradle -p jvm-build
  --offline --console=plain --max-workers=2 :core-circuit:test --tests
  '*SimulationControllerTest'`: 9 tests, zero failures/errors/skips (JUnit XML).
  Android compilation NOT COMPLETED: stopped during Gradle configuration after
  the Android metrics directory warning. Native/APK/device/security/license/release gates
  NOT RUN. Next: connect editor mutations and debounce, then complete typed status
  and lifecycle coverage. Prior GitHub push denied HTTP 403; no retry attempted.


## 2026-12-27 — C-04 error recovery increment

- Based on local `d4a371c`, remote feature `42b53cc`. Nonpositive digital
  steps now report invalid input and counts above 1000 report a resource limit.
  Controller catches linkage failures as engine errors, permitting reset and
  subsequent requests. C-04 remains PARTIAL; native-specific classification
  and comprehensive cross-engine/UI status and lifecycle coverage remain open.
- PASS focused offline JDK 17 Gradle `-p jvm-build :jvm-data:test --tests
  '*DigitalSimulationEngineTest'`: 6 tests; `:core-circuit:test --tests
  '*SimulationControllerTest'`: 10 tests. JUnit XML shows zero failures/errors/
  skips. Backlog structural check PASS. Android compile is being rerun for the
  preceding C-05 UI change; device, native, full regression, APK and release
  gates NOT RUN. Prior push denial remains; no retry attempted.


## 2026-12-27 — C-03 stop cleanup increment

- Controller stop now waits for captured engine cleanup even when its caller is
  cancelled, preventing a caller from treating cleanup as complete prematurely.
  C-03 remains PARTIAL: broader ownership and Android runtime validation remain.
- PASS focused offline JDK 17 Gradle `-p jvm-build :core-circuit:test --tests
  '*SimulationControllerTest'`: 11 tests, zero failures/errors/skips (JUnit XML).
  No device, native, full regression, APK or release validation.


## 2026-12-27 — C-05 cleanup and compilation checkpoint

- Invalidation now waits for engine cleanup despite cancellation of the caller;
  the result is cleared immediately and new work remains blocked until cleanup.
  Automatic topology/project/instrument invalidation and debounce remain open;
  C-05 remains PARTIAL. C-03 and C-04 also remain PARTIAL.
- PASS focused offline JDK 17 Gradle `-p jvm-build :core-circuit:test --tests
  '*SimulationControllerTest'`: 12 tests, zero failures/errors/skips (JUnit XML).
  PASS targeted Android `:feature-breadboard:compileDebugKotlin` on the preceding
  C-05 snapshot-setting UI increment: 36 tasks, 7 executed. First preflight used
  a nonexistent default SDK; the corrected `/workspace/android-sdk` preflight
  passed. The first compilation attempt failed Android location initialization
  with `ANDROID_PREFS_ROOT`; removing that override succeeded. Device, native,
  full integration, APK and release validation NOT RUN.


## 2026-12-29 — C-04 native terminal classification increment

- Based on `72745d57430bcff9c03b0b1bb5afdc2b72255947`. JNI status 2
  includes general native errors, not only convergence: classify recognized
  convergence diagnostics separately, and report cancellation and unexpected
  states accurately. C-04 remains PARTIAL; comprehensive engine/UI coverage
  remains open. C-03 and C-05 remain PARTIAL.
- PASS focused Android Gradle `:core-spice:testDebugUnitTest --tests
  '*NativeStatusClassificationTest' :core-spice:compileDebugKotlin` using installed
  Gradle 8.14 and JDK 17, offline: 2 tests, no failures or skips. Initial wrapper
  attempt failed to resolve services.gradle.org; installed distribution succeeded.
  Device, native execution, full regression, APK and release gates NOT RUN.
  Next: C-05 editor integration and targeted debounce, then remaining C-03/C-04.


## 2026-12-29 — C-04 direct engine capability increment

- Based on `b13fbaf801acc9d74c46392922aad7863cb8051d`. Both ngspice
  implementations return NOT_SUPPORTED for unsupported requests even when called
  directly with an unavailable solver; no fallback is performed. C-04 remains
  PARTIAL; broader UI and engine coverage remains open. C-03 and C-05 remain
  PARTIAL, with editor integration and debounce still needed.
- PASS focused offline Gradle `:core-spice:testDebugUnitTest --tests
  '*NativeStatusClassificationTest' :core-spice:compileDebugKotlin`: 3 tests,
  zero failures/skips. Device, native execution, full regression, APK and release
  gates NOT RUN. Next: C-05 editor integration and targeted debounce.

## 2026-12-29 — M-05 local model envelope increment

- Based on `c6e34bea3e4fefc46fa4634837d99af6645795a7`. LLPR v2 stores bounded
  local model text, ID/version and source metadata; v1 remains readable and is
  emitted without models. Text is untrusted and not validated for simulation.
  M-05 remains PARTIAL: editor/file adoption, analysis/instrument settings,
  model validation/use and full acceptance remain open.
- PASS JDK 17 targeted Gradle `-p jvm-build :jvm-data:test --tests
  '*SharedProjectCodecTest'`: 4 tests, 0 failures/errors/skips; production and
  test Kotlin compiled. Offline attempt lacked cached Gson metadata; online proxy
  retry passed. Backlog structural check PASS (150 tasks). Full regression,
  Android/native/APK/device/security/license/release validation NOT RUN.
  Next: persist analysis/instrument settings and integrate project file flow.

## 2026-12-29 — C-05 editor-driven snapshot invalidation

- Based on `c6e34bea3e4fefc46fa4634837d99af6645795a7`. Snapshot and
  board SPICE dialogs associate results with the editor project revision and
  console inputs. On a changed key they hide stale results, cancel preparation
  and analysis, and retain serialized controller cleanup. Clock output ticks do
  not change the key; independent imported netlists are not cancelled by board
  edits. C-05 remains PARTIAL: probe/instrument and any mutations not publishing
  the editor/render revision need integration, as does targeted automatic rerun
  debounce. These dialogs still run only on explicit request. C-03/C-04 remain
  PARTIAL.
- PASS offline JDK 17 Android Gradle `:feature-breadboard:testDebugUnitTest
  --tests '*BoardAnalysisInvalidationTest' :feature-breadboard:compileDebugKotlin`:
  3 tests, zero failures/skips. Prior focused `:core-circuit:test --tests
  '*SimulationControllerTest'`: 12 tests, zero failures/skips; compile and UI
  status tests also passed. Device/UI runtime, native execution, full regression,
  APK, security, license and release gates NOT RUN. Next: instrument and owner
  integration and targeted debounce, retaining race and cleanup guarantees.


## 2026-12-29 — C-04 routing diagnostics increment

- Integrated concurrent remote `c185aafe709bcc1a12583371c1507f3ba2cc99fe`
  without changing its persistence work. Controller capability and availability
  getter failures now produce ENGINE_ERROR, preserve cancellation propagation and
  allow later retry. C-04 remains PARTIAL; broader UI/engine coverage is open.
- PASS offline root Gradle `:core-circuit:test --tests
  '*SimulationControllerTest'`: 13 tests, zero failures/skips. The isolated
  `jvm-build` offline attempt could not resolve uncached Gson 2.8.9; root cached
  configuration passed. No device, native, full regression, APK, security,
  license or release validation. Next: C-05 instrument integration and targeted
  debounce, followed by remaining C-03/C-04.

## 2026-12-29 — M-05 analysis and scope settings

- Based on `3d4533cb1e25a81d3beae390413142880b6377ab`. LLPR v3 stores
  typed OP/digital/transient/AC/DC settings and AD-200 oscilloscope controls,
  with bounded sockets and validated values; v1/v2 remain readable. M-05 remains
  PARTIAL: editor adoption, other instruments and local model validation/use.
- PASS JDK 17 offline Gradle `-p jvm-build :jvm-data:test --tests
  '*SharedProjectCodecTest'`: 6 tests, zero failures/errors/skips; changed
  production and test Kotlin compiled. Full regression, Android/native/APK,
  device, security, license and release validation NOT RUN. Next: safe model
  validation and lossless file/editor integration.

## 2026-12-29 — C-05 scope acquisition invalidation

- Based on `3d4533cb1e25a81d3beae390413142880b6377ab`. Probe changes
  clear only affected scope channels, interval changes clear both, frequency
  resets on acquisition change, and traces/frequency ignore unwritten samples.
  C-05 remains PARTIAL: editor/project invalidation of scope buffers, other
  instruments, automatic rerun debounce and device/UI testing remain open.
- PASS offline `:feature-tools:testDebugUnitTest --tests '*ScopeAcquisitionTest'
  :feature-tools:compileDebugKotlin`: 1 test, zero failures/skips. Device, full
  regression, native, APK and release gates NOT RUN. Next: targeted debounce and
  remaining instrument/editor integration.

## 2026-12-29 — H-03/M-05 restricted model validation

- Based on `b9c599345299f2ba9a8f99dc6344925dad33001a`. Added explicit
  restricted single-line model validation and imported-name collision checking;
  legacy local model text remains readable and is never executed by this path.
  H-03/M-05 remain PARTIAL: compiler/editor integration, built-in name collisions,
  broader dialects and real-engine electrical verification are open.
- PASS JDK 17 offline Gradle `-p jvm-build :core-circuit:test --tests
  '*RestrictedSpiceModelTest' :jvm-data:test --tests '*SharedProjectCodecTest'`:
  2 and 7 tests respectively, zero failures/errors/skips; changed Kotlin compiled.
  Full regression, native/APK/device/security/license/release gates NOT RUN.
  Next: safe model/compiler integration and lossless editor/file adoption.

## 2026-12-29 — M-05 legacy repository envelope bridge

- Based on `869a200c7ed19470c2985f6efad53b66a335c336`. Repository methods
  export saved legacy boards as LLPR and import only losslessly representable
  envelopes as fresh projects; conversion completes before the save. M-05 stays
  PARTIAL: file-picker/editor UI and saving settings/models in the editor remain
  open; unsupported envelope data is explicitly rejected, not discarded.
- PASS offline JDK 17 Gradle `-p jvm-build :jvm-data:test --tests
  '*SharedProjectCodecTest'`: 8 tests, zero failures/errors/skips. PASS offline
  root `:core-data:compileDebugKotlin` with Android SDK 35; Kotlin daemon startup
  reported a transient error before successful compilation. Backlog check PASS.
  Full regression, native/APK/device/security/license/release gates NOT RUN.
  Next: integrate a lossless editor/file flow for settings and local models.

## 2026-12-29 — M-05 project file picker

- Based on `f8f1e4db7fe181b61f77b9e9310929911ef50ca1`. The project list
  exports saved legacy boards as LLPR and imports LLPR or JSON through the system
  picker, with bounded binary reads and validation before saving. Unsupported
  envelope-only fields are rejected by the existing lossless bridge. M-05 stays
  PARTIAL: editing/restoring settings and local models remain unimplemented.
- PASS offline JDK 17 `-p jvm-build :jvm-data:test --tests '*ProjectFileIOTest'
  --tests '*SharedProjectCodecTest'`: 3 and 8 tests, zero failures/errors/skips.
  PASS offline `:app:compileDebugKotlin` using SDK 35. Backlog check PASS.
  Device/picker behavior, full regression, native/APK/security/license/release
  gates NOT RUN. Next: settings/model editor adoption and H-03 compiler binding.

## 2026-12-29 — C-05 debounced snapshot reruns

- Based on `f8f1e4db7fe181b61f77b9e9310929911ef50ca1`. Educational and
  digital snapshot dialogs support opt-in 300 ms coalesced reruns after input
  changes; cancellation invalidates immediately and the controller joins cleanup
  before a subsequent start. Manual runs cancel pending automatic work. C-05
  remains PARTIAL: other engines/instruments, editor integration and device/UI
  tests remain open. C-03 and C-04 remain PARTIAL.
- PASS offline `:feature-breadboard:testDebugUnitTest --tests
  '*SnapshotDebouncerTest' :feature-breadboard:compileDebugKotlin`: 1 test, zero
  failures/skips. First test attempt failed on a fixed 100 ms timing assumption;
  a bounded completion wait replaced it and the retry passed. Native, device,
  full integration, APK and release gates NOT RUN. Next: broaden invalidation
  and debounce integration and test actual Android lifecycle.

## 2026-12-29 — H-03 restricted model compiler bindings

- Based on `bc6e522874485a6e8271e9a1d85e760e0e70333e`. Explicit per-component
  local model bindings are reparsed, type-checked and emitted canonically; built-in
  and conflicting model-name collisions are rejected. Default compilation remains
  unchanged. H-03 remains PARTIAL: simulation engine and editor integration,
  native execution and electrical verification remain open.
- PASS offline JDK 17 Gradle `-p jvm-build :core-circuit:test --tests
  '*SpiceCompilerTest' --tests '*RestrictedSpiceModelTest'`: 9 and 2 tests,
  zero failures/errors/skips; targeted Kotlin compilation passed. Backlog check
  PASS. Native, device, full regression, APK and release gates NOT RUN.
  Next: bind persisted model selections to an engine without changing its lifecycle.

## 2026-12-29 — C-05 scope editor revision integration

- Based on `3e8a58d5cad0eff0aad2436af1cc765bcad25595`. The scope clears
  both buffers when opened and when the bench topology revision changes, without
  clearing on ordinary live samples. C-05 remains PARTIAL: other instruments,
  comprehensive race/lifecycle and device/UI verification remain open.
- PASS offline `:feature-tools:testDebugUnitTest --tests '*ScopeAcquisitionTest'
  :app:compileDebugKotlin`: 1 test, zero failures/skips. Native, device, full
  integration, APK and release gates NOT RUN. Next: broader invalidation and
  lifecycle integration, then remaining C-03/C-04.

## 2026-12-29 — M-05/H-03 stored model selections

- Based on `003036cd0af79355acf43c110efca92b0e1199ad`. LLPR v4 persists
  component-to-local-model ID/version bindings, validates references and resolves
  selections into the restricted compiler. Older versions remain readable. The
  legacy editor rejects unrepresentable envelope fields; engine execution and UI
  adoption remain open. M-05 and H-03 remain PARTIAL.
- PASS offline JDK 17 Gradle `-p jvm-build :jvm-data:test --tests
  '*SharedProjectCodecTest'`: 9 tests, zero failures/errors/skips; Kotlin compiled.
  Backlog check PASS. Native/electrical execution, device, full regression, APK,
  security, license and release gates NOT RUN. Next: engine and editor integration.


## 2026-12-29 — C-03 background analysis cancellation

- Based on `65210139e59d788352c3ce4c4c869c3ac61a5d4a`. Snapshot and SPICE
  dialogs request cancellation and clear results on lifecycle stop; pending
  automatic reruns are cancelled and disabled. Controller cleanup continues to
  serialize subsequent starts. C-03 remains PARTIAL: app-wide ownership and
  actual Android lifecycle verification are outstanding; C-04/C-05 remain partial.
- PASS offline `:feature-breadboard:testDebugUnitTest --tests
  '*AnalysisLifecycleTest' :feature-breadboard:compileDebugKotlin`: 1 test, zero
  failures/skips. Device, native, full integration, APK and release gates NOT RUN.
  Next: broaden owner integration and C-05 invalidation coverage.


## 2026-12-29 — C-04 preparation diagnostics

- Based on `065da9968d46453803486bf106b29ff89d9d9932`. Board and snapshot
  preparation report invalid input separately from unexpected engine errors;
  snapshot counts exceeding 1000 report a resource limit. Cancellation still
  propagates. C-04 remains PARTIAL; comprehensive engine/UI coverage is open.
- PASS offline `:feature-breadboard:testDebugUnitTest --tests '*AnalysisStatusTest'
  :feature-breadboard:compileDebugKotlin`: 3 tests, zero failures/skips. First
  compile failed because the test changed during compilation; sequential retry
  passed. Device, native, full integration, APK and release gates NOT RUN.
  Next: C-05 remaining instrument/editor integration and C-03 lifecycle coverage.


## 2026-12-29 — C-05 scope stale-frame suppression

- Based on `3bcf8071c0214a16be0648f95a48b803d3451c22`. Scope display and
  frequency select empty buffers while their probe, interval or editor revision
  has not yet been applied; unaffected probe channels remain visible. C-05 remains
  PARTIAL: other instruments and Android/UI validation remain outstanding.
- PASS offline `:feature-tools:testDebugUnitTest --tests '*ScopeAcquisitionTest'
  :feature-tools:compileDebugKotlin`: 2 tests, zero failures/skips. Device, native,
  full integration, APK and release gates NOT RUN. Next: broader instrument
  integration and actual lifecycle/UI validation for C-03/C-05.


## 2026-12-29 — C-03 scope background lifecycle

- Based on `6e45b0d4605c40ae37f4b4342d9291740a11bbea`. The scope stops
  acquisition on lifecycle stop, and its frame loop guards against stepping
  while the owner is not started. Probe choices remain intact. C-03 remains
  PARTIAL: app-wide ownership and actual Android lifecycle verification remain.
- PASS offline `:feature-tools:testDebugUnitTest --tests '*ScopeAcquisitionTest'
  :feature-tools:compileDebugKotlin`: 3 tests, zero failures/skips. Android
  runtime, native, full integration, APK and release gates NOT RUN. Next: C-05
  broader instrument integration and C-03/C-04 remaining lifecycle/status work.


## 2026-12-29 — C-03 digital clock lifecycle

- Based on `7539c15e64e74abc92f4355f9af5fe6c8e1d9dd2`. The live console
  clock now suspends while its lifecycle is stopped and checks lifecycle again
  after each delay; it resumes on start if still enabled. C-03 remains PARTIAL:
  actual Android lifecycle and broader ownership acceptance are outstanding.
- PASS offline `:feature-instruments:testDebugUnitTest --tests
  '*ClockLifecycleTest' :feature-instruments:compileDebugKotlin`: 1 test, zero
  failures/skips. Android runtime, native, full integration, APK and release
  gates NOT RUN. Next: C-05 broader instruments and C-04 error coverage.


## 2026-12-29 — C-04 killed worker diagnostics

- Based on `473916b0b411e3e61f99fd91ac4951f76c63ed28`. A killed isolated
  worker now reports an engine error and identifies resource pressure as only
  one possible cause; explicit worker limits retain LIMIT classification. C-04
  remains PARTIAL pending comprehensive engine/UI coverage and device validation.
- PASS offline `:core-spice:testDebugUnitTest --tests
  '*NativeStatusClassificationTest' :core-spice:compileDebugKotlin`: 4 tests,
  zero failures/skips. Native worker execution, Android runtime, full integration,
  APK and release gates NOT RUN. Next: C-05 broader instrument integration.


## 2026-12-29 — C-04 engine metadata in dialogs

- Based on `7c630c12d6027d767f4d28746c57738a8716175b`. Snapshot and SPICE
  dialogs classify capability and availability getter failures without crashing
  or silently substituting engines; availability recovery permits later runs.
  C-04 remains PARTIAL: full engine/UI state and Android runtime acceptance remain.
- PASS offline `:feature-breadboard:testDebugUnitTest --tests '*AnalysisStatusTest'
  :feature-breadboard:compileDebugKotlin`: 4 tests, zero failures/skips. Android
  runtime, native, full integration, APK and release gates NOT RUN. Next: C-05
  broader instrument integration and C-03 lifecycle acceptance.


## 2026-12-29 — C-03 momentary input snapshot guard

- Based on `045462935728c8341b66935779908280f5564c7c`. Snapshot dialogs
  explicitly reject pressed pulsers as unsupported because the legacy snapshot
  format does not encode their state; this prevents silently analyzing released
  inputs. C-03 remains PARTIAL; broader ownership and Android runtime acceptance
  remain outstanding.
- PASS offline `:feature-breadboard:testDebugUnitTest --tests '*AnalysisStatusTest'
  :feature-breadboard:compileDebugKotlin`: 5 tests, zero failures/skips. Android
  runtime, native, full integration, APK and release gates NOT RUN. Next: C-05
  broader instrument integration and C-03 lifecycle verification.


## 2026-12-29 — C-03 unrepresentable live snapshot inputs

- Based on `c8e3e7d28b18bf2c36406b6a0cf6062cb09c1a53`. Snapshot dialogs
  explicitly reject practical mode and connected running/high clocks because
  legacy snapshots cannot preserve those live states; disconnected clocks remain
  allowed. Stopped clock changes participate in the board result key. C-03 and
  C-05 remain PARTIAL; Android runtime and broader integration remain outstanding.
- PASS offline `:feature-breadboard:testDebugUnitTest --tests '*AnalysisStatusTest'
  --tests '*BoardAnalysisInvalidationTest' :feature-breadboard:compileDebugKotlin`:
  10 tests, zero failures/skips. Device, native, full integration, APK and release
  gates NOT RUN. Next: broader instrument integration and lifecycle acceptance.


## 2026-12-29 — C-05 SPICE dialog setting invalidation

- Based on `3ca66bf0623b248fd8e1328b73dec45ed06d1076`. SPICE dialog setting
  edits now synchronously request invalidation through `clearResults()`,
  matching the snapshot dialog's setting-edit behavior; stale results are
  hidden and in-flight controller work is cancelled on any setting change.
  C-05 remains PARTIAL: broader engine/instrument integration and device/UI
  validation remain.
- Android SDK is unavailable in the current environment, so
  `:feature-breadboard:testDebugUnitTest` and `:feature-breadboard:compileDebugKotlin`
  could not be executed here; no new feature-breadboard verification claim is
  made. JVM core tests are unchanged. Next: C-03/C-04 broader cross-engine and
  UI coverage, then device/UI validation when an SDK is available.


## 2026-12-29 — C-04/C-05 cross-engine regression coverage

- Based on `69b2ada`. Added JVM tests in `DigitalSimulationEngineTest` and
  `EducationalSimulationEngineTest` (run via the standalone JVM build):
  digital engine rejects unsupported request kinds; controller routes a
  transient request to the registered educational engine and reports typed
  NOT_SUPPORTED when no registered engine supports the request kind; the
  educational engine rejects digital chips on the board, nonpositive step,
  non-integer step/stop counts (INVALID_INPUT) and oversized step counts (LIMIT).
  C-03/C-04/C-05 remain PARTIAL: broader engine/instrument integration and
  device/UI validation remain.
- PASS `:jvm-data:test` (full standalone core-data suite): 30 tests, zero
  failures/skips; the filtered engine test classes total 11 tests.
  Android runtime, native, full integration, APK and release gates NOT RUN.
  Next: C-03/C-04 broader cross-engine and UI coverage, then device/UI
  validation when an SDK is available.

## 2026-12-30 — JVM compilation regression fix and verification

- Based on `155d50d`. Fix: `ProjectModelProjection.kt` `associate` instead of `associateBy`,
  `PROJECT origin` validation in binding override. Committed with `[skip ci]`.
- PASS full standalone JVM build (`bash scripts/test-smart.sh --base HEAD --all`):
  core-circuit: **49 tests**, core-digital: tests available, jvm-data: **55 tests**,
  zero failures, errors or skips across 159 distinct JVM tests. All regression tests
  preserved; [skip ci] on all new commits maintained. Evidence: `.gradle/logiclabs-logs/build.TislhV.log`.
  Android runtime, native, full integration, APK and release gates NOT RUN (no SDK).
  Next: integrate remote commits, C-03/C-04/C-05 PARTIAL pending outstanding acceptance.

## 2026-12-31 — H-04/D-07 restricted subcircuits and H-03/M-05 shared model bindings

- Based on `f92992a`. `RestrictedSpiceImport` now accepts restricted
  `.SUBCKT`/`.ENDS` definitions and `X` calls with ordered explicit pin mapping,
  forward references, 64-definition/128-port/512-component/1024-node limits and
  16-level nesting; invalid, duplicate, mismatched, nested, parameterized or
  recursive definitions and invalid pin mappings fail before compilation.
  `SpiceNetlistCompiler` emits reachable child-first deterministic
  `LL_SUBCKT_N` definitions (ordering independent of ID sorting), deduplicates
  shared definitions, bounds expanded components (512), canonicalizes body local
  models, and rejects missing/mismatched references, collisions and cycles. The
  isolated worker allowlist accepts only generated `LL_SUBCKT_*` headers and X
  calls alongside the existing model/element allowlist. H-04/D-07 remain
  PARTIAL: host acceptance tests PASS, Android runtime NOT RUN (SDK unavailable)
  and prerequisites H-03/H-04 Android UI validation remain deferred.
- Fixed H-03/M-05 host regression: multiple components may share one local-model
  binding key; projection validates metadata/content bounds and model/component
  type compatibility; LLPR v4 round-trips shared bindings and compiles them to
  one canonical declaration. H-03/M-05 remain PARTIAL pending Android UI
  compilation/runtime validation.
- PASS `bash scripts/test-smart.sh --base HEAD`: 147 JVM tests
  (core-circuit 55, core-digital 37, jvm-data 55), zero failures/errors/skips;
  log `.gradle/logiclabs-logs/build.K2i4BP.log`.
- PASS host JNI/worker JUnitCore run using cached pinned host ngspice 47 library
  and rebuilt `spice_worker.cpp` binaries (`g++ -Werror`, `LOGICLABS_HOST_JNI`):
  33 tests (20 NgSpiceEngine, 9 IsolatedSpiceEngine, 4
  NativeStatusClassification), zero failures/errors/skips; imported subcircuit
  divider reaches direct JNI and isolated worker at 2.5 V (analytical 2.5 V).
  Backlog check PASS (150 tasks). Android runtime, full integration, APK, lint,
  security/license and release gates NOT RUN. Next: H-05 bounded PARAM/FUNC or
  D-03 golden coverage; Android UI validation when SDK is available.
