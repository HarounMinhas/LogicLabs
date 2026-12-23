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
subcircuits, F/H/B/X elements and arbitrary behavioral expressions are not yet
supported. No external model is silently accepted. The catalog is not yet the
breadboard placement/persistence catalog; the existing seven legacy types remain
available in the UI.
