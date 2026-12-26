# Mixed-signal scope and limitations

There are currently two deliberately separate execution paths:

1. The existing AD-200 educational engine combines the hneemann/Digital-based
   74xx logic core with a Kotlin modified-nodal analog solver, approximate
   finite-resistance digital drivers, and referenced TTL thresholds (low at
   0.8 V, high at 2.0 V). It retains prior digital circuit and share behavior.
   Switching preserves capacitor history, topology/parameter edits reset it.
2. The ngspice engine uses a typed analog-only circuit snapshot. The adapter
   explicitly refuses digital chips and unsupported console signals. The
   engine is not an implicit fallback for mixed circuits.

The educational coupling is not a time-synchronized transient co-simulation,
does not provide universal logic-family models, and is not suitable for
predicting real device propagation, contention or physical damage.

## Future coordination

Keep the existing digital engine. XSPICE is disabled in the pinned ngspice
build; do not claim its models are present. A future bridge must define
logic-family thresholds and hysteresis, finite driver impedance, high-Z and
open-drain behavior, timed events, and deterministic same-time settling.
Validate threshold crossings, feedback loops, driver conflicts and PWM-to-RC
before enabling professional mixed-signal mode. Bound event counts and
iterations; never silently approximate a requested co-simulation as an analog
or static analysis. Process-global native ngspice currently permits one
serialized session only.
