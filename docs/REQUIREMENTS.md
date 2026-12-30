# LogicLabs — product and engineering requirements

Normative requirements for the feature branch. These are targets, not claims of current capability. Work items and actual completion evidence are in [MASTER-TODO](MASTER-TODO.md), [development-status](development-status.md) and [release-checklist](release-checklist.md). Follow [AGENTS.md](../AGENTS.md) for workflow, Git/CI and efficiency rules.

## R-A — Shared circuit model

One Android-independent typed model serves editors, components, compiler, persistence, results and validation. Extend existing core-circuit; do not duplicate it. Definitions/instances/pins/parameters/nodes/connections/nets/subcircuits/model references must support arbitrary pins, unique stable IDs, names, descriptions, categories, pin function/polarity, SI units, bounded parameters, rendering and SPICE/digital mappings, version/rating/analysis support, position, rotation, socket/schematic mapping and model provenance. UI SI (M mega) differs from SPICE (M milli, MEG mega); parse/format locale-independently, reject nonfinite/overflow/invalid suffixes and invalid negatives. AD-200 rows, wires, rails and console pins remain compatible; deterministic nodes, explicit ground, floating and conflicting source diagnostics. One persisted electrical model, two views; do not silently drop unsupported parts.

## R-B — Native integration

Keep pinned ngspice 47 and documented source patches unless a demonstrated need warrants upgrade. Official shared-library API (Init, Circ, Command, Vec_Info, running and callbacks), one serialized process-global session until proven otherwise, explicit initialize/load/analyze/stop/reset/close, error/progress, bounded vector copies including complex AC, cleanup and repeated-run safety. Cancellation is not successful while native work continues. Investigate reliable interruption, hard resource limits and process isolation before running untrusted models. Check all native dependencies/exports/license source provenance, arm64-v8a/x86_64, NDK r27c, min API 26, 16 KiB ELF and APK alignment; 32-bit optional, never infer from unrelated packaged libraries.

## R-C — Engine/controller

Pure Kotlin contracts and capabilities, educational/digital/ngspice engines and mixed-signal orchestration. Select correct engine, validate/compile, schedule off main thread, publish state/results/diagnostics and invalidate stale results on circuit edits. Distinguish invalid input, unsupported, unavailable, convergence, cancelled, native error and resource limit. Explicit lifecycle, serialized cleanup, bounded buffers, caching/debouncing and deterministic configurations; do not silently substitute approximate or unsupported analysis.

## R-D — Canonical SPICE compiler

Deterministic safe names, ground 0, finite scientific SI values, validated model/subcircuit references, duplicate-name resolution, trace-to-instance mapping, safe directives only. R/C/L/K/V/I/D/Q/M/J/S/E/F/G/H/B/X support only when validated. Golden netlists for divider, LED, RC/RL/RLC, rectifier, BJT/MOSFET, op amp, potentiometer, subcircuit and controlled sources. No raw untrusted command/expression interpolation.

## R-E — Analysis

OP voltages, branch currents, voltage differences, dissipated power and semiconductor bias. Transient start/end/max step/IC, adaptive solver vs UI sampling/playback time, actual voltage/current vectors, source waveforms, start/pause/stop/reset and inspect prior results; single-step only if supported. AC linear/decade/octave, frequency range/resolution, complex amplitude/phase/dB and valid impedance, Bode. DC current/voltage sweeps with optional nested sweeps and bounded steps. Parameter sweeps for R/C/L/source/model parameters via safe orchestration. Noise output/input density and integrated noise; temperature and model-dependent sweeps; Monte Carlo bounded runs, seeded uniform/normal tolerances, min/max/mean/stddev/histogram/cancel. Expose only actual capabilities, with errors and units.

## R-F — Catalog

Data-driven, searchable/favorites/recent, electrical pinout/parameters/storage/rendering/mapping/analysis capability/documentation/model selection. Model quality explicitly ideal, educational, behavioral, generic or vendor-calibrated. Only redistributable models. Include R, variable R/pot, C polar/nonpolar, L/coupled/transformer, NTC/LDR/fuse; diode/Schottky/Zener/LED/RGB/photo, BJT NPN/PNP, NMOS/PMOS/JFET/phototransistor; DC/AC battery/current/voltage, SIN/square/pulse/triangle/saw/PWL, E/F/G/H and safe B; SPST/SPDT/DPST/DPDT/momentary NO/NC/DIP/voltage-controlled switches, op amp/comparator, LM358/LM741-equivalent, 555, regulator, 74xx, ADC/DAC; motor/relay/solenoid/speaker/buzzer, temperature/light/Hall sensors and interactive stimuli. Parameters as relevant: nominal/tolerance/rating/ESR/leakage/internal resistance/IC, amplitude/offset/frequency/phase/duty/rise/fall/width/current limit, contact/leak resistance. Avoid monolithic hardcoded dispatch.

