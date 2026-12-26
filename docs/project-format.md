# Project format and compatibility

The established ProjectPersistence and CircuitShareBytecode formats remain
the source of truth for the interactive breadboard. Legacy digital projects
and electronics sharecodes (LLCB/LOGIC v3) retain their existing formats.

The stabilization commit validates component types, IDs, numeric values and
socket ranges before replacing the current circuit, bounds inflated binary
sharecode size and rejects corrupt trailing data. The regression suite covers
legacy and electronics round-trips. The shared electrical payload below is independent of the legacy editor.
Analysis and instrument settings, results, external model files, repository
integration and migration are still pending.

A later version must explicitly migrate both old formats; preserve stable IDs,
node and pin mapping, SI values and model provenance; and reject exports that
cannot faithfully include newer content. Project and draft writes now use a flushed same-directory temporary file and
atomic replacement; unsupported atomic moves fail without an unsafe fallback.
Temporary files are ignored in project listings. File and SAF imports have a
16 MiB UTF-8 limit and prevalidate imported project contents. Full recovery,
power-loss durability, shared-model migration and all-new-component round trips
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
