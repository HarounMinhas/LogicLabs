# LogicLabs — master development checklist

**Authoritative work register.** Start with [AGENTS.md](../AGENTS.md); use [REQUIREMENTS.md](REQUIREMENTS.md) for the corresponding R-A–R-T specifications. Baseline evidence is from branch `feature/electronics-simulator`, remote checkpoint `e6319b1393c5cc7c880cf396ee7a7241101a3b71` (2026-12-25), PR #1 draft. This is a task-level seed based on verified documentation and existing repository history, not a new code/runtime audit. Reconcile against current code before implementation.

## How to use

- GitHub Markdown checkbox: `[x]` **DONE** = explicit task scope implemented and validated with evidence; `[ ]` otherwise. State is explicit: TODO, PARTIAL, IN PROGRESS, NOT VERIFIED, BLOCKED, DONE. Never check off a parent or full product capability from a narrower host-only test.
- Each item has a **stable ID**, priority, state, prerequisites, scope and acceptance condition. “After —” means no hard prerequisite; a prerequisite must meet the relevant interface/acceptance scope before integration. Read requirements and relevant domain docs for additional acceptance details. P0 stability/architecture first, P1 professional functionality, P2 advanced extensions. A blocked runtime task must not stop independent tasks.
- For each task selected, inspect actual state, set IN PROGRESS with optional owner/date, implement, test, update state and append evidence (commit/ref, test command/results/count, target host/device, date). If blocked, record exact blocker and resumption condition. PARTIAL/NOT VERIFIED are unchecked; keep implemented scope and missing acceptance explicit. Reopen when regressions invalidate evidence. Never renumber IDs or remove history; split tasks with new IDs as needed.
- The [development status](development-status.md) is chronological evidence; this is the current task register; the [release checklist](release-checklist.md) is the independent release gate. Keep all synchronized. Do not copy all test logs here. Run `python3 scripts/check-backlog.py` locally after edits to validate unique IDs, dependency references/cycles and checkbox/evidence consistency.
- Next actionable sequence: C-03/C-04/C-05 and E-02/E-03 can progress as dependencies permit. B-09/S-04/S-05/S-06 are hardware-blocked until a supported runtime appears. Reassess after each completed task. T-04 is recurring, not a one-time completed gate.

## Verification evidence (E1–E4 historical)

