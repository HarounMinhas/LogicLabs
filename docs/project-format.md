# Project format and compatibility

The established ProjectPersistence and CircuitShareBytecode formats remain
the source of truth for the interactive breadboard. Legacy digital projects
and electronics sharecodes (LLCB/LOGIC v3) retain their existing formats.

The stabilization commit validates component types, IDs, numeric values and
socket ranges before replacing the current circuit, bounds inflated binary
sharecode size and rejects corrupt trailing data. The regression suite covers
legacy and electronics round-trips. The independent CircuitModel is currently
an adapter-backed simulation snapshot, not a replacement saved project schema.
SPICE analysis settings/results, new catalog instances, schematic layouts and
external models are not yet persisted by this snapshot.

A later version must explicitly migrate both old formats; preserve stable IDs,
node and pin mapping, SI values and model provenance; and reject exports that
cannot faithfully include newer content. Project and draft writes now use a flushed same-directory temporary file and
atomic replacement; unsupported atomic moves fail without an unsafe fallback.
Temporary files are ignored in project listings. File and SAF imports have a
16 MiB UTF-8 limit and prevalidate imported project contents. Full recovery,
power-loss durability, shared-model migration and all-new-component round trips
remain release gates; Android filesystem runtime tests have not run.
