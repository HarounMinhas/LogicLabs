# Project format and compatibility

The established ProjectPersistence and CircuitShareBytecode formats remain
the source of truth for the interactive breadboard. Legacy digital projects
and electronics sharecodes (LLCB/LOGIC v3) retain their existing formats.

The stabilization commit validates component types, IDs, numeric values and
socket ranges before replacing the current circuit, bounds inflated binary
sharecode size and rejects corrupt trailing data. The regression suite covers
legacy and electronics round-trips. The shared electrical payload below is independent of the legacy editor.
Analysis and instrument settings and local model records now persist with
explicit editor controls; circuit results, external model files, subcircuits
and default editor format changes remain pending.

Project and draft writes now use a flushed same-directory temporary file and
atomic replacement; unsupported atomic moves fail without an unsafe fallback.
Temporary files are ignored in project listings. File and SAF imports have a
16 MiB UTF-8 limit and prevalidate imported project contents. Full recovery,
power-loss durability, editor adoption and all-new-component round trips
remain release gates; Android filesystem runtime tests have not run.


## Shared electrical payload v1 (M-01)

`CircuitProjectCodec` in core-data encodes and decodes an entire `CircuitModel`
in memory without touching a live project. It uses a distinct binary header
(ASCII `LLCP`, big-endian Int version 1) to avoid confusing a snapshot with
legacy JSON or an LLCB share code. No user-facing save or export path switches
formats in this step.

The root scope contains ordered nodes (ID, label), connections, optional ground
and instances. Each instance stores ID, type, reference, pin-to-node map, SI
parameters, socket map, optional schematic position, optional model reference
and optional physical position. Positions are two doubles and an integer rotation
in degrees. Model references contain ID, integer version and origin name.
A flat library follows, each entry storing its reference, name, ordered ports
(pin ID, name, function, polarity, local node ID) and local scope. Nested calls
use references only. The decoder validates the complete graph before returning.

Integers and counts are signed 32-bit big-endian, doubles IEEE 754 big-endian.
Lists, maps and strict UTF-8 strings start with their count (bytes for strings).
Maps use sorted string keys on write. Optional values start with a byte 0 or 1.
The codec rejects unknown versions, duplicate map keys, invalid references,
truncation, trailing bytes and out-of-range counts. Payloads are limited to
16 MiB, strings to 4096 bytes, maps to 128 entries, scopes to 1024 nodes,
8192 connections and 512 instances. Library limits are documented in
[component library](component-library.md).

LLCP v3 (ordinary circuit) and v4 (AD-200 layout) append a bounded local model
library after the subcircuit library: UTF-8 ID, positive version, provenance
source and bounded declaration text (128 models maximum, content up to
1 MiB each; untrusted until restricted parsing). Component references with non-built-in origin must match a local
model ID/version. V1/v2 circuits remain readable and are still written when the
library is empty. Model text stays untrusted until restricted parsing and
compilation; encoding validates metadata but does not execute or interpret it.

## Legacy migration (M-04)

`LegacyProjectMigration` accepts JSON projects, raw LLCB records and compressed
LOGIC text (versions 1–3). JSON IDs survive. LLCB stores no IDs or timestamp,
so migration assigns stable zero-based ic-, wire- and part- identifiers within
the project and timestamp zero. The editor project version is the normalized
version returned by the existing binary reader. Old batteries default to ideal.

LLCP v2 adds AD-200 layout data before the root scope. Ordinary electrical
projects still write and read v1. The layout stores project metadata, console
state, wire IDs and styles in connection order, and exact integer ohms/pF to
preserve legacy Long precision alongside SI doubles. Nodes are socket IDs.
Only explicit jumper wires are stored. Board continuity, switch state and
console drive are resolved by the editor. Educational parts and digital ICs
are qualified with `ad200.` and cannot go directly to SPICE. The root board
limits match the legacy reader (255 ICs, 4096 parts, 65535 jumpers, 2048 sockets).
The 16 MiB payload and string limits still apply. Incompatible or oversized
projects fail migration without replacing the original.

