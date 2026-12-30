# Simulation accuracy and scientific references

The educational solver uses idealized passive parts, a piecewise-linear diode
and backward Euler capacitor integration, so it is intentionally distinct
from ngspice results. Generic ngspice semiconductors are illustrative model
parameters, not manufacturer calibration. See [component catalog](component-library.md).

## Current host reference tests

The fresh 2026-12-25 ngspice 47 JNI run passed 12 tests including:

- DC divider and signed independent voltage-source current, repeated sessions.
- RC charge/discharge at one time constant, using explicit initial conditions.
- RL current at one time constant.
- Complex AC response at the RC low-pass cutoff; unit excitation gives
  magnitude 1/sqrt(2).
- DC voltage/current sweeps, including current sweep axis in amperes.
- A generic LED: Kirchhoff current through the 330 Ω series resistor and
  exponential diode equation with the catalog's IS, N and RS at nominal
  27 °C, within a 10 mV model-equation tolerance.
- Series RLC response: unity resistor-voltage gain and zero phase at
  f0 = 1/(2π sqrt(LC)), within 0.002 for the complex components.
- Canonically imported divider, invalid circuit rejection, sample limit and
  cleanup.

Results are checked numerically, not just for nonempty vectors. Host tests
do not establish Android runtime correctness. Device smoke tests are NOT RUN.

## Adaptive time series

Mean, RMS and average/energy power integrate piecewise-linear traces at
actual sample times, not an unweighted arithmetic mean of samples. Real
average power is signed according to voltage/current polarity. Apparent
power is Vrms × Irms over the selected interval; it is not reactive power.
Complex AC magnitude is absolute dB relative to one unit; it is transfer gain
only when correctly normalized to input amplitude.

The current result preview decimates for drawing; CSV retains full bounded
result vectors. Native internal adaptive steps are distinct from output
requests. The existing legacy live oscilloscope is not an ngspice scope.
