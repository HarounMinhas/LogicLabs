# Circuit and simulation architecture

The existing AD-200 editor and 74xx engine remain the interactive production path.
The independent `:core-circuit` JVM module has no Android dependency: it defines
nodes, arbitrary pin maps, instance/parameter definitions in SI, a versioned
catalog, structured analyses, actual result vectors, engine capabilities and
an explicit analysis controller. Model identifiers never become raw SPICE text.
`:core-bridge` exposes an AD-200 adapter over the new model; the adapter reconstructs
topology without mutating the editor. Its wiring snapshot records component
pin sockets (including rotated digital packages), active console connections,
rails, column continuity and mirrored LED terminals. The shared
`CircuitTopology.resolveNets()` assigns the least node ID to each connected
group and retains isolated nodes. This describes wiring only. The analog
projection rejects digital chips and non-power console terminals explicitly. Closed legacy ideal switches
become connections. The console supply, when wired and enabled, is represented
by 5 V and a 0.1 Ω series resistor. Generic SPICE diode/LED models differ from
legacy piecewise-linear Vf/R settings and the adapter emits diagnostics.

The compiler validates ground, references, finite parameters, full pin maps,
duplicate IDs, source shorts, bounded analysis sizes and known model IDs.
It canonicalizes net connectivity and emits deterministic generated element and
node names, plus mapping for trace interpretation. Floating island diagnostics
are topological; the engine still determines convergence. Supported requests:
operating point, transient, AC and DC sweep. Other analysis kinds are not advertised
as supported. Native code will consume only these compiled netlists.

The controller schedules on a worker dispatcher; it does not replace the legacy
frame/tick path and does not silently switch a mixed circuit to an incomplete
analog engine. It publishes result or distinct failure status and allows cancellation.
The shared model has a bounded electrical codec and a versioned AD-200 layout.
Legacy board migration is available through the project repository. Legacy editor
saves remain the default. See [project format](project-format.md).

`:core-spice` packages optional locally built JNI libraries and implements
the [isolated ngspice engine](adr-spice-isolation.md). The breadboard component panel exposes explicit
OP/transient/AC/DC sweep analysis of passive-only projects; it does not replace
legacy live instrument readings. AC stimulus is analysis-only. Results include
actual adaptive time/frequency vectors, and a bounded preview (not a calibrated
oscilloscope or Bode instrument). Native library absence is reported explicitly.

The restricted netlist importer converts bounded local R/C/L/V/I/E/G text into
the same typed model before compilation; input text never reaches the native
API. Import through SAF is an independent analysis, not a persisted project.

The controller now explicitly invalidates prior results after waiting for
cancellation cleanup and rejects overlapping work while an engine is stopping.
The app dependency container supplies a SimulationEngine interface to the
breadboard feature; the dialog delegates execution to SimulationController
and awaits cancellation cleanup before allowing another run. The breadboard
feature no longer depends on the specific native implementation. Adaptive trace power metrics are shared pure functions (signed average
power, energy and apparent power), not yet connected to a physical meter UI.
