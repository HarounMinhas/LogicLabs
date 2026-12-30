# Independent SPICE catalog (development)

The structured catalog supports ideal R, C, L, potentiometer, independent DC/AC
voltage/current source, sine and pulse voltage source, voltage-controlled
voltage/current source, illustrative silicon diode/LED, NPN/PNP, NMOS/PMOS and
N-JFET. All parameters use SI and bounded finite ranges; the human parser uses
case-sensitive prefixes (`M` mega, `m` milli), while the netlist emits scientific
notation. Potentiometers expand into two resistive sections with 10 mΩ endpoints.
Source series resistance expands into an explicit resistor and internal node.

Semiconductor definitions are illustrative generic models, not calibrated or
vendor-specific. MOSFET terminals include bulk explicitly. Manufacturer imports,
F/H/B/X elements and arbitrary behavioral expressions are not yet supported;
restricted netlist import/compiler support explicit `.SUBCKT` calls separately.
No external model is silently accepted. The catalog is not yet the
breadboard placement/persistence catalog; the existing seven legacy types remain
available in the UI.

## Shared model metadata

Pin order is the electrical terminal order. Pin functions distinguish control,
output, wiper and semiconductor terminals. Polarity describes the sign convention,
including anode/cathode orientation. VCCS gain is in siemens. The four supported
analyses describe participation, not which source can be swept or has AC drive.
The analog catalog has no digital mapping. Absolute voltage, current and power
ratings are unspecified for these ideal and generic definitions. Never use a
solver parameter range as a physical rating.

An instance keeps separate optional breadboard and schematic coordinates and
rotations. Socket indexes are nonnegative and keyed by electrical pin ID.
View changes preserve the electrical node map. Project serialization remains M-01.

## Subcircuit boundaries

A root circuit may hold up to 64 definitions. Each exposes 1–128 named ports
in order, bound to nodes in its own local circuit. Instances use type
`subcircuit` with an exact ID, version and origin (project or imported).
IDs are unique within each scope. Built-in models have a separate origin.
`CircuitModel.validateStructure()` checks all scopes, including unused definitions,
rejects cycles and limits nesting to 16 definitions without expanding them.
The origin records provenance only and grants no execution privileges. SPICE
compilation emits only reachable definitions with generated `LL_SUBCKT_N` names,
deterministic port/internal-node mapping, deduplication of repeated calls and a
512-component expanded limit; cycles, missing references and collisions fail
before native execution.
