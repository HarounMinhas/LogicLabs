# Restricted SPICE netlist import

From the SPICE analysis dialog, Import and analyze local netlist opens Android's
Storage Access Framework document picker. A selected file is read once (128
KiB maximum), decoded strictly, parsed into a typed CircuitModel and validated
by the same compiler as breadboard circuits. The engine executes the generated
canonical netlist, never the imported lines. Import is an independent analysis;
it does not modify the current saved project or generate a physical layout.

Supported subset:
- ASCII title (first line), whole-line * comments, explicit .end; node 0 ground.
- R, C, L (optional IC= for C/L), independent DC/AC V and I, E/G linear
  controlled sources; case-insensitive references/nodes.
- One .op, .tran (zero start only, optional max step/UIC), .ac LIN/DEC/OCT,
  or .dc (one independent source). Defaults to .op if omitted.
- SPICE numeric suffixes (M/m = milli, MEG = mega; distinct from human SI).
- Examples under examples/spice/.

Everything else is rejected, including .control, .include, .lib, .model,
.subckt, .param, .func, behavioral expressions, continuations and arbitrary
file paths. No dialect translation and no arbitrary netlist/model passthrough.
Bounds apply to bytes, rows, line lengths, component count, node count,
parameter ranges and requested analysis resolution. Native solver time/sample
limits remain cooperative; Android device and hostile-provider validation are
still required. The picker can access documents from Android providers selected
by the user; no storage or network permission is added.

NOT IMPLEMENTED: manufacturer-model library, file-based import wizard/pin
mapping, subcircuits, vendor dialect conversion and .INCLUDE/.LIB resolution.
Project-local restricted `.MODEL` records and bindings are documented below;
netlist/model import does not use the general breadboard layout. Future include
resolution must be confined to authorized local files, reject path escapes and
recursion, and preserve licenses/provenance.

## Restricted local model validation and engine projection

`RestrictedSpiceModel` validates a single-line `.MODEL` subset: D, NPN, PNP,
level-1 NMOS/PMOS and NJF, with explicitly allowlisted numeric parameters,
case-insensitive duplicate-name checks and rejection of built-in catalog names
(`LL_*`). Expressions, includes, subcircuits and vendor dialects are rejected.
`SharedProjectCodec.validateLocalModels` opts in to this validation; decoding
older stored text remains lossless. Unsupported stored text is never passed to
a solver implicitly: only explicit restricted validation admits it.

`SpiceNetlistCompiler` resolves `CircuitLocalModel` references and explicit
bindings, reparses every used declaration, rejects model/component type
mismatches and conflicting local names, and emits canonical `LL_LOCAL_<NAME>`
declarations only for models used by the circuit. The `LL_` prefix keeps the
isolated worker's `.model LL_` defense-in-depth allowlist intact. Compiler
diagnostics label local models as user-supplied and uncalibrated.

`ProjectModelProjection` resolves stored `ProjectModelKey` bindings (and
validates provenance metadata) into an engine-ready `CircuitModel`, including
the explicit AD-200 board/ground projection. `SharedProjectCodec.engineCircuit`,
`compileWithLocalModels` and the SPICE analysis dialog use this path. The
Project details dialog stores model text with provenance, edits component
bindings and exposes explicit restricted validation; snapshots reject boards
with bound models. Host tests pass through both direct JNI and isolated worker
execution against the analytical series-resistor diode solution; Android
editor compilation/runtime/device validation has NOT RUN (Android SDK
unavailable).