## R-G — Mixed-signal

Retain hneemann/Digital. Compare XSPICE, external co-simulation and hybrid; XSPICE currently disabled. Driver HIGH/LOW levels, finite impedance, rise/fall, high-Z/tri-state/open drain/collector, supply-dependent behavior; input thresholds, undefined region, hysteresis/Schmitt, propagation delay, TTL/CMOS/74HC/74HCT/3.3/5 V. Deterministic scheduler for digital events, analog steps, threshold crossings, simultaneous events/same-time settling, feedback/oscillation/convergence, cancellation and event bounds. Explicitly label educational/static vs full transient. References: LED driver, comparator, RC/Schmitt, digital MOSFET, open drain/pullup, contention, PWM/RC, oscillator, ADC/DAC.

## R-H — Import

SAF local .cir/.sp/.spi/.net/.lib/.mod/.sub with no broad storage permission; typed allowlist. Models .MODEL/.SUBCKT/.ENDS/.PARAM/.FUNC, controlled .INCLUDE/.LIB, pin mapping and local model manager wizard (select, recognize, name, pins, representation, save, validate). Direct analysis, node/component inspection, schematic import; physical placement separate. Document LTspice/PSpice/HSPICE/vendor dialects, encrypted/proprietary limits. Never pass arbitrary commands or control blocks, shell, file paths or dynamic plugins to native. Bound bytes/rows/line lengths/nodes/components/expressions/recursion/allocations/time. Restrict includes to authorized local resources; reject path escape, absolute unauthorized paths, symlink escapes, recursive subcircuits/includes and collisions; handle invalid UTF-8/Unicode, overflow/NaN/Inf, malformed files and exhaustion. Preserve current project on failure. No network.

## R-I — Instruments and results

Common results feed meters and visuals. Multimeter DC/AC voltage/current, true RMS, resistance/continuity/diode test via realistic impedance/shunt/test source; warn on active resistance tests. Scope two analog channels expandable to four, digital, time/div/volt/div/offsets, edge/auto/normal/single trigger, AC/DC coupling, cursors/zoom/pan, min/max/mean/RMS/peak-to-peak/frequency/period/duty cycle. Generator SIN/square/triangle/saw/pulse and DC offset/amplitude/frequency/duty/output impedance. Logic analyzer event timing/high/low/Z/undefined, triggers/cursors/pulse width, UART/I2C/SPI where validated. Bode magnitude/phase/log frequency/dB/cutoff/cursors/curve comparison. FFT spectrum uniform resampling of adaptive trace, sample rate/size/Hann/amplitude/Nyquist/peaks. Power instantaneous P=VI, mean, energy, apparent/reactive only when correctly defined (signed passive convention); time-weight adaptive samples. CSV/JSON/netlist/image export matches actual vectors and units with bounded data.

## R-J — Breadboard

Retain AD-200 physical topology/digital operation; mini/half/full and multiple boards, rails, off-board components. Touch/drag/drop, preview/snap/pin-by-pin/arbitrary pins/cancel, move/rotate/edit/rename/duplicate/remove/inspect. Tap/long-press/drag/pinch/pan must not conflict with wires/IC/probes/placement. Realistic polarity, resistor bands, markings, references, selection and errors; LED/rating feedback from real results. Transactional undo/redo for components, wires and multi-edits; invalidate relevant solver history.

## R-K — Schematic

Same electrical model (not divergent independent storage) with symbol library, pins, orthogonal wires/junctions/net labels and power/ground, references/values, rotation/mirror/selection/drag/zoom/pan/undo. Shared parameters/nodes/simulation; physical automatic placement optional and labeled. ERC explicitly separates errors/warnings: disconnected pins, ground, floats, conflicting sources, supply/pin/parameter validity.

## R-L — Diagnostics

One typed diagnostic layer for shorts/conflicting sources, floats/missing ground, invalid parameters, current/voltage/polarity/power ratings, digital contention, singularity, convergence and unsupported models. Correct unit/sign and source of measurements; visual/text warnings, not color alone. P=VI=I²R=V²/R when applicable. Distinguish electrical, numerical, rating, educational, unsupported; do not claim physical damage absent a validated explicit model.

## R-M — Persistence