`ProjectsRepository.exportShared` migrates a saved board on the IO dispatcher.
`importShared` requires lossless reverse conversion and saves a fresh project.
Reverse conversion re-migrates the candidate and compares the entire model,
rejecting unsupported edits; optional schematic positions now round-trip via
the editor JSON `schematicPositions` map rather than being rejected. This does
not switch the default save format or add a new file picker.

## Shared project envelope v1 (M-05 increment)

`SharedProjectCodec` stores a title and description alongside an embedded LLCP
circuit using a distinct `LLPR` header and version 1. It validates strict UTF-8,
field lengths, the embedded circuit and trailing data before returning. Total size
is limited to 16 MiB and each metadata field to 4096 UTF-8 bytes. Existing LLCP
v1/v2 and legacy saves are unchanged. The codec is wired to the project file
flow; v2 adds local model content and v3 adds analysis and scope settings below.

## Shared project envelope v2 (M-05 increment)

When local models are present, LLPR v2 appends a count and ordered records to
the v1 fields. Each record contains length-prefixed UTF-8 ID, positive version,
source/provenance text and model content. IDs and source are limited to 4096
bytes; content to 1 MiB; count to 128; total envelope to 16 MiB. Duplicate
ID/version pairs are rejected. V1 remains readable and is written for projects
without local models. Model text is untrusted data and is neither validated as
SPICE nor executed by this codec; restricted validation is explicit.

## Shared project envelope v3 (M-05 increment)

LLPR v3 appends optional typed analysis and AD-200 oscilloscope settings after
the v2 model list. Supported analyses are operating point, digital steps,
transient, AC and DC sweep. Scope stores time/div, volts/div, channel selection,
two optional socket indices and acquisition interval; run state is not restored.
The decoder rejects unknown tags, invalid flags, non-finite or invalid settings
and out-of-range sockets. V1 and v2 remain readable and are emitted when no
settings require v3. Editor project JSON stores these settings and the Project
details UI edits persisted analysis/scope values; live instrument adoption and
other instruments remain open.

## Legacy editor repository bridge

`ProjectsRepository.exportEnvelope` wraps a saved editor project in LLPR.
`importEnvelope` validates and converts before saving a fresh project,
preserving description, settings, local model records and bindings. A title
inconsistent with the embedded legacy layout is still rejected. The home
project list exposes LLPR export and imports LLPR alongside legacy JSON through
the system document picker. The editor and autosave paths preserve loaded
metadata; removing a bound component drops only that stale binding.

## Shared project envelope v4 (M-05 increment)

LLPR v4 appends a bounded, sorted list of component IDs paired with local model
ID/version selections after the v3 settings. Decode rejects duplicate bindings
and references to missing components or models. V1–v3 remain readable and are
written when v4 bindings are absent. `engineCircuit` resolves stored selections
into an engine-ready `CircuitModel`; `compileWithLocalModels` and simulation
dialogs reparse declarations through the restricted compiler. `ProjectModelProjection`
also projects AD-200 boards with selected ground and metadata before binding.
The Project details UI adds/removes models with provenance, edits bindings and
explicitly validates declarations; Android UI/runtime validation remains open.

## Editor project metadata (M-05 increment)

Legacy editor JSON keeps versions 1–3 and its existing board layout. Optional
`description`, `settings`, `localModels`, `modelBindings` and
`schematicPositions` fields extend the JSON when non-default and are omitted for
ordinary legacy saves. Settings use a
typed JSON form of the same analysis/scope data as LLPR v3 and are revalidated
on decode. Local model metadata is bounded and validated structurally, while
unsupported model text remains readable until explicit restricted validation.
Bindings are validated against component IDs and local model ID/version pairs;
schematic positions are finite coordinates with rotation and must refer to
current components. `LegacyProjectMigration` maps all fields losslessly both
directions, and `ProjectPersistence.serialize` preserves loaded metadata while
dropping only positions/bindings for removed components. No field is silently
discarded on import. The Project details dialog edits title, description,
analysis/scope settings, model records and bindings using the same validation;
Android compilation/runtime validation for that UI has NOT RUN.
