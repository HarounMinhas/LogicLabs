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
- `.SUBCKT name pin...` / `.ENDS [name]` definitions and `Xname node...
  subckt` calls with ordered explicit pin mapping by declaration. Calls may
  reference definitions declared later, and definitions may call other
  definitions (no nested definition blocks). Names are case-insensitive.
  Definitions are limited to 64, ports to 128 per definition, nesting depth
  to 16 and each scope to 512 components/1024 nodes. Node 0 inside a body is
  global ground and may not be a port. Missing/duplicate definitions, pin
  count mismatch, parameterized calls, shared/ground-wired ports, cycles and
  excessive depth are rejected before compilation or native execution.
- Examples under examples/spice/.

Everything else is rejected, including .control, .include, .lib, .model,
.param, .func, behavioral expressions, continuations and arbitrary file
paths. No dialect translation and no arbitrary netlist/model passthrough.
Bounds apply to bytes, rows, line lengths, component count, node count,
parameter ranges and requested analysis resolution. Native solver time/sample
limits remain cooperative; Android device and hostile-provider validation are
still required. The picker can access documents from Android providers selected
by the user; no storage or network permission is added.

NOT IMPLEMENTED: manufacturer-model library, file-based import wizard/pin
mapping, vendor dialect conversion and .INCLUDE/.LIB resolution.
Project-local restricted `.MODEL` records and bindings are documented below;
netlist/model import does not use the general breadboard layout. Future include
resolution must be confined to authorized local files, reject path escapes and
recursion, and preserve licenses/provenance.

## Restricted subcircuits and compiler emission

`RestrictedSpiceImport` produces typed `SubcircuitDefinition`/instance data and
revalidates the complete hierarchy through `SpiceNetlistCompiler` before an
import is accepted. `SpiceNetlistCompiler` emits only reachable definitions
with deterministic generated names `LL_SUBCKT_1..N`, ordered child definitions
before parents, generated ports `p1..N`, internal nets `n1..N`, and one shared
definition for repeated calls. It checks the expanded component count (512),
rejects model/subcircuit name collisions and rejects recursion, missing
references, invalid ports and mismatched versions. The isolated worker
allowlist accepts only generated `.subckt LL_SUBCKT_*` / `.ends LL_SUBCKT_*`
headers and X elements alongside the existing model/element allowlist; raw
imported lines still never reach native execution. Host direct-JNI and isolated
worker tests execute an imported two-resistor subcircuit divider and match the
analytical 2.5 V endpoint; Android runtime validation remains pending.

## Restricted local model validation and engine projection

`RestrictedSpiceModel` validates a single-line `.MODEL` subset: D, NPN, PNP,
level-1 NMOS/PMOS and NJF, with explicitly allowlisted numeric parameters,
case-insensitive duplicate-name checks and rejection of built-in catalog names
(`LL_*`). Expressions, includes, embedded subcircuit declarations and vendor dialects are rejected.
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