- **E1** — [testing](testing.md), [development status](development-status.md); final 351 distinct Gradle tests PASS, zero failures/errors/skips (mandatory native rerun and final offline verification with unchanged test tasks reused); last verified code commit [fe1fcbe](https://github.com/HarounMinhas/LogicLabs/commit/fe1fcbe58dad2dde5ced7261a12d4da6eb2807bb). Host and JVM only, no connected tests.
- **E2** — [ngspice](ngspice-integration.md), [accuracy](simulation-accuracy.md), [example circuits](../examples/spice); 12 mandatory host JNI references PASS, 8 restricted examples executed; no device proof.
- **E3** — [native build](android-native-build.md), [latest checkpoint](development-status.md); both native ABIs PASS, zero lint errors (warnings remain), APK/test APK packaging/signing/alignment verified. Final debug SHA-256 `11e70a474268af7be6f5e93d46277bcf91bb7fd4d95e16f796995651420ae6a2`; test APK `d15efbc67b2bda7d16db7fbd1b79678d63acdc861f6d47ba66656ca8d5ecf8d6`. Device NOT RUN.
- **E4** — [prior verified checkpoint e6319b1](https://github.com/HarounMinhas/LogicLabs/commit/e6319b1393c5cc7c880cf396ee7a7241101a3b71), [PR #1](https://github.com/HarounMinhas/LogicLabs/pull/1); workflow_dispatch only, historical Actions count 4, main unchanged, PR draft.
- **E5** — 2026-12-26 Linux host, [development status](development-status.md): A-04/A-05 `56d1ccf`, A-06 `a51fc1a`, A-07 `f8f5255`, M-01 `5379245`. Gradle `:core-circuit:test :core-digital:test testDebugUnitTest` with mandatory host JNI, 369 distinct tests PASS including 12 JNI, zero failures/errors/skips. Android runtime NOT RUN.

- **E6** — 2026-12-26 Linux host, [development status](development-status.md): M-04 `c24c648`, B-04/B-06 and partial B-07 `b31686d`. Offline Gradle suite with mandatory host JNI, 379 distinct tests PASS including 18 native, zero failures/errors/skips. Host JNI checked five times in one JVM. No Android runtime.

- **E7** — 2026-12-26 Linux host, [development status](development-status.md), [isolation ADR](adr-spice-isolation.md), `26300b9`. 385 distinct Gradle tests PASS including 18 JNI and six worker tests. Both ABIs packaged. Android runtime NOT RUN.

- **E8** — 2026-12-26 Linux host, [development status](development-status.md), `130ffaa`. 388 tests PASS including seven worker tests and UI status formatting. Android runtime NOT RUN.

## A — Shared model and connectivity (R-A)

Current scope: core-circuit supports definition and instance metadata, typed subcircuit interfaces, bounded validation, shared wiring snapshots and D-07 subcircuit compilation. M-04 covers legacy migration. Mixed-signal execution remains separate (G-02).

- [x] **A-01** · `P0 / DONE` · After: —. **Independent core-circuit model, typed SI parameters, arbitrary pin maps, stable definitions/instances/nodes and versioned catalog.** Acceptance: Pure JVM model/compiler tests pass; no Android dependency. Evidence: a5bb220; E1.
- [x] **A-02** · `P0 / DONE` · After: A-01. **UI and SPICE numeric parsing/formatting distinction (M/MEG), locale and finite bounded values.** Acceptance: Parser/compiler regressions exercise suffixes and invalid/extreme input. Evidence: a5bb220; E1.
- [x] **A-03** · `P0 / DONE` · After: A-01. **AD-200 analog adapter for supported analog nodes and deterministic row/wire/wiper connectivity.** Acceptance: Adapter/compiler regressions pass; unsupported digital chips rejected, not dropped; extended rail/console coverage in A-07. Evidence: a5bb220; E1.
- [x] **A-04** · `P0 / DONE` · After: A-01. **Complete definition metadata: description, category, pin functions/polarity, SI ranges, rendering, digital/SPICE mappings, version and ratings/analyses.** Acceptance: Every exposed catalog definition validates metadata and pinout, with tests. Evidence: E5.
- [x] **A-05** · `P0 / DONE` · After: A-04. **Complete instance metadata: reference, model reference, arbitrary pins, physical and schematic positions/sockets/rotation.** Acceptance: Model-level round-trip/mutation tests preserve stable IDs and mapping (persistent project integration is M-01). Evidence: E5.
- [x] **A-06** · `P0 / DONE` · After: A-01. **Typed subcircuit definitions and model references, version/provenance and pin interfaces.** Acceptance: Validate reference existence, unique IDs, mapping and recursion bounds. Evidence: E5.
- [x] **A-07** · `P0 / DONE` · After: A-03,A-05. **Extend topology to shared analog/digital editor model, all console connections, wires, rails, floats and explicit ground.** Acceptance: Topology tests for AD-200 + general boards; unsupported elements produce diagnostics, no silent loss. Evidence: E5 (wiring only, no mixed-signal execution).
- [x] **A-08** · `P0 / DONE` · After: A-01. **Validate duplicate IDs, source short/ideal independent voltage-source loops and bounded numeric input.** Acceptance: Compiler tests include equal-voltage loops and finite-series-resistance allowed case. Evidence: f4f0e53; E1.

## B — Native ngspice/JNI (R-B)

Current scope: serialized lifecycle, joined cancellation, callback limits and bounded copies validated on host (E6). App solver process limits validated on Linux (E7). Android runtime still open.

- [x] **B-01** · `P0 / DONE` · After: —. **Pin and SHA-256 verify ngspice 47 source, retain documented embedded signal-handler/init patches and build recipes.** Acceptance: Fresh host build loads patched source; upstream notices matched. Evidence: c4b5638; c4730758; E2.
- [x] **B-02** · `P0 / DONE` · After: B-01. **Serialized native JNI Init/Circ/Command/vector API and complex result vectors for supported analyses.** Acceptance: Host mandatory JNI suite exercises 12 regressions; no device claim. Evidence: c4b5638; c4730758; E2.
- [x] **B-03** · `P0 / DONE` · After: B-01. **Build ARM64/x86-64 native closure via NDK r27c; verify machine, SONAME/NEEDED, JNI exports and 16 KiB ELF alignment.** Acceptance: Both ABIs compiled; six SPICE-related ELF files checked. Evidence: c16fc5a; E3.
- [x] **B-04** · `P0 / DONE` · After: B-02. **Complete native lifecycle init/load/start/reset/close and resource cleanup; repeated runs and invalid netlists.** Acceptance: Host stress/repeated/reset/error/cleanup tests show no leaked state or invalid refs. Evidence: E6, host JNI scope.
- [x] **B-05** · `P0 / DONE` · After: B-02. **Native error/controlled exit, meaningful progress and resource diagnostics.** Acceptance: UI distinguishes error, unavailable, convergence and limits; tests for all outcomes. Evidence: E8, host worker and UI presentation tests.
- [x] **B-06** · `P0 / DONE` · After: B-02. **True safe cancellation and native stop/reset, including long analysis; no false timeout-success.** Acceptance: Prove native execution actually stops and next analysis runs; no race/use-after-free. Evidence: E6, host JNI scope.
- [x] **B-07** · `P0 / DONE` · After: B-02. **Hard memory/time/vector/sample limits and bounded native copying.** Acceptance: Stress and adversarial tests produce limit errors without unbounded resources. Evidence: E7, host process containment. Android runtime tracked separately under B-09/P-08.
- [x] **B-08** · `P1 / DONE` · After: B-06,B-07. **Evaluate and implement required process isolation for unsafe imports/long analyses.** Acceptance: ADR and fault/timeout containment tests; no untrusted raw native execution. Evidence: E7, host process containment. Android runtime tracked separately under B-09/P-08.
- [ ] **B-09** · `P0 / BLOCKED` · After: B-03,S-03. **Native Android JNI smoke test on real ARM64 or x86-64 runtime.** Acceptance: connectedDebugAndroidTest actual OP/RC execution PASS; blocker: no ADB device/emulator, resume when available.

## C — Engine and controller (R-C)

Current scope: analysis controller/routing contract and explicit cancellation cleanup/invalidation; SPICE dialog setting edits now synchronously request invalidation like snapshot dialogs; separate educational live path remains; f4f0e53, fee42ed, E1.

- [x] **C-01** · `P0 / DONE` · After: A-01,B-02. **Shared analysis requests/results/capabilities and worker-dispatched controller; app injects engine interface.** Acceptance: Controller unit tests and Compose compilation pass; no feature dependency on core-spice. Evidence: a5bb220; fee42ed; E1.
- [x] **C-02** · `P0 / DONE` · After: C-01. **Cancellation cleanup serialization and explicit stale result invalidation.** Acceptance: Regressions reject overlap, cancel scope, clear previous results. Evidence: f4f0e53; fee42ed; E1.
- [ ] **C-03** · `P0 / PARTIAL` · After: C-01,A-07. **Integrate educational/digital/ngspice engines behind common routing, explicit lifecycle and capabilities.** Acceptance: Capability/routing tests; old digital bench remains working; no silent approximation. Controller stop and close join cancellation cleanup even if their caller is cancelled; the analysis dialog requests close on disposal. Educational fixed-step and discrete digital adapters use a checked, unstepped AD-200 mapping; app-owned engines now have explicitly selected snapshot dialogs; analysis dialogs cancel pending and active work and the live scope stops acquisition and the digital console clock suspends when the lifecycle stops; broader owner integration and Android runtime verification remain pending. Snapshot dialogs reject pressed pulsers, connected running/high clocks and practical mode when the legacy snapshot cannot represent them. Digital steps do not imply physical time and reject a running clock or analog parts; educational transient requires uncharged initial conditions and explicitly labels approximation.
- [ ] **C-04** · `P0 / PARTIAL` · After: C-01,B-05. **Typed success/invalid/unsupported/unavailable/convergence/cancel/native/resource errors and UI status.** Acceptance: Engine/controller/UI tests cover each status and reset/close. Digital nonpositive steps report invalid input separately from the upper resource limit; controller maps native linkage failures to engine errors and allows recovery. JNI terminal states distinguish cancellation, limits, recognized convergence diagnostics and other native errors; direct JNI and isolated engines now reject unsupported requests before availability/compilation; controller routes capability and availability getter failures to recoverable engine errors; snapshot and board preparation errors distinguish invalid input, limits and unexpected engine errors; an unexplained killed worker is reported as an engine error with resource pressure only as a possible cause; snapshot and SPICE UI safely classify engine metadata failures; broader cross-engine and UI coverage remains open.
- [ ] **C-05** · `P0 / PARTIAL` · After: C-02,A-07. **Invalidate results automatically on topology, parameter, project and instrument changes; debounce targeted simulations.** Acceptance: Tests show stale data never displayed as current, no excessive full reruns. Controller invalidation clears immediately, suppresses late publication and waits for cleanup even if its caller is cancelled; snapshot and SPICE dialog setting edits now synchronously clear controller state; board snapshot dialogs hide and cancel obsolete work on editor revisions and tracked console input changes; imported netlists remain independent. Scope probe changes clear the affected channel; sampling interval and editor revision changes clear both, with stale channels hidden before invalidation effects run; snapshot dialogs offer opt-in 300 ms debounced automatic reruns; broader engine/instrument integration and device/UI validation remain open; see development status.

## D — Netlist compiler (R-D)

Current scope: built-in generic analog mappings and divider golden test; more golden/nonlinear coverage is open; a5bb220, f4f0e53, E1.

- [x] **D-01** · `P0 / DONE` · After: A-01. **Safe deterministic node/element names, ground 0, finite scientific SI values, analysis commands and trace mapping.** Acceptance: Compiler/adapter tests and host examples pass. Evidence: a5bb220; f4f0e53; E1.
- [x] **D-02** · `P0 / DONE` · After: D-01. **Bound DC voltage/current and AC sweeps; reject increments below representable spacing and excessive samples.** Acceptance: Source-specific sweep and minimum AC frequency regressions pass. Evidence: f4f0e53; E1.
- [ ] **D-03** · `P1 / PARTIAL` · After: D-01. **Validate golden R/C/L/V/I/D/Q/M/J/E/G and potentiometer expansions (generic models).** Acceptance: Golden and electrical tests for each type; finite series resistance and bulk mapping.
- [ ] **D-04** · `P1 / TODO` · After: A-06,D-01. **Implement coupled inductors K and voltage-controlled switch S.** Acceptance: Golden netlists and analytical coupling/switch tests.
- [ ] **D-05** · `P1 / TODO` · After: D-01. **Implement F/H current-controlled sources; validate controlling branch references.** Acceptance: Golden netlists and sign/transfer tests, invalid references rejected.
- [ ] **D-06** · `P1 / TODO` · After: D-01,H-06. **Implement safe B behavioral source expressions.** Acceptance: Typed bounded AST/allowlist, no injection; electrical and adversarial tests.
- [ ] **D-07** · `P1 / PARTIAL` · After: A-06,H-04. **Compile X/subcircuits and vetted models, unique names/deduplication/collisions.** Acceptance: Golden netlist and nested reference tests; recursive/missing refs rejected. *Host-verified golden, nested, deduplicated, collision and rejection tests PASS; Android runtime NOT RUN (SDK unavailable); held PARTIAL with prerequisite H-03/H-04 Android validation.* Evidence: 2026-12-31 `SubcircuitTest`/`RestrictedSpiceImportTest` golden, nested, child-first deterministic `LL_SUBCKT_N` naming, shared-definition deduplication, expansion bound and model-collision tests; `CircuitValidation`/importer reject recursive, missing, mismatched or invalid references before compilation; imported divider executes in host JNI and isolated worker (2.5 V analytical). Android runtime NOT RUN (SDK unavailable).
- [ ] **D-08** · `P1 / TODO` · After: D-03,D-04,D-05,D-07. **Golden divider, LED, RC/RL/RLC, rectifier, BJT/MOSFET, op amp, pot, subcircuit and dependent sources.** Acceptance: Deterministic output and trace mapping preserved across repeated compilation.

## E — Professional analyses (R-E)

Current scope: actual host vectors; Compose dialog AC/transient settings, independent previews, voltage sweep; no complete connected instrument/UI validation; fee42ed, E2.

- [x] **E-01** · `P0 / DONE` · After: B-02,D-01. **Host OP, transient, complex AC LIN/DEC/OCT and DC voltage/current sweep engines.** Acceptance: Native reference tests execute actual engine; scope is host. Evidence: c4b5638; c4730758; E2.
- [ ] **E-02** · `P0 / PARTIAL` · After: E-01,C-03. **OP UI and component voltage difference/current/power/bias, LED visual and diagnostics.** Acceptance: Actual results mapped to component and nodes, verified UI/device tests.
- [ ] **E-03** · `P0 / PARTIAL` · After: E-01,C-02. **Transient start/end/output/max step/IC, voltage/current traces, stimulus and clear errors.** Acceptance: UI accepts bounded settings; analytical RC/RL/RLC and device validation.
- [ ] **E-04** · `P1 / TODO` · After: E-03,I-04. **Precomputed transient waveform playback start/pause/stop/reset, physical vs sampling/playback time.** Acceptance: No fake single-step; UI tests for seeking and lifecycle.
- [ ] **E-05** · `P1 / PARTIAL` · After: E-01. **AC amplitude/phase/dB/impedance, LIN/DEC/OCT settings, Bode integration.** Acceptance: Compare RC cutoff and complex phase against analytical refs; device UI.
- [ ] **E-06** · `P1 / PARTIAL` · After: E-01,D-02. **DC source sweep UI for voltage and current, start/end/step and nested sweeps where supported.** Acceptance: Source-specific constraints, actual waveform axis/current units; UI and host tests.
- [ ] **E-07** · `P2 / TODO` · After: E-01,C-03. **Parameter sweeps (R/C/L/source/model parameters), bounded Kotlin orchestration.** Acceptance: Deterministic expected variation, limits, cancellation and result comparison.
- [ ] **E-08** · `P2 / TODO` · After: E-01,B-07. **Noise output/input-referred spectral density and integrated noise.** Acceptance: Verify against known resistor noise and desktop ngspice; correct units.
- [ ] **E-09** · `P2 / TODO` · After: E-01. **Temperature configuration and bounded sweeps with temperature-dependent models.** Acceptance: Compare known thermal response and desktop ngspice, label model limits.
- [ ] **E-10** · `P2 / TODO` · After: E-07,B-06. **Seeded Monte Carlo uniform/normal tolerances, bounded runs and statistics/histograms.** Acceptance: Reproducible seeds, min/max/mean/stddev tests, cancellation.
- [ ] **E-11** · `P2 / TODO` · After: E-05,E-07. **Multiple result comparison and convergence diagnostics.** Acceptance: Real traces with preserved units, limits and relevant diagnostics.

## F — Catalog and models (R-F)

Current scope: seven legacy board types; independent catalog adds R/C/L, controlled sources, generic semiconductors and waveforms, not full UI/storage catalog. See [component library](component-library.md), a5bb220.

- [ ] **F-01** · `P1 / PARTIAL` · After: A-04,A-05,M-01. **Unify data-driven component catalog, render/storage/mapping/capabilities/model quality.** Acceptance: All exposed instances work in intended editor, compiler, persistence and documented supported analyses.
- [ ] **F-02** · `P1 / PARTIAL` · After: F-01. **R, variable R/potentiometer, nonpolar/polar C, L.** Acceptance: Pinouts, ESR/leakage/IC/tolerance/rating where relevant and electrical tests.
- [ ] **F-03** · `P1 / TODO` · After: F-01,D-04. **Coupled L, transformer, thermistor, LDR and fuse model.** Acceptance: Electrical/reference tests, stimulus/rating limits; no implicit damage model.
- [ ] **F-04** · `P1 / PARTIAL` · After: F-01. **Silicon diode/LED, Schottky/Zener, RGB LED and photodiode.** Acceptance: Generic/model quality labels, pin and I-V behavior, polarity/render/round trips.
- [ ] **F-05** · `P1 / PARTIAL` · After: F-01. **NPN/PNP, NMOS/PMOS, JFET, phototransistor.** Acceptance: Correct bulk/pin mapping, model select, switch/amplifier/characteristic tests.
- [ ] **F-06** · `P1 / PARTIAL` · After: F-01. **DC battery/voltage/current, AC/SIN/pulse/square/triangle/saw/PWL sources.** Acceptance: Amplitude/offset/frequency/phase/duty/rise/fall/impedance and current limit if modeled; waveform tests.
- [ ] **F-07** · `P1 / PARTIAL` · After: D-05,D-06,F-01. **Dependent E/F/G/H and safe behavioral sources.** Acceptance: Electrical and allowlist tests, editor/model/persistence mapping.
- [ ] **F-08** · `P1 / PARTIAL` · After: F-01,D-04. **SPST/SPDT/DPST/DPDT, momentary NO/NC, DIP and controlled switches.** Acceptance: Contact/leak resistance and correct pin state, switching/range tests.
- [ ] **F-09** · `P1 / TODO` · After: F-01,D-07. **Generic opamp, comparator, LM358/LM741-equivalent models, 555 and regulators.** Acceptance: Validated transfer/timing/bias and model quality; no proprietary unauthorized files.
- [ ] **F-10** · `P1 / PARTIAL` · After: F-01,G-01. **Existing 74xx catalog plus ADC/DAC.** Acceptance: Preserve digital regression and actual analog/digital model mapping.
- [ ] **F-11** · `P2 / TODO` · After: F-01. **Motor, relay, solenoid, speaker and buzzer.** Acceptance: Appropriate electrical/behavioral models with validated scope, pins and ratings.
- [ ] **F-12** · `P2 / TODO` · After: F-01. **Temperature/light/Hall sensors and interactive stimuli.** Acceptance: Parameterized response tests, stimulus UI and local storage.
- [ ] **F-13** · `P1 / PARTIAL` · After: F-01. **Component manager: categories/search/favorites/recent/details/pinout/units/model choices/rating/analysis capability.** Acceptance: Selection/editing and accurate model labels, user/device tests.

## G — Mixed signal (R-G)

Current scope: approximate TTL/resistive educational coupling; XSPICE disabled and professional adapter rejects digital ICs. See [mixed signal](mixed-signal-simulation.md), a7c32ad.

- [x] **G-01** · `P0 / DONE` · After: —. **Preserve existing hneemann/Digital 74xx and approximate educational analog coupling.** Acceptance: Legacy digital/bridge regressions and stabilization pass; no full co-simulation claim. Evidence: a7c32ad; E1.
- [ ] **G-02** · `P1 / TODO` · After: B-06,A-07. **Evaluate XSPICE vs external/hybrid scheduler; preserve existing digital core.** Acceptance: ADR with measured feasibility and safe fallback; XSPICE currently disabled.
- [ ] **G-03** · `P1 / PARTIAL` · After: G-02. **Digital driver HIGH/LOW, finite output impedance, supply levels and rise/fall.** Acceptance: Reference driver+LED/MOSFET and contention tests.
- [ ] **G-04** · `P1 / TODO` · After: G-03. **High-Z, tri-state, open collector/drain and pullups.** Acceptance: Reference open-drain and conflicting drivers; no ideal source conflict.
- [ ] **G-05** · `P1 / PARTIAL` · After: G-02. **Analog input thresholds, undefined region, hysteresis/Schmitt, TTL/CMOS/74HC/74HCT/3.3/5 V and supply dependence.** Acceptance: Threshold sweep and Schmitt RC tests; no universal thresholds.
- [ ] **G-06** · `P1 / TODO` · After: G-05. **Propagation delays and deterministic event scheduling with analog crossing times.** Acceptance: Event-order and crossing reference tests with correct timestamps.
- [ ] **G-07** · `P1 / TODO` · After: G-03,G-04,G-06,B-06. **Time-synchronized same-time settling, feedback/oscillation/convergence and bounded cancellation.** Acceptance: Repeatable simultaneous event and feedback tests; no infinite loops.
- [ ] **G-08** · `P1 / TODO` · After: G-07,F-10. **ADC/DAC, comparator, PWM/RC and oscillator co-simulation.** Acceptance: Analytical/reference tests validate timing and expected analog/digital behavior.
- [ ] **G-09** · `P1 / TODO` · After: G-07. **Integrate actual mixed results and UI; explicit partial/unsupported scope.** Acceptance: Host+device tests, no static coupling marketed as full transient.

## H — Model and SPICE import (R-H)

Current scope: typed restricted import and SAF independent preview, 128 KiB cap; restricted .MODEL subset with provenance/editor binding and host ngspice real-engine verification; restricted `.SUBCKT`/`.ENDS` calls with generated canonical definitions and explicit pin mapping; vendor models/includes rejected. See [SPICE import](spice-model-import.md), 10104c1, E2.

- [x] **H-01** · `P0 / DONE` · After: D-01. **Bounded strict UTF-8/typed R/C/L/V/I/E/G importer with one allowlisted analysis and canonical recompilation.** Acceptance: Restricted import regressions and eight actual host examples; no raw passthrough. Evidence: 10104c1; b0d7118; E1.
- [ ] **H-02** · `P1 / PARTIAL` · After: H-01. **SAF netlist file selection, node/component inspection, analysis preview; support .cir/.sp/.spi/.net.** Acceptance: Provider/access failures do not mutate saved circuit; no broad permissions; device tests.
- [ ] **H-03** · `P1 / PARTIAL` · After: A-06,H-01. **Model .MODEL import, validation, provenance, parameter allowlist and name collisions.** Acceptance: Valid models tested with real engine, unsupported/unsafe models rejected. A narrow parser validates D/NPN/PNP/NMOS/PMOS/NJF declarations, rejects duplicate imported names and built-in catalog collisions; explicit and stored bindings emit only used canonical `LL_LOCAL_*` declarations from the restricted parser; project details UI stores provenance/content and edits bindings; host ngspice JNI and isolated worker tests match the analytical diode solution. *Host verification complete; Android UI compilation/runtime deferred pending SDK availability.* Evidence: 2026-12-29 M-05/H-03 host verification; 2026-12-31 shared local-model bindings across components, metadata bounds and model/component type compatibility validated in projection/compilation. Android UI compilation/runtime validation NOT RUN (SDK unavailable).
- [ ] **H-04** · `P1 / PARTIAL` · After: H-03,A-06. **SUBCKT/ENDS parsing with explicit pin mapping, nesting/count/recursion limits.** Acceptance: Electrical and invalid/recursive subcircuit tests before native execution. *Host-verified parser, compiler and host JNI/worker electrical tests PASS; Android runtime NOT RUN (SDK unavailable); held PARTIAL with prerequisite H-03 Android validation.* Evidence: 2026-12-31 `RestrictedSpiceImport` parses case-insensitive `.SUBCKT`/`.ENDS` and `X` calls with ordered explicit pin mapping, forward references, 64-definition/128-port/512-component/1024-node limits and 16-level nesting; duplicate/mismatched/missing/recursive/nested/parameterized definitions and invalid pin mappings are rejected before compilation. Host JNI and isolated worker tests execute an imported subcircuit divider matching the analytical 2.5 V endpoint. Android runtime NOT RUN (SDK unavailable).
- [ ] **H-05** · `P1 / TODO` · After: H-04. **Bounded PARAM/FUNC and expression parsing.** Acceptance: Typed AST and numeric limits, no arbitrary calls, golden and adversarial tests.
- [ ] **H-06** · `P1 / TODO` · After: H-05. **Safe bounded expression compiler for behavioral elements.** Acceptance: Allowlist, depth/size bounds, no command interpolation; native reference.
- [ ] **H-07** · `P1 / TODO` · After: H-04,H-05. **Controlled INCLUDE/LIB from authorized local SAF resources only.** Acceptance: Reject traversal, absolute unauthorized paths, symlink escapes, recursive includes and malformed files.
- [ ] **H-08** · `P1 / TODO` · After: H-03,H-04,M-01. **Wizard/library for .lib/.mod/.sub: select, recognize, name, pins, rendering, save and validate.** Acceptance: Round-trip/provenance, invalid mapping and user flow tests.
- [ ] **H-09** · `P1 / TODO` · After: H-08. **Dialect scope LTspice/PSpice/HSPICE/vendor and encrypted models.** Acceptance: Compatibility fixtures, explicit unsupported diagnostic and documented limits.
- [ ] **H-10** · `P1 / TODO` · After: H-02,K-01. **Imported electrical circuit/schematic representation and explicit physical layout limitation.** Acceptance: Preserve exact nodes/params; no false automatic breadboard placement.
- [ ] **H-11** · `P1 / PARTIAL` · After: H-01,B-07. **Security regressions against malformed Unicode, NaN/Inf/overflow, controls/shell/plugin loading, excessive sizes/recursion/time.** Acceptance: Adversarial suite rejects before native; isolation/resource tests for admitted input.

## I — Instruments and results (R-I)

Current scope: legacy meter/scope/clock, independent actual vector preview, adaptive trace metrics and CSV; professional instrument integration open; 7c521ad, f4f0e53, fee42ed, E1.

- [ ] **I-01** · `P1 / PARTIAL` · After: C-03,E-02. **Common result adapters for meters, component readings and instruments (not legacy-only).** Acceptance: Actual vectors and probe mapping; stale/unavailable states tested.
- [ ] **I-02** · `P1 / PARTIAL` · After: I-01. **Multimeter DC/AC voltage/current, signed and true RMS.** Acceptance: Analytical DC and time-weighted AC references; valid units/probe tests.
- [ ] **I-03** · `P1 / TODO` · After: I-01. **Resistance/continuity/diode test with realistic input impedance, shunt/test current/voltage and active circuit warning.** Acceptance: Correct loading/test current; device and reference circuits.
- [ ] **I-04** · `P1 / PARTIAL` · After: I-01,E-03. **Scope two analog channels expandable to four, digital, time/div/volt/div and offsets.** Acceptance: Actual native sample traces, bounded buffer and time/voltage scale tests.
- [ ] **I-05** · `P1 / TODO` · After: I-04. **Rising/falling, auto/normal/single acquisition trigger and AC/DC coupling.** Acceptance: Known waveform trigger/coupling tests and device interaction.
- [ ] **I-06** · `P1 / PARTIAL` · After: I-04. **Scope cursors, zoom/pan, min/max/mean/RMS/peak-to-peak/frequency/period/duty cycle.** Acceptance: Correct time-weighted metrics for adaptive traces, known waveforms and UI.
- [ ] **I-07** · `P1 / PARTIAL` · After: F-06,I-01. **Function generator SIN/square/triangle/saw/pulse and DC offset/amplitude/frequency/duty/impedance.** Acceptance: Compare expected output waveform/loaded voltage; user interaction.
- [ ] **I-08** · `P1 / PARTIAL` · After: G-06,I-01. **Logic analyzer channels with event timing, HIGH/LOW/Z/undefined, triggers/cursors/pulse width.** Acceptance: Deterministic event display and timing tests.
- [ ] **I-09** · `P2 / TODO` · After: I-08. **UART/I2C/SPI protocol decoders.** Acceptance: Known frames and malformed/edge cases validated with timing fixtures.
- [ ] **I-10** · `P1 / TODO` · After: E-05,I-01. **Bode magnitude/phase/log frequency/dB/cutoff/curve comparison/cursors.** Acceptance: RC cutoff -3.01 dB and phase reference; device view.
- [ ] **I-11** · `P2 / TODO` · After: I-04. **Spectrum FFT, adaptive trace uniform resampling, rate/size/Hann/scaling/Nyquist/peaks.** Acceptance: Known sine/spectrum amplitude and peak tests, explicit alias limits.
- [x] **I-12** · `P1 / DONE` · After: C-01. **Time-weighted signed average power, energy and apparent power pure functions.** Acceptance: Analytic product-of-linear-interpolants regressions pass; not a physical meter. Evidence: f4f0e53; E1.
- [ ] **I-13** · `P2 / TODO` · After: I-01,I-12. **Power meter instantaneous/mean/dissipated power, energy, apparent/reactive where defined.** Acceptance: Passive sign and RC/resistor energy checks; no undefined reactive claim.
- [ ] **I-14** · `P1 / PARTIAL` · After: I-01. **CSV/JSON/netlist/graph export, actual arrays and consistent columns/SI.** Acceptance: Round-trip exact vectors/units, bounded export and Android file flow.

## J — Breadboard (R-J)

Current scope: legacy seven-component picker, socket placement, dragging/edit/rotation/polarity rendering; touch runtime NOT RUN. See [electronics simulator](electronics-simulator.md), cc4f898, a7c32ad.

- [ ] **J-01** · `P1 / PARTIAL` · After: A-07,F-01. **Retain AD-200; arbitrary pin placement, select/drag/drop/touch preview/snap/pin-by-pin/cancel.** Acceptance: Component/wire/IC/probe interactions and accurate socket mapping on Android.
- [ ] **J-02** · `P1 / PARTIAL` · After: J-01. **Move/rotate/delete/duplicate/edit reference/parameters/model and inspect pinout.** Acceptance: Atomic editor transactions and device gesture tests.
- [ ] **J-03** · `P1 / PARTIAL` · After: J-01. **Tap/long press/drag/pinch/pan arbitration for wiring, placement, ICs and probes.** Acceptance: UI tests prove no gesture conflict or accidental mutation.
- [ ] **J-04** · `P1 / PARTIAL` · After: J-01,F-01. **Resistor bands, polarity, pin1, transistor/pot pin marks, references, selection/errors/live preview.** Acceptance: Render correctness and accessibility checks for each component.
- [ ] **J-05** · `P1 / PARTIAL` · After: J-04,I-01,L-03. **True LED brightness/voltage/overload visualization from results.** Acceptance: Known circuit measurements and explicit stale/error indications.
- [ ] **J-06** · `P0 / TODO` · After: A-05,M-01,C-05. **Transactional shared undo/redo for add/remove/move/rotate/parameter/wire and grouped edits.** Acceptance: Round-trip transaction tests; correct solver history/result invalidation.
- [ ] **J-07** · `P2 / TODO` · After: A-07,J-01. **Mini/half/full/multiple boards, configurable rails and off-board components.** Acceptance: Topology, persistence, placement, and wire cross-board tests; AD-200 preserved.

## K — Schematic (R-K)

No editable shared schematic exists; existing Boolean/gate diagram is not a schematic editor.

- [ ] **K-01** · `P1 / TODO` · After: A-05,A-07,M-01. **Editable schematic workspace on the same persisted electrical model.** Acceptance: Shared IDs/nodes/params; no duplicate electrical state; model/editor tests.
- [ ] **K-02** · `P1 / TODO` · After: K-01,F-01. **Symbols, pin mapping, refs/values, ground/power, rotation/mirror, select/drag.** Acceptance: Pin and layout rendering tests; accessible UX.
- [ ] **K-03** · `P1 / TODO` · After: K-02. **Orthogonal wires/junctions/net labels and net connectivity.** Acceptance: Netlist equals expected model, junction vs crossing tests.
- [ ] **K-04** · `P1 / TODO` · After: K-01,J-06. **Zoom/pan, undo/redo and transactions in schematic.** Acceptance: Android UI gesture/transaction tests.
- [ ] **K-05** · `P1 / TODO` · After: K-03,J-01. **Breadboard/schema shared connectivities and parameter sync, no false auto-placement.** Acceptance: Bidirectional logical changes and preserved electrical state, explicit layout limits.
- [ ] **K-06** · `P1 / TODO` · After: K-03,L-01. **ERC with separate blocking errors/warnings (unwired pins, supplies, ground, floats, conflict, mapping).** Acceptance: Positive and negative circuit fixtures; diagnostics linked to symbols.

## L — Diagnostics (R-L)

Current scope: compiler validation for source loops and floating topology; educational approximate ratings and errors. f4f0e53, E1; comprehensive typed diagnostics open.

- [ ] **L-01** · `P0 / PARTIAL` · After: A-08,C-04. **One typed diagnostic layer for ground, floats, conflicts, invalid values and unsupported model.** Acceptance: Consistent codes/errors vs warnings and node/component mapping across engines.
- [ ] **L-02** · `P1 / PARTIAL` · After: L-01,E-02. **Ratings for overcurrent, voltage, reverse polarity and power using actual SI values.** Acceptance: Known circuit and sign tests; real vs generic rating labeled.
- [ ] **L-03** · `P1 / PARTIAL` · After: L-01,E-02. **Numerical singularity/convergence/unsupported, visual and readable component feedback.** Acceptance: Electrical vs simulation vs educational diagnostic differentiated; no unsupported damage claim.
- [ ] **L-04** · `P1 / TODO` · After: L-01,G-04. **Digital contention detection.** Acceptance: Conflicting driver and open-drain reference tests.

## M — Persistence (R-M)

Current scope: validated legacy v1–3 formats and atomic bounded saves; LLCP v1–v4 electrical/local-model codec, LLPR v1–v4 envelope, editor metadata/settings/models/schematic-position persistence and host-tested bound-model projection. Legacy editor saves remain the default; Android UI compilation/runtime NOT RUN. See [project format](project-format.md), E6.

- [x] **M-01** · `P0 / DONE` · After: A-05,A-06. **Versioned shared electrical project schema for IDs, pins, params, model refs, layouts and nodes.** Acceptance: Round trip shared model; legacy active project remains intact. Evidence: E5.
- [x] **M-02** · `P0 / DONE` · After: —. **Legacy JSON/LLCB v1–3 validation and bounded share decode, failed import cannot clear active circuit.** Acceptance: Persistence regressions and malformed inputs passed. Evidence: a7c32ad; E1.
- [x] **M-03** · `P0 / DONE` · After: M-02. **Bounded UTF-8 file import and atomic same-directory project/draft replacement.** Acceptance: IO regressions verify bounded reads and no unsafe fallback. Evidence: 3662e32; E1.
- [x] **M-04** · `P0 / DONE` · After: M-01,M-02. **Migrate old JSON and LLCB/LOGIC (including v3) to shared schema, preserve stable IDs and values.** Acceptance: Fixtures each supported version, reject lossy export and unknown versions. Evidence: E6.
- [ ] **M-05** · `P1 / PARTIAL` · After: M-01. **Persist schematic/breadboard layout, analysis/instrument settings, local models and project metadata.** Acceptance: Round-trip all new data and schema versions; model provenance. LLPR v1–v4 stores title/description, LLCP, local model text with source metadata, analysis, AD-200 scope settings and component/model selections; legacy editor JSON preserves description, settings, local model records, bindings and schematic positions across save/draft/LLPR picker round trips with stale-component entries pruned, while omitting defaults; unsupported stored text remains readable but is rejected by explicit restricted validation. Project details UI edits metadata/settings/models/bindings; AD-200 engine projection applies bound models. *Host verification complete; Android UI compilation/runtime deferred pending SDK availability.* Evidence: 2026-12-29 M-05/H-03 host verification; 2026-12-31 shared local-model binding round-trip/projection/compilation fixed and tested (LLPR v4 retains one canonical model declaration for multiple bound components). Android UI compilation/runtime validation NOT RUN (SDK unavailable).
- [ ] **M-06** · `P1 / PARTIAL` · After: M-03,M-04. **Autosave, manual save, duplicate/import/export and crash recovery.** Acceptance: Crash-safe tests and actual Android filesystem/SAF behavior; no silent data loss.
- [ ] **M-07** · `P1 / PARTIAL` · After: M-04,F-01. **Round-trip all component types and old formats, decompression/size/count/recursion limits.** Acceptance: Malformed/extreme imports leave active project identical; complete matrix.

## N — Android UX/accessibility (R-N)

Current scope: existing Compose bench, independent analog analysis dialog and compile/lint success; no current device accessibility/UI results. fee42ed, E3.

- [ ] **N-01** · `P1 / PARTIAL` · After: C-03,I-01,K-01. **Beginner/advanced workflows; navigation workspace/library/analysis/instruments/model/project management.** Acceptance: User flow/UI tests; unsupported features hidden or labeled.
- [ ] **N-02** · `P1 / PARTIAL` · After: C-04. **Analysis controls and stale/idle/unavailable/unsupported/failed/limit results.** Acceptance: Test each state; no fictional demo output.
- [ ] **N-03** · `P1 / PARTIAL` · After: N-01. **Port/landscape/tablet, dark/light, responsive layout and scalable text.** Acceptance: Manual/device or screenshot test matrix across sizes and themes.
- [ ] **N-04** · `P1 / PARTIAL` · After: N-01. **Touch targets, descriptions/screen reader, contrast/non-color errors.** Acceptance: Accessibility/UI tests; reachable controls and readable diagnostics.

## O — Performance and security (R-O)

Current scope: bounded imports/samples/sweeps, worker-dispatched analysis, serialized cleanup; native hard limits and performance benchmarks open. f4f0e53, E1/E2.

- [ ] **O-01** · `P1 / PARTIAL` · After: B-07,C-05. **Configurable component/node/sample/time/sweep/Monte Carlo/model limits and readable errors.** Acceptance: Stress cases bounded with exact diagnosed limit; no UI freeze.
- [ ] **O-02** · `P2 / TODO` · After: B-09. **Measure native/Android performance, memory and matrix scaling, repeated analyses.** Acceptance: Actual benchmark environment, sizes/times/memory recorded, no invented numbers.
- [ ] **O-03** · `P2 / PARTIAL` · After: I-04,O-01. **Bounded graph buffers, decimation/streaming, primitive/chunked JNI results as needed.** Acceptance: Large trace peak retention, memory bound and benchmark.
- [ ] **O-04** · `P2 / PARTIAL` · After: J-01,K-01. **Optimize Compose recomposition, canvas/hit testing/wires, caching/debouncing and safe incremental updates.** Acceptance: Measured before/after, no changed electrical semantics.
- [ ] **O-05** · `P0 / PARTIAL` · After: B-06,C-03. **Background/project-close/stop lifecycle and resource cleanup, no permanent service.** Acceptance: Device and host lifecycle tests; no lingering engine work.
- [ ] **O-06** · `P1 / PARTIAL` · After: H-11,M-07. **Security regression suite incl hostile providers, decompression bombs, bad models, paths and exhaustion.** Acceptance: Bounded failure, no active-project loss or arbitrary native execution.

## P — Scientific and regression tests (R-P)

Current scope: current unit/host evidence E1/E2; no device results or full mixed/nonlinear/vendor reference matrix.

- [x] **P-01** · `P0 / DONE` · After: E-01. **Host divider/Ohm/source current, RC charge/discharge, RL, complex AC cutoff, DC voltage/current, LED KCL/model equation, RLC resonance and sample limits.** Acceptance: 12 host JNI tests pass; analytical endpoint checks, no Android claim. Evidence: c4730758; E2.
- [ ] **P-02** · `P1 / TODO` · After: F-04,F-05,F-09. **Rectifier, Zener, BJT amplifier/switch, MOSFET switch, opamp/comparator, transformer references.** Acceptance: Independent analytic/desktop comparisons with justified tolerances.
- [ ] **P-03** · `P2 / TODO` · After: E-08,E-09,E-10. **Noise, temperature and seeded Monte Carlo references.** Acceptance: Compare known expected values and reproducible distributions.
- [ ] **P-04** · `P0 / PARTIAL` · After: P-01,B-09. **Same netlists desktop-ngspice/host JNI/Android compare voltage/current/time/complex/sweep.** Acceptance: Recorded comparisons with justified abs/rel tolerance; device not yet run.
- [x] **P-05** · `P0 / DONE` · After: G-01,M-02. **Existing digital/bridge/legacy persistence regression suite.** Acceptance: 351 aggregate unique Gradle tests include existing regressions, zero failure/skips. Evidence: e6319b1; E1.
- [ ] **P-06** · `P1 / TODO` · After: G-07,G-08. **Mixed threshold/hysteresis/delay/event/feedback/oscillation/contention/open-drain/PWM/ADC/DAC refs.** Acceptance: Deterministic electrical and timing assertions.
- [ ] **P-07** · `P1 / PARTIAL` · After: J-03,J-06,K-04,N-04. **UI component/wire/rotation/zoom/pan/probe/undo/import/save/model/sim start/stop tests.** Acceptance: Actual device interactions and project preservation; compile is not execution.
- [ ] **P-08** · `P0 / PARTIAL` · After: B-04,B-06,B-07. **Native invalid input/reset/repeated run/cleanup/cancel/memory-limit tests.** Acceptance: Pass host and Android stress/cleanup; no SIGSEGV, leak or stale result. Host lifecycle/cancellation checks in E6. Host process limits in E7. Resume installed worker and JNI stress on a supported Android runtime.
- [ ] **P-09** · `P1 / PARTIAL` · After: H-11,M-07,O-06. **Security regressions corrupt/decompression/path/recursive includes/unsafe commands/nonfinite/model exhaustion.** Acceptance: All boundary/adversarial tests pass before native execution; report limitations.

## Q — License and supply chain (R-Q)

Current scope: pinned source and known notices verified; full corresponding-source/distribution review open. E3.

- [x] **Q-01** · `P0 / DONE` · After: B-01,B-03. **Retain GPL/Digital notices, pinned ngspice source and checked AUTHORS/COPYING/NDK notices.** Acceptance: Source licenses and packaged notices verified; not a complete distribution audit. Evidence: c16fc5a; E3.
- [ ] **Q-02** · `P1 / PARTIAL` · After: Q-01. **Full license review: LogicLabs/upstream/Digital/ngspice/NDK/Kotlin/dependencies/models/fonts/art, corresponding source and redistribution.** Acceptance: Exact versions, provenance, licenses, notices, rights/compatibility and source-distribution obligations documented.
- [ ] **Q-03** · `P1 / PARTIAL` · After: Q-01. **Reproducible dependency/source pinning and integrity, no secrets/production keys or unauthorized models.** Acceptance: Source and dependency inventory checked; deterministic build recipe/license checks.

## R — Documentation and examples (R-R)

Current scope: domain notes and eight host-executed examples exist. b0d7118, E2/E4.

- [x] **R-01** · `P0 / DONE` · After: —. **Existing architecture, native build, model import, mixed-signal, project format, catalog, testing, accuracy and status docs.** Acceptance: Repository files exist with limits and test checkpoints. Evidence: 47e8568; e6319b1; E4.
- [x] **R-02** · `P0 / DONE` · After: H-01,P-01. **Eight restricted SPICE example netlists (including current sweep, RC discharge, RLC and controlled source).** Acceptance: All eight import/execute on actual host JNI; five endpoints analytically checked. Evidence: b0d7118; E2.
- [ ] **R-03** · `P1 / TODO` · After: F-09,G-08,H-08,K-01. **Expand examples LED/divider/RC charge and lowpass/RL/RLC/rectifier/BJT/MOSFET/opamp/comparator/PWM/mixed, including project files where possible.** Acceptance: Each example parses/runs and has reference output; document host vs device scope.
- [ ] **R-04** · `P1 / PARTIAL` · After: Q-02,O-02. **Complete user/build/security/licenses/performance/schematic/instrument docs and ADRs.** Acceptance: Accurate support matrix, tool versions, limitations, security and reproducible local steps; no placeholder claims.

## S — Local build and Android runtime (R-S)

Current scope: host/toolchain/ABI/APK/lint PASS, runtime NOT RUN due to no ADB device or hypervisor. E1–E3.

- [x] **S-01** · `P0 / DONE` · After: B-02,P-05. **Full local unit and mandatory host JNI baseline.** Acceptance: 351 unique tests PASS, zero failures/errors/skips across suite/rerun; final offline regression PASS with cache. Evidence: e6319b1; E1.
- [x] **S-02** · `P0 / DONE` · After: S-01. **Android lint across modules, correct haptic manifests and theme cycle.** Acceptance: 0 errors, 33 warnings across reports (16 app); targeted rerun PASS. Evidence: fe1fcbe; e6319b1; E3.
- [x] **S-03** · `P0 / DONE` · After: B-03,S-01. **Debug/instrumentation APK built and verified: package/version/min/target, V2, ZIP integrity, ELF/ZIP 16 KiB, notice/ABI/no INTERNET.** Acceptance: Final application and test SHA-256 documented; instrumentation compiled not executed. Evidence: fe1fcbe; e6319b1; E3.
- [ ] **S-04** · `P0 / BLOCKED` · After: S-03. **Install/run APK on supported Android and execute connectedDebugAndroidTest.** Acceptance: Actual PASS on device, logcat no critical crash; blocker: no ADB device/emulator, resume when available.
- [ ] **S-05** · `P0 / BLOCKED` · After: S-04. **Android JNI OP/transient/AC/DC, digital/mixed scope and repeated native lifecycle.** Acceptance: Run actual analysis/device tests; same device blocker.
- [ ] **S-06** · `P1 / BLOCKED` · After: S-04. **Manual touch/gestures/placement/instruments/storage/model import/offline airplane-mode/accessibility validation.** Acceptance: Verified on runtime; record scenarios and failures; same device blocker.
- [ ] **S-07** · `P2 / TODO` · After: S-04,Q-02. **Reproducible release-candidate build from exact source after all gates; unsigned/debug until release authorized.** Acceptance: Complete tests/build/packaging/checksums and notices; no production signing or public release.

## T — Governance and release (R-T)

Current scope: historical draft/CI protection E4; ongoing verification required for each future remote update.

- [x] **T-01** · `P0 / DONE` · After: —. **Pause Actions to workflow_dispatch-only, keep main and draft PR unchanged.** Acceptance: Four historical runs, zero new runs over prior session; no triggers on main. Evidence: 8076f98; e6319b1; E4.
- [x] **T-02** · `P0 / DONE` · After: —. **Persistent status/checklist and existing draft PR updated at prior checkpoint.** Acceptance: Actual remote head and draft verified, prior test and APK evidence recorded. Evidence: e6319b1; E4.
- [x] **T-03** · `P0 / DONE` · After: —. **Establish master checklist, requirements and AGENTS protocol; preserve evidence and exact task IDs.** Acceptance: All three docs committed plus status/release/README references; local checklist structure/dependency validation passes. Evidence: document-establishment commit containing this item; local `python3 scripts/check-backlog.py` PASS; recurring updates T-04.
- [ ] **T-04** · `P0 / TODO` · After: —. **Recurring CI/ref/PR/documentation safety check on each update.** Acceptance: Expected parent verified, no Actions runs, draft/open PR and unchanged main; evidence appended per session.
- [ ] **T-05** · `P1 / TODO` · After: S-05,S-06,Q-02,K-05,G-09,H-08,I-10,J-06,M-04. **Review complete first-release gates and product scope; keep draft until essential gates pass.** Acceptance: All required gates and acceptance evidence reviewed; explicitly list deferred P2 scope; no merge/sign/release authorization implied.