Versioned, atomic, bounded storage with all shared component IDs/params/models/pins/layouts/nets/analysis/instruments/local models/metadata. Read original projects and LLCB/LOGIC including v3; migrations and round trips for each supported version and component. No silent loss; incompatible legacy exports reject or use new format. Autosave, save, duplicate, import/export, recovery; bound bytes/decompression/counts/model/recursion; failed imports never damage active project; crash-safe writes.

## R-N — UX

Beginner and advanced workflows, accessible navigation, library, workspaces, controls, results/instruments/model and project management; port/landscape/tablet, dark/light, scalable text, touch targets, descriptions, contrast and non-color warning cues. Show idle/stale/unavailable/unsupported/failed/resource-limited states; never show invented results.

## R-O — Performance

Bound components/nodes/samples/sim duration/sweep/run/model size; measure first, configurable limits, explicit errors. Efficient Compose/render/hit testing, caching/debounce, safe incremental results, primitive arrays/ring buffers/decimation/streaming/chunks where appropriate. No unbounded allocations, excess JNI copies, UI-thread heavy work or indefinite background service. Stop/pause on background/project close/cancel as appropriate. Record real benchmarks, no invented performance.

## R-P — Scientific verification

Use deterministic tests and justified absolute/relative tolerances. Ohm 5 V/1k=5 mA; divider 10 V/1k+1k=5 V; constant-Vf LED 5 V/330 ohm, Vf=2 V gives 9.09 mA only for that model; generic SPICE use model equations/KCL. RC R=10k, C=100µF, tau=1s: charge 3.16 V, discharge 1.84 V at 1 tau; RL tau=L/R, RLC resonance per topology; RC cutoff 1/(2πRC), -3.01 dB. Nonlinear refs for rectifier/Zener/BJT/MOSFET/opamp/comparator/transformer, dependent sources/subcircuits; noise/temp/seeded Monte Carlo. Compare same netlists desktop-ngspice/host-JNI/Android voltage/current/complex/time/sweep. Preserve digital 74xx/gates/clock/wire/supply and contention regressions; mixed scheduler thresholds/hysteresis/delay/event/feedback; UI gestures/import/save/sim/undo; JNI lifecycle/reset/errors/cleanup/limits/repeated calls; security corrupt share, decompression/path/recursion/unsafe directives/NaN/extremes/hostile models. PASS/FAIL/NOT RUN/BLOCKED/NOT IMPLEMENTED; compiled != executed, host != device.

## R-Q — Supply chain

Preserve upstream GPL notices and review compatibility of LogicLabs, Digital, ngspice, Kotlin/NDK/native dependencies, art/fonts, model rights. Document version/source/hash/patch/license/notice/distribution/corresponding source and reproduce builds. Don't add needless dependencies or secrets. No commercial model without distribution permission.

## R-R — Docs and examples

Maintain README, architecture, development status, this requirements/backlog, native build, ngspice, component catalog, model import, mixed signal, simulation accuracy, testing, project format, release checklist; create security/licenses/performance/schematic/instruments/ADRs as useful. Document real tool versions, features/limits, offline, CI reactivation/device testing. Validate examples (LED, divider, RC charge/lowpass, RL/RLC, rectifier, BJT/MOSFET, opamp/comparator, PWM/filter, mixed); provide project and/or netlist, clearly label validated scope.

## R-S — Local Android release gates

No Actions or paid builds. Inspect modules/tasks, use pinned JDK17/Kotlin2.0.21/Gradle8.14/AGP8.5.2/SDK35/NDK r27c (verify repository actual versions); require host JNI as described in testing.md. Run relevant clean/rebuild, unit tests, assembleDebug, lintDebug, assembleDebugAndroidTest. Inspect ZIP/signature (debug V2), package/version/min/target, packed ABIs, ELF/zipalign 16 KiB, dependencies/licenses, SHA-256, no INTERNET. On real Android/emulator: install, run, logcat, connectedDebugAndroidTest, native OP/transient/AC/DC, digital/mixed/UI/editor/instruments/storage/model/offline/lifecycle/repeated runs; if unavailable record NOT RUN and exact blocker, continue independent work. No production signing/release without explicit authorization.

## R-T — Git and completion

AGENTS.md governs branch, expected-parent updates, Actions quota and draft PR. Update same PR with features, validation, omissions and release gates. Release readiness requires all essential electrical/architecture/editor/import/offline/storage/Android-runtime/security/license/test gates actually pass; open tasks remain explicitly tracked, unsupported features labeled. No claim of complete product until validated. The master backlog and evidence log are updated every development session; keep reproducible commands and exact commits. P0 stability/shared model/persistence/OP+transient UI; P1 professional analog/editor/instruments/import/mixed; P2 advanced analyses/performance/extension. Do not block independent tasks on missing device.
