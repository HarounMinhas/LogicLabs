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

NOT IMPLEMENTED: manufacturer-model library, import wizard/pin mapping,
subcircuits, vendor dialect conversion, .INCLUDE/.LIB resolution and project
persistence. Future include resolution must be confined to authorized local
files, reject path escapes and recursion, and preserve licenses/provenance.

## Restricted local model validation increment

`RestrictedSpiceModel` validates a single-line `.MODEL` subset: D, NPN, PNP,
level-1 NMOS/PMOS and NJF, with explicitly allowlisted numeric parameters and
case-insensitive duplicate-name checks. Expressions, includes, subcircuits and
other dialects are rejected. `SharedProjectCodec.validateLocalModels` opts in to
this validation; decoding older stored text remains lossless. The returned data
is not yet used by the compiler or native engine. Built-in name collisions,
comprehensive parameter coverage and electrical verification remain open.

Explicit `SpiceNetlistCompiler.compileWithLocalModels` bindings associate a
component ID with one restricted declaration. The compiler reparses every
declaration, rejects model/component type mismatches and case-insensitive
built-in or conflicting local names, then regenerates numeric model lines from
validated fields. This API is not yet connected to simulation engines or the
editor; native execution and electrical accuracy have not been verified.
