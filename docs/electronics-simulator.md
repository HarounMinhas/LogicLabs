# Breadboard electronics (experimental)
 
Open Components to place a resistor, capacitor, LED, diode, battery, switch or three-terminal potentiometer. Enter physical socket numbers or use Place on board and tap A, B and (for a potentiometer) W. For a battery, A is positive; for a junction A is the anode. Edit allows changing the values and terminals. Potentiometer position runs from 0 (wiper at A) to 1 (wiper at B). 

The voltmeter reports red minus black in volts; the component list reports signed current from A to B (for potentiometers, current entering A and a separate wiper current). A dash indicates missing or disconnected readings. Short circuits with ideal voltage sources can produce a solver error. Warnings use illustrative limits of 20 mA (LED), 100 mA (diode), 0.25 W (resistor) and 0.5 A (battery), not datasheet-specific safety ratings. 

The solver uses modified nodal analysis, piecewise-linear junctions and backward Euler capacitors. Digital drivers feed analog nets through approximate output resistances (50 ohms; 0.1 ohm for console VCC), and undriven referenced voltages are interpreted as TTL low/high at 0.8/2.0 V; directly driven digital nets retain the existing logic resolution. Wire console GND to the analog circuit to obtain referenced logic readings. The scope reads analog voltage where available. Floating islands are not assigned a meaningful cross-island voltage. Battery-only circuits can operate when the trainer is switched off. This is not SPICE: no semiconductor breakdown, detailed IC loading, current-limited supplies, inductors, or transistor models; analog/digital timing and thermal behavior are approximate. 

JSON stores the component parameters; share codes with components use LLCB v3, and v1/v2 codes remain readable. IDs are regenerated for shared circuits, as before.

## Verification
Use JDK 17, Android SDK 35, and the repository Gradle wrapper:

```sh
bash gradlew :core-bridge:testDebugUnitTest :core-data:testDebugUnitTest :feature-breadboard:testDebugUnitTest :app:assembleDebug
```

Manual checks: place an LED and 1 kΩ resistor in series with a 5 V battery, reverse the LED, adjust a potentiometer supplying a resistor load, then connect a divider to console GND/VCC and check logic and analog readings. Save, reopen and share the circuits. Test drag and rotate on each component, including the third potentiometer terminal.

## Stabilization
Circuit edits reset educational capacitor history (switch toggling does not).
For deterministic testing use `BreadboardCircuit.step(dtSeconds)`; the existing
interactive tick is not a professional transient analysis. The active board is
validated before deserialization clears it. JSON v3 identifies electronics
projects, and JSON v1/v2 and LLCB v1/v2/v3 are accepted.
Automatic CI is paused; see [development status](development-status.md).

## Offline SPICE analysis

The Components panel also opens an independent analog-only SPICE dialog when
the application supplies an engine. The dialog offers operating point,
transient with separate requested output and maximum internal step, an
explicit initial-conditions switch, linear/decade/octave AC sweep and voltage
source DC sweep. The imported netlist path additionally supports current
source sweeps. Analysis configuration edits clear the prior result; the
result view and CSV use actual native samples. The shared controller waits
for cancellation cleanup before another run. If a native session becomes
unavailable, restart the process; no cancellation or runtime success claim
is made without validation.


### AD-200 analysis adapters (development)

The shared engine contract exposes educational fixed-step transient and discrete
AD-200 digital evaluations. The educational solver is approximate, starts
capacitors uncharged, requires the request to skip DC bias, and reports samples
from the first step relative to the AD-200 ground. Unknown voltages are omitted
with diagnostics. Digital evaluations have no physical duration: level vectors
encode LOW=0, HIGH=1, HIGH_Z=2, CONTENTION=3, UNPOWERED=4, BURNOUT=5.
A running clock or analog components are rejected by the digital adapter; digital
ICs are rejected by the educational adapter. Both require an exactly
representable legacy layout and construct an isolated, unstepped board. These
adapters are not yet integrated into the analysis UI or a mixed-signal scheduler.
