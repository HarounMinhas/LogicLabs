# Restricted SPICE examples

Use Components → SPICE analysis → Import and analyze local netlist. These
files exercise the strict canonical importer, not arbitrary native commands.
They do not change the active breadboard project or create physical placements.

| File | Expected behavior |
|---|---|
| voltage-divider.cir | 5 V midpoint from 10 V |
| rc-charge.cir | 3.1606 V at 1 s |
| rc-discharge.cir | 1.8394 V at 1 s |
| rc-lowpass.cir | Cutoff near 159.15 Hz |
| rl-charge.cir | Time constant 1 ms; inductor voltage approaches zero |
| rlc-resonance.cir | Resistor output peaks near 1591.55 Hz |
| current-source-sweep.cir | 0–5 mA through 1 kΩ gives 0–5 V |
| controlled-voltage.cir | 2 V input × 3 = 6 V output |

All eight files were imported and executed via the freshly built host ngspice
47 JNI on 2026-12-25. Android runtime execution remains NOT RUN. The
host JUnit reference suite separately checks RC/RL, complex AC response,
current sweeps and RLC resonance against analytical values.
